/* Game Zone v7 — pilihan pemain nyata, state direplay dari event bersama. */
const esc=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
export function isArcadeRow(row){const m=row?.metadata;return m?.game==='arcade'&&(m.type==='event'||!!m.action_data);}
const JUMPS={4:14,9:31,20:38,28:84,40:59,51:67,63:81,71:91,17:7,54:34,62:19,64:60,87:24,93:73,95:75,99:78};
const shuffle=a=>{const x=[...a];for(let i=x.length-1;i>0;i--){const j=Math.floor(Math.random()*(i+1));[x[i],x[j]]=[x[j],x[i]];}return x;};
const fresh=()=>({gameId:null,kind:null,players:[],turn:null,seq:0,pos:{},scores:{},winner:null,deck:[],hands:{},total:0,capsules:[],log:[]});
function reduce(s,row){
 if(!isArcadeRow(row))return s;const m=row.metadata||{},a=m.action||m.action_data||{};
 if(a.type==='start')return {...fresh(),gameId:m.gameId||`legacy-${row.id}`,kind:a.kind,players:[row.sender_id,row.recipient_id],turn:row.sender_id,seq:0,pos:{[row.sender_id]:0,[row.recipient_id]:0},scores:{[row.sender_id]:0,[row.recipient_id]:0},deck:a.deck||[],hands:a.hands||{},capsules:a.capsules||[],log:[]};
 if(a.type==='end'&&s.gameId&&(!m.gameId||m.gameId===s.gameId))return fresh();
 if(!s.gameId||m.gameId!==s.gameId||s.winner||row.sender_id!==s.turn||m.seq!==s.seq)return s;
 const other=s.players.find(x=>x!==row.sender_id);let n={...s,seq:s.seq+1,log:[...s.log.slice(-10),{by:row.sender_id,...a}]};
 if(a.type==='roll'&&s.kind==='snakes'){const old=s.pos[row.sender_id]||0;let p=old+a.roll;if(p<=100)p=JUMPS[p]||p;else p=old;n.pos={...s.pos,[row.sender_id]:p};if(p===100)n.winner=row.sender_id;else n.turn=a.roll===6?row.sender_id:other;}
 else if(a.type==='roulette'&&s.kind==='roulette'){const capsules=[...s.capsules];if(!Number.isInteger(a.index)||!capsules[a.index])return s;const result=capsules[a.index];capsules.splice(a.index,1);n.capsules=capsules;if(result==='bomb'){n.scores={...s.scores,[other]:(s.scores[other]||0)+3};n.winner=other;}else{n.scores={...s.scores,[row.sender_id]:(s.scores[row.sender_id]||0)+1};n.turn=other;if(!capsules.length)n.capsules=shuffle(['safe','safe','safe','safe','bomb']);}}
 else if(a.type==='card'&&s.kind==='galaxy'){
  // Format lama: value dan sisa deck tersedia, tetapi index/card/hands tidak tersimpan.
  if(!Number.isInteger(a.index)&&!a.card&&Number.isFinite(a.value)&&Array.isArray(a.deck)){
   const total=s.total+a.value;n.total=total;n.deck=[...a.deck];
   if(total>35){n.scores={...s.scores,[other]:(s.scores[other]||0)+3};n.winner=other;}
   else if(total===35){n.scores={...s.scores,[row.sender_id]:(s.scores[row.sender_id]||0)+3};n.winner=row.sender_id;}
   else n.turn=other;
  }else{
   const hand=[...(s.hands[row.sender_id]||[])];const index=a.index;if(!Number.isInteger(index)||!hand[index]||hand[index].id!==a.card?.id)return s;const card=hand.splice(index,1)[0];const total=s.total+(card.value||0);let deck=[...s.deck];if(deck.length)hand.push(deck.shift());n.deck=deck;n.hands={...s.hands,[row.sender_id]:hand};n.total=total;if(total>35){n.scores={...s.scores,[other]:(s.scores[other]||0)+3};n.winner=other;}else if(total===35){n.scores={...s.scores,[row.sender_id]:(s.scores[row.sender_id]||0)+3};n.winner=row.sender_id;}else n.turn=card.type==='reverse'?row.sender_id:other;
  }
}
 return n;
}
function makeDeck(){let d=[];for(let v=1;v<=10;v++)for(let i=0;i<4;i++)d.push({id:`n${v}-${i}`,label:String(v),value:v,type:'number'});for(let i=0;i<2;i++)d.push({id:`m${i}`,label:'−3',value:-3,type:'minus'});for(let i=0;i<2;i++)d.push({id:`r${i}`,label:'↶',value:0,type:'reverse'});return shuffle(d);}
export function createArcade({getContext,load,send,toast=()=>{}}){let rows=[],ids=new Set(),s=fresh(),opened=false,root=null,view='lobby',busy=false,modal=null;
 const me=()=>getContext(),myTurn=()=>s.turn===me().userId,name=id=>id===me().userId?(me().myName||'Kamu'):(me().partnerName||'Pasangan');
 function ingest(input){let changed=false;for(const r of(Array.isArray(input)?input:[input]))if(r&&isArcadeRow(r)&&!ids.has(r.id)){ids.add(r.id);rows.push(r);changed=true;}if(changed){rows.sort((a,b)=>String(a.created_at).localeCompare(String(b.created_at))||String(a.id).localeCompare(String(b.id)));s=rows.reduce(reduce,fresh());if(opened)render();}return s;}
 function reset(){rows=[];ids.clear();s=fresh();close();}
 function el(tag,cls,txt){let n=document.createElement(tag);if(cls)n.className=cls;if(txt!==undefined)n.textContent=txt;return n;}
 function ensure(){if(root)return;const link=document.createElement('link');link.rel='stylesheet';link.href=new URL('../../css/game-zone.css?v=7.0.0',import.meta.url).href;document.head.append(link);root=el('section','gz-overlay');root.hidden=true;root.setAttribute('role','dialog');root.setAttribute('aria-modal','true');root.setAttribute('aria-label','Our Universe Arcade');root.setAttribute('data-capture-ignore','true');document.body.append(root);}
 function button(txt,fn,cls='gz-btn'){const b=el('button',cls,txt);b.type='button';b.onclick=fn;return b;}
 function close(){if(root)root.hidden=true;opened=false;modal=null;}
 function open(){ensure();opened=true;root.hidden=false;view='lobby';render();load().then(data=>{ingest(data);if(s.gameId&&!s.winner){view=s.kind;render();}}).catch(()=>toast('Game Zone belum bisa memuat riwayat permainan.',{type:'error'}));}
 async function start(kind){if(!me().partnerId)return toast('Pasangan belum terhubung.',{type:'error'});if(s.gameId&&!s.winner&&!confirm('Akhiri permainan aktif dan mulai baru?'))return;if(s.gameId){const ended=await commit({type:'end'},'');if(!ended)return;}const deck=kind==='galaxy'?makeDeck():[];let hands={};if(kind==='galaxy'){hands[me().userId]=deck.splice(0,3);hands[me().partnerId]=deck.splice(0,3);}const capsules=kind==='roulette'?shuffle(['safe','safe','safe','safe','bomb']):[];const started=await commit({type:'start',kind,deck,hands,capsules},'');if(started)view=kind;render();}
 async function endActive(){
 if(!s.gameId){toast('Tidak ada permainan aktif.',{type:'error'});return;}
 if(busy){toast('Masih ada aksi sebelumnya yang belum selesai disinkronkan. Tunggu sebentar.',{type:'error'});return;}
 if(!confirm('Akhiri permainan ini untuk kedua pemain?'))return;const ended=await commit({type:'end'},'');if(!ended)return;view='lobby';render();}
 async function commit(action,body=''){if(busy||(!myTurn()&&!['start','end'].includes(action.type)))return false;busy=true;render();try{const row=await send({game:'arcade',type:'event',gameId:action.type==='start'?crypto.randomUUID():s.gameId,seq:action.type==='start'?0:s.seq,action},body);ingest(row);return true;}catch(e){
 console.error('[GAME ZONE] Gagal menyimpan aksi:',e);
 const detail=e?.message||e?.details||e?.hint||String(e);
 alert('GAGAL MENYIMPAN AKSI GAME\\n\\n'+detail);
 toast('Aksi belum tersinkron: '+detail,{type:'error'});
 return false;
}finally{busy=false;render();}}
 function openPicker(kind){modal=kind;render();}
 function closePicker(){modal=null;render();}
 function render(){ensure();root.replaceChildren();const shell=el('div','gz-shell'),head=el('header','gz-head');head.append(el('div','','✦ OUR UNIVERSE ARCADE'));head.append(button('×',close,'gz-close'));shell.append(head);
 if(view==='lobby'||!s.gameId){const intro=el('div','gz-intro');intro.append(el('h2','','Game Zone'),el('p','','Pilih permainan, lalu bergantian mengambil keputusan.'));shell.append(intro);const grid=el('div','gz-grid');[['snakes','🎲','Ular Tangga','Bidak dua pemain · papan 100 petak'],['roulette','💣','Cosmic Bomb Roulette','Pilih kapsul sendiri · hindari bom'],['galaxy','🌌','Galaxy 35','Pilih kartu dari tanganmu · jangan lewat 35']].forEach(([k,i,t,d])=>{const c=el('button','gz-card');c.type='button';c.append(el('span','gz-card-icon',i),el('strong','',t),el('small','',d));c.onclick=()=>start(k);grid.append(c);});shell.append(grid);}
 else{const title={snakes:'🎲 Ular Tangga',roulette:'💣 Cosmic Bomb Roulette',galaxy:'🌌 Galaxy 35'}[s.kind];shell.append(el('h2','gz-game-title',title));const players=el('div','gz-players');s.players.forEach((id,i)=>{const p=el('div',`gz-player ${id===s.turn?'is-turn':''}`);p.append(el('b','',name(id)),el('strong','',s.kind==='snakes'?`Petak ${s.pos[id]||0}`:`Skor ${s.scores[id]||0}`),el('small','',id===s.turn?'GILIRAN SEKARANG':`Pemain ${i+1}`));players.append(p);});shell.append(players);
 if(s.kind==='snakes'){const board=el('div','gz-board');for(let r=9;r>=0;r--){let nums=Array.from({length:10},(_,i)=>r*10+i+1);if(r%2===1)nums.reverse();for(const n of nums){const cell=el('div','gz-cell');cell.append(el('span','gz-cell-num',String(n)));if(JUMPS[n])cell.classList.add(JUMPS[n]>n?'gz-ladder':'gz-snake');const tokens=el('div','gz-tokens');s.players.forEach((id,i)=>{if((s.pos[id]||0)===n){const token=el('i',`gz-token ${i?'is-melly':'is-dedy'}`,i?'M':'D');token.title=name(id);tokens.append(token);}});cell.append(tokens);board.append(cell);}}shell.append(board);shell.append(el('p','gz-turn',s.winner?`🏆 ${name(s.winner)} menang!`:myTurn()?'Giliranmu. Lempar dadu.':`Menunggu ${name(s.turn)}…`));if(!s.winner)shell.append(button(busy?'Mengocok…':'🎲 Lempar dadu',()=>{const roll=1+Math.floor(Math.random()*6);commit({type:'roll',roll},'');}));}
 if(s.kind==='roulette'){shell.append(el('p','gz-turn',s.winner?`🏆 ${name(s.winner)} menang!`:myTurn()?'Pilih satu kapsul yang ingin kamu buka.':'Menunggu pasangan memilih kapsul…'));const capsules=el('div','gz-capsules');(s.capsules||[]).forEach((_,i)=>{const b=button('✦',()=>openPicker(`capsule:${i}`),'gz-capsule');b.disabled=!myTurn()||busy;capsules.append(b);});shell.append(capsules);}
 if(s.kind==='galaxy'){shell.append(el('div','gz-total',String(s.total)));shell.append(el('p','gz-turn',s.winner?`🏆 ${name(s.winner)} menang!`:myTurn()?'Pilih satu kartu dari tanganmu.':'Menunggu pasangan memainkan kartu…'));const hand=el('div','gz-hand');(s.hands[me().userId]||[]).forEach((card,i)=>{const b=button(card.label,()=>openPicker(`card:${i}`),'gz-card-choice');b.append(el('small','',card.type==='reverse'?'Balik giliran':card.type==='minus'?'Kurangi 3':'Kartu angka'));b.disabled=!myTurn()||busy;hand.append(b);});if(!hand.children.length&&!s.winner)hand.append(el('p','gz-muted','Tidak ada kartu tersisa.'));shell.append(hand);}
 if(s.winner)shell.append(button('Main lagi',()=>{view='lobby';s=fresh();render();},'gz-btn gz-secondary'));shell.append(button('Akhiri permainan untuk kedua pemain',endActive,'gz-btn gz-danger'));shell.append(button('← Menu Game Zone',()=>{view='lobby';render();},'gz-btn gz-secondary'));
 }
 if(modal){const shade=el('div','gz-modal-shade');const dialog=el('section','gz-modal');dialog.setAttribute('role','dialog');dialog.setAttribute('aria-modal','true');dialog.append(el('h3','','Pilih sekarang'),el('p','','Pilihanmu akan dibuka setelah kamu mengetuk konfirmasi.'));if(modal.startsWith('capsule:')){const idx=Number(modal.split(':')[1]);dialog.append(el('div','gz-picked-capsule','🔮'));dialog.append(button('Buka kapsul ini',()=>{closePicker();const bomb=s.capsules[idx]==='bomb';commit({type:'roulette',index:idx},'');},'gz-btn'));}else{const idx=Number(modal.split(':')[1]),card=s.hands[me().userId]?.[idx];if(card){dialog.append(el('div','gz-picked-card',card.label),el('p','gz-picked-desc',card.type==='reverse'?'Balik arah giliran.':card.type==='minus'?'Mengurangi total sebanyak 3.':`Menambahkan ${card.value} ke total.`));dialog.append(button('Mainkan kartu ini',()=>{closePicker();commit({type:'card',index:idx,card:{id:card.id}},'');},'gz-btn'));}}dialog.append(button('Batal',closePicker,'gz-btn gz-secondary'));shade.append(dialog);shade.onclick=e=>{if(e.target===shade)closePicker();};shell.append(shade);}
 root.append(shell);}
 return{open,close,reset,ingest,isOpen:()=>opened};}
