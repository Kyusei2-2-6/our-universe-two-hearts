/* Game Zone v7 — pilihan pemain nyata, state direplay dari event bersama. */
const esc=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
export function isArcadeRow(row){const m=row?.metadata;return m?.game==='arcade'&&(m.type==='event'||!!m.action_data);}
const JUMPS={4:14,9:31,20:38,28:84,40:59,51:67,63:81,71:91,17:7,54:34,62:19,64:60,87:24,93:73,95:75,99:78};
export function createRandomBoard(){
 const board={},starts=new Set(),destinations=new Set();
 const add=(up)=>{
  let tries=0;
  while(tries++<500){
   const from=2+Math.floor(Math.random()*96),span=up?8+Math.floor(Math.random()*28):8+Math.floor(Math.random()*34);
   const to=up?Math.min(99,from+span):Math.max(2,from-span);
   if(to===from||starts.has(from)||starts.has(to)||destinations.has(from)||destinations.has(to))continue;
   starts.add(from);destinations.add(to);board[from]=to;return true;
  }
  return false;
 };
 for(let i=0;i<6;i++)add(true);
 for(let i=0;i<6;i++)add(false);
 return board;
}
const shuffle=a=>{const x=[...a];for(let i=x.length-1;i>0;i--){const j=Math.floor(Math.random()*(i+1));[x[i],x[j]]=[x[j],x[i]];}return x;};
const fresh=(loseStreak={})=>({gameId:null,kind:null,phase:null,ready:{},target:35,players:[],turn:null,seq:0,pos:{},scores:{},winner:null,deck:[],hands:{},total:0,capsules:[],chanceHands:{},loseStreak:{...loseStreak},effects:{},log:[]});
export function pickFirstPlayer(gameId,players){const ordered=[...(players||[])].sort();if(!ordered.length)return null;const key=String(gameId||'')+'|'+ordered.join('|');let hash=2166136261;for(let i=0;i<key.length;i++){hash^=key.charCodeAt(i);hash=Math.imul(hash,16777619);}return ordered[(hash>>>0)%ordered.length];}
const isTurnBase=kind=>kind==='turnbase'||kind==='galaxy';
const chanceCatalog={
 galaxy:[
  {id:'trim',label:'Nebula Cut',icon:'🌌',desc:'Kurangi total 5 poin (minimum 0).'},
  {id:'double',label:'Supernova',icon:'☀️',desc:'Nilai kartu angka berikutnya menjadi dua kali lipat.'},
  {id:'shield',label:'Perisai Kosmik',icon:'🛡️',desc:'Lindungi diri dari satu kali melewati target.'},
  {id:'gravity',label:'Gravitasi',icon:'🪐',desc:'Kurangi total 3 poin (minimum 0).'},
  {id:'echo',label:'Echo Turn',icon:'🔁',desc:'Setelah memainkan kartu berikutnya, giliranmu tetap.'},
  {id:'jam',label:'Solar Flare',icon:'✨',desc:'Lawan kehilangan satu kesempatan giliran berikutnya.'},
  {id:'meteor',label:'Meteor Shower',icon:'☄️',desc:'Kurangi total 8 poin (minimum 0).'},
  {id:'focus',label:'Quantum Focus',icon:'🔭',desc:'Gandakan nilai kartu angka berikutnya.'}
 ],
 snakes:[
  {id:'boost',label:'Jet Boots',icon:'🚀',desc:'Maju 3 petak setelah efek ular/tangga dihitung.'},
  {id:'shield',label:'Anti Venom',icon:'🧪',desc:'Lindungi diri dari satu gigitan ular.'},
  {id:'trap',label:'Cosmic Trap',icon:'🕸️',desc:'Mundur-kan pasangan 3 petak.'},
  {id:'reroll',label:'Lucky Dice',icon:'🎲',desc:'Dapatkan satu giliran lempar tambahan.'},
  {id:'ladder',label:'Sky Ladder',icon:'🪜',desc:'Naik 5 petak; tetap periksa ular/tangga.'},
  {id:'swap',label:'Gravity Flip',icon:'🌀',desc:'Tukar posisi dengan pasangan.'},
  {id:'spring',label:'Spring Shoes',icon:'👟',desc:'Maju 2 petak dan periksa ular/tangga.'},
  {id:'teleport',label:'Wormhole',icon:'🌀',desc:'Pindah ke tangga terdekat di depanmu.'}
 ],
 roulette:[
  {id:'shield',label:'Bomb Shield',icon:'🛡️',desc:'Selamat dari satu bom yang kamu buka.'},
  {id:'defuse',label:'Defuser',icon:'🧰',desc:'Jinakkan satu kapsul bom secara acak.'},
  {id:'peek',label:'X-Ray',icon:'👁️',desc:'Tandai kapsul bom agar bisa dihindari.'},
  {id:'double',label:'Lucky Star',icon:'⭐',desc:'Kapsul aman berikutnya memberi 2 poin.'},
  {id:'steal',label:'Score Swipe',icon:'🪄',desc:'Ambil 1 poin dari pasangan (minimum skor 0).'},
  {id:'shuffle',label:'Chaos Shuffle',icon:'🔀',desc:'Acak ulang posisi kapsul yang tersisa.'},
  {id:'bonus',label:'Golden Fuse',icon:'🏅',desc:'Dapatkan 2 poin langsung.'},
  {id:'freeze',label:'Time Freeze',icon:'⏳',desc:'Lewati giliran pasangan berikutnya.'}
 ]
};
const chanceCard=(kind,index)=>{const list=chanceCatalog[isTurnBase(kind)?'galaxy':kind]||[];const item=list[Math.floor(Math.random()*list.length)];return{...item,uid:`${kind}-${index}-${crypto.randomUUID?.()||Math.random().toString(36).slice(2)}`};};
function dealChance(kind,players,streak={}){
 const hands={};for(const id of players){const count=5+(Number(streak[id]||0)>=3?5:0);hands[id]=Array.from({length:count},(_,i)=>chanceCard(kind,i));}
 return hands;
}
function finish(n,winner){
 const loser=n.players.find(id=>id!==winner);
 n.winner=winner;
 n.loseStreak={...(n.loseStreak||{}),[winner]:0};
 if(loser)n.loseStreak[loser]=(n.loseStreak[loser]||0)+1;
 n.turn=null;
 return n;
}
function applyJump(position,board=JUMPS){
 if(position<0)return 0;
 const jump=board?.[position];return jump||position;
}
function reduce(s,row){
 if(!isArcadeRow(row))return s;const m=row.metadata||{},a=m.action||m.action_data||{};
 if(a.type==='start'){
  const players=[row.sender_id,row.recipient_id],streak={...(s.loseStreak||{})};
  const legacy=a.kind==='galaxy',kind=legacy?'turnbase':a.kind;
  return {...fresh(streak),gameId:m.gameId||`legacy-${row.id}`,kind,phase:a.phase==='waiting'?'waiting':'playing',ready:a.phase==='waiting'?{[row.sender_id]:false,[row.recipient_id]:false}:{},target:Number.isInteger(Number(a.target))&&Number(a.target)>=5&&Number(a.target)<=999?Number(a.target):35,board:a.board&&Object.keys(a.board).length?a.board:{...JUMPS},players,turn:a.phase==='waiting'?null:row.sender_id,seq:0,pos:{[row.sender_id]:0,[row.recipient_id]:0},scores:{[row.sender_id]:0,[row.recipient_id]:0},deck:(a.deck||[]).filter(card=>Number(card?.value??0)>=0),hands:Object.fromEntries(Object.entries(a.hands||{}).map(([id,hand])=>[id,(hand||[]).filter(card=>Number(card?.value??0)>=0)])),capsules:a.capsules||[],chanceHands:a.chanceHands||{},effects:{[row.sender_id]:{},[row.recipient_id]:{}},log:[]};
 }
 if(a.type==='end'&&s.gameId&&(!m.gameId||m.gameId===s.gameId))return fresh(s.loseStreak);
 if(!s.gameId||m.gameId!==s.gameId)return s;
 if(a.type==='ready'&&s.phase==='waiting'&&s.players.includes(row.sender_id)){
  // Ready events are idempotent: stale/retried submissions must not advance the shared sequence.
  if(s.ready?.[row.sender_id])return s;
  const ready={...s.ready,[row.sender_id]:true},bothReady=s.players.every(id=>ready[id]);
  return {...s,ready,phase:bothReady?'playing':'waiting',turn:bothReady?pickFirstPlayer(s.gameId,s.players):null,seq:s.seq+1,log:[...s.log.slice(-10),{by:row.sender_id,type:'ready'}]};
 }
 if(s.phase!=='playing'||s.winner||row.sender_id!==s.turn||m.seq!==s.seq)return s;
 const other=s.players.find(x=>x!==row.sender_id);
 let n={...s,seq:s.seq+1,log:[...s.log.slice(-10),{by:row.sender_id,...a}]};
 if(a.type==='chance'){
  const hand=[...(s.chanceHands?.[row.sender_id]||[])],card=hand[a.index];
  if(!card||card.uid!==a.cardId)return s;
  hand.splice(a.index,1);n.chanceHands={...s.chanceHands,[row.sender_id]:hand};
  const fx={...(s.effects?.[row.sender_id]||{})};
  if(isTurnBase(s.kind)){
   if(card.id==='trim')n.total=Math.max(0,s.total-5);
   else if(card.id==='gravity')n.total=Math.max(0,s.total-3);
   else if(card.id==='double')fx.doubleNext=true;
   else if(card.id==='shield')fx.shield=true;
   else if(card.id==='echo')fx.echo=true;
   else if(card.id==='jam'||card.id==='meteor'){if(card.id==='meteor')n.total=Math.max(0,s.total-8);else n.effects={...s.effects,[other]:{...(s.effects?.[other]||{}),skip:true}};}
   else if(card.id==='focus')fx.doubleNext=true;
  }else if(s.kind==='snakes'){
   if(card.id==='shield')fx.snakeShield=true;
   else if(card.id==='reroll')fx.reroll=true;
   else if(card.id==='boost'){n.pos={...s.pos,[row.sender_id]:applyJump(Math.min(100,(s.pos[row.sender_id]||0)+3),s.board||JUMPS)};if(n.pos[row.sender_id]===100)return finish(n,row.sender_id);}
   else if(card.id==='ladder'){n.pos={...s.pos,[row.sender_id]:applyJump(Math.min(100,(s.pos[row.sender_id]||0)+5),s.board||JUMPS)};if(n.pos[row.sender_id]===100)return finish(n,row.sender_id);}
   else if(card.id==='trap')n.pos={...s.pos,[other]:Math.max(0,(s.pos[other]||0)-3)};
   else if(card.id==='swap')n.pos={...s.pos,[row.sender_id]:s.pos[other]||0,[other]:s.pos[row.sender_id]||0};
   else if(card.id==='spring'){n.pos={...s.pos,[row.sender_id]:applyJump(Math.min(100,(s.pos[row.sender_id]||0)+2),s.board||JUMPS)};if(n.pos[row.sender_id]===100)return finish(n,row.sender_id);}
   else if(card.id==='teleport'){const current=s.pos[row.sender_id]||0;const ladder=Object.keys(s.board||JUMPS).map(Number).filter(pos=>(s.board||JUMPS)[pos]>pos&&pos>current).sort((a,b)=>a-b)[0];n.pos={...s.pos,[row.sender_id]:ladder?(s.board||JUMPS)[ladder]:applyJump(Math.min(100,current+5),s.board||JUMPS)};if(n.pos[row.sender_id]===100)return finish(n,row.sender_id);}
  }else if(s.kind==='roulette'){
   if(card.id==='shield')fx.shield=true;
   else if(card.id==='double')fx.doubleNext=true;
   else if(card.id==='defuse'){const capsules=[...s.capsules],bomb=capsules.indexOf('bomb');if(bomb>=0)capsules[bomb]='safe';n.capsules=capsules;}
   else if(card.id==='peek')fx.peek=true;
   else if(card.id==='steal')n.scores={...s.scores,[row.sender_id]:(s.scores[row.sender_id]||0)+1,[other]:Math.max(0,(s.scores[other]||0)-1)};
   else if(card.id==='shuffle')n.capsules=Array.isArray(a.shuffledCapsules)?[...a.shuffledCapsules]:s.capsules;
   else if(card.id==='bonus')n.scores={...s.scores,[row.sender_id]:(s.scores[row.sender_id]||0)+2};
   else if(card.id==='freeze')n.effects={...s.effects,[other]:{...(s.effects?.[other]||{}),skip:true}};
  }
  n.effects={...n.effects,[row.sender_id]:fx};
  // Keep the opponent's skip pending until the active player finishes the main card.
  return n;
 }
 if(a.type==='roll'&&s.kind==='snakes'){
  const old=s.pos[row.sender_id]||0;let p=old+a.roll;
  if(p<=100)p=applyJump(p,s.board||JUMPS);else p=old;
  const fx={...(s.effects?.[row.sender_id]||{})};
  if(fx.snakeShield&&(s.board||JUMPS)[old+a.roll]!==undefined&&(s.board||JUMPS)[old+a.roll]<(old+a.roll)){p=Math.min(100,old+a.roll);fx.snakeShield=false;}
  if(fx.boostNext){p=applyJump(Math.min(100,p+3),s.board||JUMPS);fx.boostNext=false;}
  n.pos={...s.pos,[row.sender_id]:p};n.effects={...s.effects,[row.sender_id]:fx};
  if(p===100)return finish(n,row.sender_id);
  const reroll=fx.reroll;fx.reroll=false;n.effects={...n.effects,[row.sender_id]:fx};
  n.turn=(a.roll===6||reroll)?row.sender_id:other;
  return n;
 }
 if(a.type==='roulette'&&s.kind==='roulette'){
  const capsules=[...s.capsules];if(!Number.isInteger(a.index)||!capsules[a.index])return s;
  const result=capsules[a.index];capsules.splice(a.index,1);n.capsules=capsules;
  const fx={...(s.effects?.[row.sender_id]||{})};fx.peek=false;
  if(result==='bomb'&&fx.shield){fx.shield=false;n.scores={...s.scores,[row.sender_id]:(s.scores[row.sender_id]||0)+1};n.turn=s.effects?.[other]?.skip?row.sender_id:other;if(s.effects?.[other]?.skip)n.effects={...s.effects,[other]:{...s.effects[other],skip:false}};if(!capsules.length)n.capsules=Array.isArray(a.nextCapsules)?[...a.nextCapsules]:[];}
  else if(result==='bomb')return finish({...n,scores:{...s.scores,[other]:(s.scores[other]||0)+3}},other);
  else{const points=fx.doubleNext?2:1;fx.doubleNext=false;fx.peek=false;n.scores={...s.scores,[row.sender_id]:(s.scores[row.sender_id]||0)+points};n.turn=s.effects?.[other]?.skip?row.sender_id:other;if(s.effects?.[other]?.skip)n.effects={...s.effects,[other]:{...s.effects[other],skip:false}};if(!capsules.length)n.capsules=Array.isArray(a.nextCapsules)?[...a.nextCapsules]:[];}
  n.effects={...n.effects,[row.sender_id]:fx};return n;
 }
 if(a.type==='card'&&isTurnBase(s.kind)){
  // Format lama: value dan sisa deck tersedia, tetapi index/card/hands tidak tersimpan.
  if(!Number.isInteger(a.index)&&!a.card&&Number.isFinite(a.value)&&a.value>=0&&Array.isArray(a.deck)){
   const total=s.total+a.value;n.total=total;n.deck=[...a.deck];
   if(total>s.target){if(s.effects?.[row.sender_id]?.shield){n.total=Math.max(0,s.target-1);n.effects={...s.effects,[row.sender_id]:{...s.effects[row.sender_id],shield:false}};n.turn=other;}else return finish({...n,scores:{...s.scores,[other]:(s.scores[other]||0)+3}},other);}
   else if(total===s.target)return finish({...n,scores:{...s.scores,[row.sender_id]:(s.scores[row.sender_id]||0)+3}},row.sender_id);
   else n.turn=other;
  }else{
   const hand=[...(s.hands[row.sender_id]||[])],index=a.index;
   if(!Number.isInteger(index)||!hand[index]||hand[index].id!==a.card?.id||Number(hand[index].value||0)<0)return s;
   const card=hand.splice(index,1)[0],fx={...(s.effects?.[row.sender_id]||{})};
   const value=(card.value||0)*(fx.doubleNext?2:1);fx.doubleNext=false;
   const total=s.total+value;let deck=[...s.deck];if(deck.length)hand.push(deck.shift());
   n.deck=deck;n.hands={...s.hands,[row.sender_id]:hand};n.total=total;n.effects={...s.effects,[row.sender_id]:fx};
   if(total>s.target){if(fx.shield){n.total=Math.max(0,s.target-1);fx.shield=false;n.effects={...n.effects,[row.sender_id]:fx};n.turn=other;}else return finish({...n,scores:{...s.scores,[other]:(s.scores[other]||0)+3}},other);}
   else if(total===s.target)return finish({...n,scores:{...s.scores,[row.sender_id]:(s.scores[row.sender_id]||0)+3}},row.sender_id);
   else if(fx.echo){fx.echo=false;n.effects={...n.effects,[row.sender_id]:fx};n.turn=row.sender_id;}
   else if(s.effects?.[other]?.skip){n.effects={...n.effects,[other]:{...s.effects[other],skip:false}};n.turn=row.sender_id;}
   else n.turn=card.type==='reverse'?row.sender_id:other;
  }
 }
 return n;
}
export function makeDeck(){let d=[];for(let v=1;v<=10;v++)for(let i=0;i<4;i++)d.push({id:`n${v}-${i}`,label:String(v),value:v,type:'number'});for(let i=0;i<2;i++)d.push({id:`r${i}`,label:'↶',value:0,type:'reverse'});return shuffle(d);}

const SVG_NS='http://www.w3.org/2000/svg';
function arcadePoint(n){
 const index=n-1,row=Math.floor(index/10),offset=index%10,col=row%2?9-offset:offset;
 return{x:col*10+5,y:95-row*10};
}
function arcadeBoardArt(board=JUMPS){
 const svg=document.createElementNS(SVG_NS,'svg');svg.setAttribute('viewBox','0 0 100 100');svg.setAttribute('class','gz-board-art');svg.setAttribute('aria-hidden','true');
 let si=0;
 for(const[from,to]of Object.entries(board)){
  const a=arcadePoint(Number(from)),b=arcadePoint(to),dx=b.x-a.x,dy=b.y-a.y,len=Math.hypot(dx,dy)||1,nx=-dy/len*1.15,ny=dx/len*1.15;
  const group=document.createElementNS(SVG_NS,'g');
  if(to>Number(from)){
   for(const sign of[-1,1]){const line=document.createElementNS(SVG_NS,'line');line.setAttribute('x1',a.x+nx*sign);line.setAttribute('y1',a.y+ny*sign);line.setAttribute('x2',b.x+nx*sign);line.setAttribute('y2',b.y+ny*sign);line.setAttribute('class','gz-ladder-rail');group.append(line);}
   const count=Math.max(3,Math.round(len/4));for(let j=1;j<count;j++){const t=j/count,line=document.createElementNS(SVG_NS,'line');line.setAttribute('x1',a.x+dx*t-nx);line.setAttribute('y1',a.y+dy*t-ny);line.setAttribute('x2',a.x+dx*t+nx);line.setAttribute('y2',a.y+dy*t+ny);line.setAttribute('class','gz-ladder-rung');group.append(line);}
  }else{
   const amp=Math.min(7,len*.22),d=`M${a.x} ${a.y} C${a.x+dx/3+nx*amp} ${a.y+dy/3+ny*amp},${a.x+dx*2/3-nx*amp} ${a.y+dy*2/3-ny*amp},${b.x} ${b.y}`;
   const body=document.createElementNS(SVG_NS,'path');body.setAttribute('d',d);body.setAttribute('class',`gz-snake-body snake-${si++%5}`);group.append(body);
   const head=document.createElementNS(SVG_NS,'circle');head.setAttribute('cx',a.x);head.setAttribute('cy',a.y);head.setAttribute('r','2.1');head.setAttribute('class','gz-snake-head');group.append(head);
   const eye1=document.createElementNS(SVG_NS,'circle');eye1.setAttribute('cx',a.x-.65);eye1.setAttribute('cy',a.y-.55);eye1.setAttribute('r','.35');eye1.setAttribute('class','gz-snake-eye');
   const eye2=eye1.cloneNode();eye2.setAttribute('cx',a.x+.65);group.append(eye1,eye2);
   const tail=document.createElementNS(SVG_NS,'circle');tail.setAttribute('cx',b.x);tail.setAttribute('cy',b.y);tail.setAttribute('r','1.1');tail.setAttribute('class','gz-snake-tail');group.append(tail);
  }
  svg.append(group);
 }
 return svg;
}
export function replayArcadeRows(rows){return [...(rows||[])].sort((a,b)=>String(a.created_at||'').localeCompare(String(b.created_at||''))||String(a.id||'').localeCompare(String(b.id||''))).reduce(reduce,fresh());}
export function dealChanceCards(kind,players,streak={}){return dealChance(kind,players,streak);}
export function getChanceCatalog(kind){return (chanceCatalog[kind]||[]).map(card=>({...card}));}
export function createArcade({getContext,load,send,toast=()=>{}}){let rows=[],ids=new Set(),s=fresh(),opened=false,root=null,view='lobby',busy=false,modal=null,selectedTarget=35;
 const me=()=>getContext(),myTurn=()=>s.phase==='playing'&&s.turn===me().userId,name=id=>id===me().userId?(me().myName||'Kamu'):(me().partnerName||'Pasangan');
 function ingest(input){let changed=false;for(const r of(Array.isArray(input)?input:[input]))if(r&&isArcadeRow(r)&&!ids.has(r.id)){ids.add(r.id);rows.push(r);changed=true;}if(changed){rows.sort((a,b)=>String(a.created_at).localeCompare(String(b.created_at))||String(a.id).localeCompare(String(b.id)));s=rows.reduce(reduce,fresh());if(s.gameId&&view==='lobby'&&!s.winner)view=s.phase==='waiting'?'room':s.kind;if(s.gameId&&view==='room'&&s.phase==='playing')view=s.kind;if(!s.gameId)view='lobby';if(opened)render();}return s;}
 function reset(){rows=[];ids.clear();s=fresh();close();}
 function el(tag,cls,txt){let n=document.createElement(tag);if(cls)n.className=cls;if(txt!==undefined)n.textContent=txt;return n;}
 function ensure(){if(root)return;const link=document.createElement('link');link.rel='stylesheet';link.href=new URL('../../css/game-zone.css?v=8.3.0',import.meta.url).href;document.head.append(link);root=el('section','gz-overlay');root.hidden=true;root.setAttribute('role','dialog');root.setAttribute('aria-modal','true');root.setAttribute('aria-label','Our Universe Arcade');root.setAttribute('data-capture-ignore','true');document.body.append(root);}
 function button(txt,fn,cls='gz-btn'){const b=el('button',cls,txt);b.type='button';b.onclick=fn;return b;}
 let pollTimer=null,pollBusy=false;
 async function refresh(){if(!opened||pollBusy)return;pollBusy=true;try{const before=s.gameId;ingest(await load());if(s.gameId&&view==='lobby'&&!s.winner)view=s.phase==='waiting'?'room':s.kind;if(!s.gameId)view='lobby';if(before!==s.gameId&&opened)render();}catch(error){console.warn('[GAME ZONE] Sinkronisasi cadangan gagal:',error?.message||error);}finally{pollBusy=false;}}
 function close(){if(root)root.hidden=true;opened=false;modal=null;if(pollTimer){clearInterval(pollTimer);pollTimer=null;}}
 function open(){ensure();opened=true;root.hidden=false;view=s.gameId&&!s.winner?(s.phase==='waiting'?'room':s.kind):'lobby';render();if(!pollTimer)pollTimer=setInterval(refresh,5000);refresh();}
 // Shared room contract: every Game Zone title must start through this function so both members enter the same SIAP flow.
 async function start(kind){if(!me().partnerId)return toast('Pasangan belum terhubung.',{type:'error'});if(s.gameId&&!s.winner)return toast('Selesaikan room atau permainan yang sedang aktif terlebih dahulu.',{type:'error'});const actualKind=kind==='galaxy'?'turnbase':kind;const deck=actualKind==='turnbase'?makeDeck():[];const board=actualKind==='snakes'?createRandomBoard():undefined;let hands={};if(actualKind==='turnbase'){hands[me().userId]=deck.splice(0,3);hands[me().partnerId]=deck.splice(0,3);}const capsules=actualKind==='roulette'?shuffle(['safe','safe','safe','safe','bomb']):[];const chanceHands=dealChance(actualKind,[me().userId,me().partnerId],s.loseStreak);const target=actualKind==='turnbase'?Math.max(5,Math.min(999,Number(selectedTarget)||35)):35;const started=await commit({type:'start',phase:'waiting',kind:actualKind,target,deck,hands,capsules,chanceHands,...(board?{board}:{})},'');if(started)view='room';render();}
 async function endActive(){
 if(!s.gameId){toast('Tidak ada permainan aktif.',{type:'error'});return;}
 if(busy){toast('Masih ada aksi sebelumnya yang belum selesai disinkronkan. Tunggu sebentar.',{type:'error'});return;}
 if(!confirm('Akhiri permainan ini untuk kedua pemain?'))return;const ended=await commit({type:'end'},'');if(!ended)return;view='lobby';render();}
 async function commit(action,body=''){const roomAction=['start','end','ready'].includes(action.type);if(busy||(!myTurn()&&!roomAction)|| (action.type==='ready'&&(s.phase!=='waiting'||s.ready?.[me().userId])))return false;busy=true;render();try{const row=await send({game:'arcade',type:'event',gameId:action.type==='start'?crypto.randomUUID():s.gameId,seq:action.type==='start'?0:s.seq,action},body);ingest(row);return true;}catch(e){
 console.error('[GAME ZONE] Gagal menyimpan aksi:',e);
 const detail=e?.message||e?.details||e?.hint||String(e);
 toast('Aksi belum tersinkron: '+detail,{type:'error',duration:6500});
 return false;
}finally{busy=false;render();}}
 function openPicker(kind){modal=kind;render();}
 function closePicker(){modal=null;render();}
 function render(){ensure();root.replaceChildren();const shell=el('div','gz-shell'),head=el('header','gz-head');head.append(el('div','','✦ OUR UNIVERSE ARCADE'));head.append(button('×',close,'gz-close'));shell.append(head);
 if(view==='lobby'||!s.gameId){const intro=el('div','gz-intro');intro.append(el('h2','','Game Zone'),el('p','','Buat room bersama. Kedua pemain wajib siap sebelum permainan dimulai.'));shell.append(intro);const targetWrap=el('label','gz-target-setting','Target Turn Base');const targetInput=el('input','gz-target-input');targetInput.type='number';targetInput.min='5';targetInput.max='999';targetInput.step='1';targetInput.value=String(selectedTarget);targetInput.addEventListener('input',()=>{selectedTarget=Math.max(5,Math.min(999,Number(targetInput.value)||35));});targetWrap.append(targetInput);shell.append(targetWrap);const grid=el('div','gz-grid');[['snakes','🎲','Ular Tangga','Bidak dua pemain · papan 100 petak'],['roulette','💣','Cosmic Bomb Roulette','Pilih kapsul sendiri · hindari bom'],['turnbase','🌌','Turn Base','Pilih target angka sendiri · jangan melewatinya']].forEach(([k,i,t,d])=>{const c=el('button','gz-card');c.type='button';c.append(el('span','gz-card-icon',i),el('strong','',t),el('small','',d));c.onclick=()=>start(k);grid.append(c);});shell.append(grid);}
 else if(view==='room'||s.phase==='waiting'){shell.append(el('h2','gz-game-title','Ruang Tunggu'));shell.append(el('p','gz-turn',`Room ${s.gameId.slice(0,8)} · ${s.kind==='turnbase'?'Turn Base':s.kind==='snakes'?'Ular Tangga':'Cosmic Bomb Roulette'}`));if(isTurnBase(s.kind))shell.append(el('p','gz-turn',`Target permainan: ${s.target}`));const readyList=el('div','gz-players');s.players.forEach(id=>{const p=el('div',`gz-player ${s.ready?.[id]?'is-turn':''}`);p.append(el('b','',name(id)),el('strong','',s.ready?.[id]?'SIAP ✓':'BELUM SIAP'),el('small','',id===me().userId?'KAMU':'PASANGAN'));readyList.append(p);});shell.append(readyList);shell.append(el('p','gz-turn',s.ready?.[me().userId]?'Kamu sudah siap. Menunggu pasangan…':'Tekan Siap jika kamu sudah siap bermain.'));const readyBtn=button(busy?'Menyimpan…':s.ready?.[me().userId]?'Kamu sudah Siap ✓':'SIAP',()=>commit({type:'ready'},''));readyBtn.disabled=busy||Boolean(s.ready?.[me().userId]);shell.append(readyBtn);shell.append(button('Batalkan room',endActive,'gz-btn gz-secondary'));}

 else{const title={snakes:'🎲 Ular Tangga',roulette:'💣 Cosmic Bomb Roulette',galaxy:'🌌 Turn Base',turnbase:'🌌 Turn Base'}[s.kind];shell.append(el('h2','gz-game-title',title));const players=el('div','gz-players');s.players.forEach((id,i)=>{const p=el('div',`gz-player ${id===s.turn?'is-turn':''}`);p.append(el('b','',name(id)),el('strong','',s.kind==='snakes'?`Petak ${s.pos[id]||0}`:`Skor ${s.scores[id]||0}`),el('small','',id===s.turn?'GILIRAN SEKARANG':`Pemain ${i+1}`));players.append(p);});shell.append(players);
 if(s.kind==='snakes'){const board=el('div','gz-board');for(let r=9;r>=0;r--){let nums=Array.from({length:10},(_,i)=>r*10+i+1);if(r%2===1)nums.reverse();for(const n of nums){const cell=el('div','gz-cell');cell.append(el('span','gz-cell-num',String(n)));if((s.board||JUMPS)[n]){const up=(s.board||JUMPS)[n]>n;cell.classList.add(up?'gz-ladder':'gz-snake');cell.append(el('span','gz-cell-mark',up?'🪜':'🐍'));}const tokens=el('div','gz-tokens');s.players.forEach((id,i)=>{if((s.pos[id]||0)===n){const token=el('i',`gz-token ${i?'is-melly':'is-dedy'}`,i?'M':'D');token.title=name(id);tokens.append(token);}});cell.append(tokens);board.append(cell);}}board.append(arcadeBoardArt(s.board||JUMPS));shell.append(board);shell.append(el('p','gz-turn',s.winner?`🏆 ${name(s.winner)} menang!`:myTurn()?'Giliranmu. Lempar dadu.':`Menunggu ${name(s.turn)}…`));if(!s.winner)shell.append(button(busy?'Mengocok…':'🎲 Lempar dadu',()=>{const roll=1+Math.floor(Math.random()*6);commit({type:'roll',roll},'');}));}
 if(s.kind==='roulette'){shell.append(el('p','gz-turn',s.winner?`🏆 ${name(s.winner)} menang!`:myTurn()?'Pilih satu kapsul yang ingin kamu buka.':'Menunggu pasangan memilih kapsul…'));const capsules=el('div','gz-capsules');(s.capsules||[]).forEach((_,i)=>{const peek=s.effects?.[me().userId]?.peek;const b=button(peek&&_==='bomb'?'💥':'💣',()=>openPicker(`capsule:${i}`),`gz-capsule${peek&&_==='bomb'?' is-revealed':''}`);b.disabled=!myTurn()||busy;capsules.append(b);});shell.append(capsules);}
 if(isTurnBase(s.kind)){shell.append(el('div','gz-target-caption',`TARGET ${s.target}`));shell.append(el('div','gz-total',String(s.total)));shell.append(el('p','gz-turn',s.winner?`🏆 ${name(s.winner)} menang!`:myTurn()?'Pilih satu kartu dari tanganmu.':'Menunggu pasangan memainkan kartu…'));const hand=el('div','gz-hand');(s.hands[me().userId]||[]).forEach((card,i)=>{let suppressClick=false;const b=button(card.label,()=>{if(suppressClick){suppressClick=false;return;}openPicker(`card:${i}`);},'gz-card-choice');b.append(el('small','',card.type==='reverse'?'Balik giliran':'Kartu angka'));b.disabled=!myTurn()||busy;
 let dragStart=null;
 b.addEventListener('pointerdown',event=>{if(b.disabled)return;dragStart={x:event.clientX,y:event.clientY};b.setPointerCapture?.(event.pointerId);});
 b.addEventListener('pointerup',event=>{if(!dragStart)return;const dx=event.clientX-dragStart.x,dy=event.clientY-dragStart.y;dragStart=null;if(Math.abs(dx)>34&&Math.abs(dx)>Math.abs(dy)*1.15&&!b.disabled){event.preventDefault();event.stopPropagation();suppressClick=true;commit({type:'card',index:i,card:{id:card.id}},'');}});
 b.addEventListener('pointercancel',()=>{dragStart=null;});
 hand.append(b);});if(!hand.children.length&&!s.winner)hand.append(el('p','gz-muted','Tidak ada kartu tersisa.'));shell.append(hand);}
 const chanceHand=s.chanceHands?.[me().userId]||[];
 if(chanceHand.length){const chancePanel=el('section','gz-chance-panel');chancePanel.append(el('div','gz-chance-heading','✨ KARTU KESEMPATAN'),el('p','gz-chance-note',`Sisa ${chanceHand.length} kartu · gunakan saat giliranmu`));const chanceRow=el('div','gz-chance-row');chanceHand.forEach((card,i)=>{const b=button(`${card.icon} ${card.label}`,()=>openPicker(`chance:${i}`),'gz-chance-card');b.disabled=!myTurn()||busy||Boolean(s.winner);chanceRow.append(b);});chancePanel.append(chanceRow);shell.append(chancePanel);}
 if(s.winner)shell.append(button('Main lagi',()=>{view='lobby';s=fresh(s.loseStreak);render();},'gz-btn gz-secondary'));shell.append(button('Akhiri permainan untuk kedua pemain',endActive,'gz-btn gz-danger'));shell.append(button('← Menu Game Zone',()=>{view='lobby';render();},'gz-btn gz-secondary'));
 }
 if(modal){const shade=el('div','gz-modal-shade');const dialog=el('section','gz-modal');dialog.setAttribute('role','dialog');dialog.setAttribute('aria-modal','true');dialog.append(el('h3','','Pilih sekarang'),el('p','','Pilihanmu akan dibuka setelah kamu mengetuk konfirmasi.'));if(modal.startsWith('chance:')){const idx=Number(modal.split(':')[1]),card=s.chanceHands?.[me().userId]?.[idx];if(card){dialog.append(el('div','gz-picked-card',`${card.icon} ${card.label}`),el('p','gz-picked-desc',card.desc));dialog.append(button('Gunakan kartu kesempatan',()=>{closePicker();commit({type:'chance',index:idx,cardId:card.uid,...(card.id==='shuffle'?{shuffledCapsules:shuffle(s.capsules)}:{})},'✨ Kartu kesempatan digunakan!');},'gz-btn'));}}else if(modal.startsWith('capsule:')){const idx=Number(modal.split(':')[1]);dialog.append(el('div','gz-picked-capsule','🔮'));dialog.append(button('Buka kapsul ini',()=>{closePicker();const bomb=s.capsules[idx]==='bomb';commit({type:'roulette',index:idx,...(s.capsules.length===1?{nextCapsules:shuffle(['safe','safe','safe','safe','bomb'])}:{})},'');},'gz-btn'));}else{const idx=Number(modal.split(':')[1]),card=s.hands[me().userId]?.[idx];if(card){dialog.append(el('div','gz-picked-card',card.label),el('p','gz-picked-desc',card.type==='reverse'?'Balik arah giliran.':`Menambahkan ${card.value} ke total (target ${s.target}).`));dialog.append(button('Mainkan kartu ini',()=>{closePicker();commit({type:'card',index:idx,card:{id:card.id}},'');},'gz-btn'));}}dialog.append(button('Batal',closePicker,'gz-btn gz-secondary'));shade.append(dialog);shade.onclick=e=>{if(e.target===shade)closePicker();};shell.append(shade);}
 root.append(shell);}
 return{open,close,reset,ingest,isOpen:()=>opened};}
