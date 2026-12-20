import assert from 'node:assert/strict';
import { replayGame, emptyGame, applyGameRow, isGameRow, pickFirstPlayer, previewRoll } from '../js/features/snakes-ladders.js';

const A='player-a',B='player-b',C='outsider',gameId='snakes-ready-room';
const row=(id,sender,recipient,type,extra={},created_at='2026-12-20T00:00:00.000Z')=>({
  id,sender_id:sender,recipient_id:recipient,created_at,
  metadata:{game:'snakes',type,gameId,...extra}
});

const start=row('start',A,B,'start',{phase:'waiting'},'2026-12-20T00:00:00.000Z');
assert.ok(isGameRow(row('ready-check',A,B,'ready')));
let state=replayGame([start]);
assert.equal(state.phase,'waiting');
assert.equal(state.turn,null);
assert.deepEqual(state.ready,{[A]:false,[B]:false});
assert.equal(previewRoll(state,A,3),null,'players cannot roll before both are ready');

const readyA=row('ready-a',A,B,'ready',{},'2026-12-20T00:00:01.000Z');
const duplicateA=row('ready-a-retry',A,B,'ready',{},'2026-12-20T00:00:01.500Z');
const outsiderReady=row('outsider-ready',C,A,'ready',{},'2026-12-20T00:00:01.700Z');
const readyB=row('ready-b',B,A,'ready',{},'2026-12-20T00:00:02.000Z');
state=replayGame([start,readyA,duplicateA,outsiderReady,readyB]);
assert.equal(state.phase,'playing','the game starts after both room members are ready');
assert.deepEqual(state.ready,{[A]:true,[B]:true});
assert.equal(state.seq,2,'duplicate and outsider ready events must not advance sequence');
assert.equal(state.turn,pickFirstPlayer(gameId,[A,B]),'both clients derive the same first player');
assert.equal(pickFirstPlayer(gameId,[A,B]),pickFirstPlayer(gameId,[B,A]),'starter is independent of member order');

const first=state.turn,second=state.players.find(id=>id!==first);
const roll=row('first-roll',first,second,'roll',{seq:2,roll:1},'2026-12-20T00:00:03.000Z');
state=replayGame([start,readyA,duplicateA,outsiderReady,readyB,roll]);
assert.equal(state.pos[first],1);
assert.equal(state.turn,second,'normal roll transfers the turn after the room opens');

const legacyStart=row('legacy-start',A,B,'start',{},'2026-12-19T00:00:00.000Z');
const legacyRoll=row('legacy-roll',A,B,'roll',{seq:0,roll:6},'2026-12-19T00:00:01.000Z');
const legacy=replayGame([legacyStart,legacyRoll]);
assert.equal(legacy.phase,'playing','older active games remain playable without a ready-room migration');
assert.equal(legacy.pos[A],6);
assert.equal(legacy.turn,A,'legacy six-roll bonus is preserved');

const empty=emptyGame();
assert.equal(applyGameRow(empty,readyA),empty,'ready events without an active room are ignored');

console.log('Snakes & Ladders tests passed: shared ready room, idempotent readiness, deterministic starter, and legacy replay.');
