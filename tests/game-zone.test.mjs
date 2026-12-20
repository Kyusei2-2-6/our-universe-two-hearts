import assert from 'node:assert/strict';
import { replayArcadeRows, makeDeck, dealChanceCards, getChanceCatalog, createRandomBoard, pickFirstPlayer } from '../js/features/game-zone.js';

const A='player-a',B='player-b';

const boardOne=createRandomBoard(),boardTwo=createRandomBoard();
assert.equal(Object.keys(boardOne).length,12,'each new Snakes round has six ladders and six snakes');
assert.equal(Object.keys(boardOne).filter(k=>boardOne[k]>Number(k)).length,6,'random board has six ladders');
assert.equal(Object.keys(boardOne).filter(k=>boardOne[k]<Number(k)).length,6,'random board has six snakes');
assert.equal(new Set(Object.values(boardOne)).size,12,'random board destinations do not overlap');
assert.notDeepEqual(boardOne,boardTwo,'new rounds should receive a fresh randomized board');
const row=(id,sender,recipient,gameId,seq,action,created_at)=>({
 id,sender_id:sender,recipient_id:recipient,created_at,
 metadata:{game:'arcade',type:'event',gameId,seq,action}
});
const start=(id,kind,extra={})=>row(`start-${id}`,A,B,id,0,{type:'start',kind,...extra},'2026-12-18T00:00:00.000Z');

assert.ok(makeDeck().every(card=>card.value>=0),'Galaxy deck must not contain negative values');
assert.ok(makeDeck().every(card=>card.type!=='minus'),'Galaxy deck must not contain minus cards');
const legacy=replayArcadeRows([
 row('legacy-start',A,B,'legacy-g',0,{type:'start',kind:'galaxy',deck:[{id:'bad',value:-3},{id:'ok',value:4}],hands:{[A]:[{id:'old-minus',value:-3},{id:'old-good',value:2}]}},'2026-12-18T00:00:00.000Z')
]);
assert.deepEqual(legacy.deck,[{id:'ok',value:4}],'legacy negative deck cards are filtered');
assert.deepEqual(legacy.hands[A],[{id:'old-good',value:2}],'legacy negative hand cards are filtered');
assert.deepEqual(legacy.chanceHands,{},'legacy starts must not invent random chance cards during replay');
assert.equal(getChanceCatalog('galaxy').length,8,'Galaxy has a varied chance-card catalog');
assert.equal(getChanceCatalog('snakes').length,8,'Snakes has a varied chance-card catalog');
assert.equal(getChanceCatalog('roulette').length,8,'Roulette has a varied chance-card catalog');
assert.equal(dealChanceCards('galaxy',[A,B],{[B]:2})[B].length,5);
assert.equal(dealChanceCards('galaxy',[A,B],{[B]:3})[B].length,10,'3-loss streak grants five bonus cards');

const chanceA=[{uid:'double-1',id:'double',label:'Supernova',icon:'☀️',desc:'double'}];
let rows=[
 start('g1','galaxy',{deck:[],hands:{[A]:[{id:'n5',label:'5',value:5,type:'number'}],[B]:[{id:'n2',label:'2',value:2,type:'number'}]},chanceHands:{[A]:chanceA,[B]:[]}}),
 row('chance-1',A,B,'g1',0,{type:'chance',index:0,cardId:'double-1'},'2026-12-18T00:00:01.000Z'),
 row('card-1',A,B,'g1',1,{type:'card',index:0,card:{id:'n5'}},'2026-12-18T00:00:02.000Z')
];
let state=replayArcadeRows(rows);
assert.equal(state.total,10,'Supernova doubles the next Galaxy card');
assert.equal(state.turn,B,'Turn syncs to the other player after a card');

const jamRows=[
 start('jam-game','galaxy',{deck:[],hands:{[A]:[{id:'jam-main',label:'2',value:2,type:'number'}],[B]:[]},chanceHands:{[A]:[
  {uid:'jam-1',id:'jam',label:'Solar Flare',icon:'✨',desc:'skip'},
  {uid:'trim-1',id:'trim',label:'Nebula Cut',icon:'🌌',desc:'trim'}
 ],[B]:[]}}),
 row('jam-first',A,B,'jam-game',0,{type:'chance',index:0,cardId:'jam-1'},'2026-12-18T00:00:01.000Z'),
 row('jam-second',A,B,'jam-game',1,{type:'chance',index:0,cardId:'trim-1'},'2026-12-18T00:00:02.000Z'),
 row('jam-main-card',A,B,'jam-game',2,{type:'card',index:0,card:{id:'jam-main'}},'2026-12-18T00:00:03.000Z')
];
state=replayArcadeRows(jamRows);
assert.equal(state.turn,A,'Solar Flare must still skip the opponent after another chance card is used');
assert.equal(state.effects[B].skip,false,'the skipped turn is consumed only after the active player finishes their card');
assert.deepEqual(replayArcadeRows(rows),replayArcadeRows(rows),'event replay must be deterministic on both devices');



const roomId='ready-room-42',roomFirst=pickFirstPlayer(roomId,[A,B]),roomSecond=roomFirst===A?B:A;
assert.ok([A,B].includes(roomFirst),'random starter must be one of the room members');
assert.equal(pickFirstPlayer(roomId,[A,B]),pickFirstPlayer(roomId,[B,A]),'both devices derive the same starter independent of player array order');
const roomRows=[
 row('room-start',A,B,roomId,0,{type:'start',phase:'waiting',kind:'turnbase',target:42,deck:[],hands:{[roomFirst]:[{id:'target-card',label:'42',value:42,type:'number'}],[roomSecond]:[]},chanceHands:{[A]:[],[B]:[]}},'2026-12-19T00:00:00.000Z'),
 row('ready-a',A,B,roomId,0,{type:'ready'},'2026-12-19T00:00:01.000Z'),
 row('ready-a-retry',A,B,roomId,0,{type:'ready'},'2026-12-19T00:00:01.500Z'),
 row('ready-b',B,A,roomId,0,{type:'ready'},'2026-12-19T00:00:02.000Z'),
 row('target-win',roomFirst,roomSecond,roomId,2,{type:'card',index:0,card:{id:'target-card'}},'2026-12-19T00:00:03.000Z')
];
state=replayArcadeRows(roomRows);
assert.equal(state.phase,'playing','room starts only after both players are ready');
assert.deepEqual(state.ready,{[A]:true,[B]:true},'both ready states are shared');
assert.equal(state.turn,null,'the game ends immediately when the custom target is reached');
assert.equal(state.winner,roomFirst,'custom target determines the winner');
assert.equal(state.target,42,'custom target is stored in the shared room start event');

const legacyGalaxy=replayArcadeRows([
 row('old-galaxy',A,B,'old-galaxy',0,{type:'start',kind:'galaxy',deck:[],hands:{[A]:[{id:'old-35',value:35,type:'number'}],[B]:[]}},'2026-12-18T00:00:00.000Z'),
 row('old-35-card',A,B,'old-galaxy',0,{type:'card',index:0,card:{id:'old-35'}},'2026-12-18T00:00:01.000Z')
]);
assert.equal(legacyGalaxy.target,35,'legacy Galaxy 35 rounds retain their original target');
assert.equal(legacyGalaxy.kind,'turnbase','legacy Galaxy 35 is displayed under the new Turn Base identity');
assert.equal(legacyGalaxy.winner,A,'legacy target 35 still resolves correctly');

const winRows=[];
for(let i=0;i<3;i++){
 const id=`streak-${i}`;
 winRows.push(row(`start-${id}`,A,B,id,0,{type:'start',kind:'galaxy',hands:{[A]:[{id:`win-${i}`,label:'35',value:35,type:'number'}],[B]:[]},deck:[],chanceHands:{[A]:[],[B]:[]}},`2026-12-18T00:00:0${i*2}.000Z`));
 winRows.push(row(`win-card-${i}`,A,B,id,0,{type:'card',index:0,card:{id:`win-${i}`}},`2026-12-18T00:00:0${i*2+1}.000Z`));
}
state=replayArcadeRows(winRows);
assert.equal(state.winner,A);
assert.equal(state.loseStreak[B],3,'losing streak must persist across rounds');
assert.equal(dealChanceCards('snakes',[A,B],state.loseStreak)[B].length,10);

const snakeId='snake-1';
const savedBoard={3:20,25:4,40:55,70:90,88:60,95:75,10:18,30:50,45:22,60:35,72:42,82:96};
state=replayArcadeRows([
 start(snakeId,'snakes',{board:savedBoard,chanceHands:{[A]:[{uid:'boost-1',id:'boost'}],[B]:[]}}),
 row('snake-chance',A,B,snakeId,0,{type:'chance',index:0,cardId:'boost-1'},'2026-12-18T00:00:01.000Z')
]);
assert.equal(state.pos[A],20,'Jet Boots applies the same saved randomized board on replay');
assert.deepEqual(state.board,savedBoard,'the board layout is persisted in the shared start event');

const rouletteId='roulette-1';
state=replayArcadeRows([
 start(rouletteId,'roulette',{capsules:['bomb','safe'],chanceHands:{[A]:[{uid:'shield-1',id:'shield'}],[B]:[]}}),
 row('roulette-chance',A,B,rouletteId,0,{type:'chance',index:0,cardId:'shield-1'},'2026-12-18T00:00:01.000Z'),
 row('roulette-bomb',A,B,rouletteId,1,{type:'roulette',index:0},'2026-12-18T00:00:02.000Z')
]);
assert.equal(state.winner,null,'Bomb Shield prevents the bomb from ending the round');
assert.equal(state.scores[A],1);
assert.equal(state.turn,B);

console.log('Game Zone tests passed: non-negative deck, chance effects, lose streak bonus, snakes, roulette, and turn replay.');
