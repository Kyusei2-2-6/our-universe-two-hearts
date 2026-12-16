import { readdir, readFile, access } from 'node:fs/promises';
import { resolve, dirname, extname } from 'node:path';
import { spawnSync } from 'node:child_process';

const root=resolve('.');const ignored=new Set(['node_modules','_site','.git','.backups','.our-universe-backups']);const errors=[];const files=[];
async function walk(dir){for(const entry of await readdir(dir,{withFileTypes:true})){if(ignored.has(entry.name))continue;const path=resolve(dir,entry.name);if(entry.isDirectory())await walk(path);else files.push(path);}}
await walk(root);
for(const file of files.filter(file=>extname(file)==='.js'||extname(file)==='.mjs')){const result=spawnSync(process.execPath,['--check',file],{encoding:'utf8'});if(result.status!==0)errors.push(`${file}: ${result.stderr}`);const source=await readFile(file,'utf8');for(const match of source.matchAll(/from\s+['"](\.{1,2}\/[^'"]+)['"]/g)){const importRef=match[1].split('?')[0];let target=resolve(dirname(file),importRef);if(!extname(target))target+='.js';try{await access(target);}catch{errors.push(`${file}: import tidak ditemukan ${importRef}`);}}}
const index=await readFile(resolve('index.html'),'utf8');for(const match of index.matchAll(/(?:src|href)="([^"#]+)"/g)){const ref=match[1];if(/^(https?:|data:|mailto:)/.test(ref))continue;const localRef=ref.split('?')[0];try{await access(resolve(localRef));}catch{errors.push(`index.html: referensi tidak ditemukan ${ref}`);}}
for(const required of ['supabase/schema.sql','js/core/auth.js','js/core/repository.js','js/components/composer.js','js/components/period-composer.js','js/worlds/memory-orbits.js','css/cosmic-orbits.css','supabase/migrations/2026-08-04-memory-orbits.sql','studio/index.html','manifest.webmanifest','sw.js','js/core/notifications.js','css/notifications.css','music/romantic-chime.wav','supabase/migrations/2026-08-04-romantic-push.sql','supabase/functions/send-romantic-push/index.ts','css/v4-universe.css','js/components/planet-deck.js','js/components/planet-composer.js','js/components/story-composer.js','js/components/rebuild-gate.js','js/worlds/planet.js','js/components/planet-profile-tile.js','css/planet-profile.css','supabase/migrations/2026-08-04-dynamic-planets-v4.sql','supabase/migrations/2026-08-04-v4-1-2-stability.sql','css/v4.3-lightspeed-connect.css','js/core/data-mode.js','js/core/content-feed.js','js/features/pwa-install.js','js/features/couple-connect.js','supabase/migrations/2026-08-05-v4-3-couple-connect.sql','css/our-bond.css','js/features/our-bond.js','js/features/heartbeat-engine.js','js/features/memory-replay.js','js/features/love-cinema.js','js/features/secret-room.js','supabase/migrations/2026-08-06-v4-5-our-bond.sql','supabase/migrations/verify-v4-5-our-bond.sql','supabase/migrations/2026-08-06-v4-5-2-countdown-calendar-repair.sql','supabase/migrations/verify-v4-5-2-countdown-calendar.sql','css/love-timeline-stats.css','js/features/love-timeline.js','js/features/relationship-stats.js','supabase/migrations/2026-08-06-v4-7-love-timeline-stats.sql','supabase/migrations/verify-v4-7-love-timeline-stats.sql','refresh-470.html','refresh-480.html','refresh-481.html','css/v4.8-cinematic-polish.css','js/features/cinematic-polish.js','css/v4.8.1-living-home.css','js/features/living-home.js','css/v4.9-cosmic-identity-journey.css','supabase/migrations/2026-08-06-v4-9-cosmic-identity-journey.sql','supabase/migrations/verify-v4-9-cosmic-identity-journey.sql','RUN-THIS-IN-SUPABASE-V4.9.3-ALL-IN-ONE.sql','INSTALL-V4.9.3-ANDROID.md','refresh-493.html','INSTALL-V4.9.4-ANDROID.md','PATCH-V4.9.4-REPLAY-CINEMA-RUNTIME.md','refresh-494.html','INSTALL-V4.9.5-ANDROID.md','PATCH-V4.9.5-REPLAY-CINEMA-FINAL.md','refresh-495.html']){try{await access(resolve(required));}catch{errors.push(`File wajib tidak ditemukan: ${required}`);}}

for(const token of ['css/our-bond.css?v=4.9.5','css/planet-profile.css?v=4.9.5','css/love-timeline-stats.css?v=4.9.5','css/v4.8-cinematic-polish.css?v=4.9.5','css/v4.8.1-living-home.css?v=4.9.5','css/v4.9-cosmic-identity-journey.css?v=4.9.5','js/app.js?v=4.9.5','js/features/our-bond.js?v=4.9.5','js/features/couple-calendar.js?v=4.9.5'])if(!index.includes(token))errors.push(`index.html belum memuat ${token}`);
const calendarSource=await readFile(resolve('js/features/couple-calendar.js'),'utf8');for(const token of ['data-meeting-timer','countdown_enabled','event_type','timeline_enabled','save_couple_calendar_event_v470','refreshNextMeeting'])if(!calendarSource.includes(token))errors.push(`couple-calendar.js belum memuat ${token}`);
const schema=await readFile(resolve('supabase/schema.sql'),'utf8');for(const token of ['enable row level security','app_config','create_universe','join_universe','update_partner_email','universe-files','entry_secrets','memory_periods','period_id','push_subscriptions','notification_preferences','create table if not exists public.planets','reset_universe_v4','create_planet_v412','can_manage_planet_storage_object','couple_messages','list_planet_summaries_v43','couple_calendar_events','couple_live_locations','bond_pulses','bond_emotions','bond_replays','bond_capsules','bond_capsule_secrets','event_type','countdown_enabled','love_timeline_moments','couple_relationship_profiles','timeline_enabled','save_couple_calendar_event_v470','nickname','birth_date','hometown','love_language','favorite_things','personal_quote','connection_title','connected_on','first_chat_on','first_date_on','relationship_story'])if(!schema.toLowerCase().includes(token.toLowerCase()))errors.push(`schema.sql tidak memuat ${token}`);



const appSource=await readFile(resolve('js/app.js'),'utf8');for(const token of ['our-universe:context-ready','our-universe:context-cleared','our-universe:view-refreshed'])if(!appSource.includes(token))errors.push(`app.js belum memuat lifecycle ${token}`);
for(const feature of ['js/features/couple-connect.js','js/features/couple-location-map.js','js/features/couple-calendar.js','js/features/our-bond.js']){
  const source=await readFile(resolve(feature),'utf8');
  if(source.includes('setInterval(()=>ensureStarted'))errors.push(`${feature} masih memakai polling ensureStarted berfrekuensi tinggi`);
  for(const token of ['our-universe:context-ready','our-universe:context-cleared'])if(!source.includes(token))errors.push(`${feature} belum memuat lifecycle ${token}`);
}

const polishSource=await readFile(resolve('js/features/cinematic-polish.js'),'utf8');for(const token of ['initCinematicPolish','syncCinematicPolish','galaxy-signal','is-keyboard-open','couplePresence'])if(!polishSource.includes(token))errors.push(`cinematic-polish.js belum memuat ${token}`);
const polishCss=await readFile(resolve('css/v4.8-cinematic-polish.css'),'utf8');for(const token of ['data-ui-polish="4.8.1"','cosmic-atmosphere','galaxy-signal','--ou-v48-utility-floor','is-keyboard-open'])if(!polishCss.includes(token))errors.push(`v4.8-cinematic-polish.css belum memuat ${token}`);

const livingSource=await readFile(resolve('js/features/living-home.js'),'utf8');for(const token of ['initLivingHome','updateLivingHome','setLivingPlanetFocus','data-home-portal','homePresence','couple_relationship_profiles','data-home-connection','our-universe:open-bond'])if(!livingSource.includes(token))errors.push(`living-home.js belum memuat ${token}`);
const livingCss=await readFile(resolve('css/v4.8.1-living-home.css'),'utf8');for(const token of ['data-living-home]','living-observatory','cosmic-portals','planet-slide__visual','planet-deck-host--living'])if(!livingCss.includes(token))errors.push(`v4.8.1-living-home.css belum memuat ${token}`);
for(const token of ['living-observatory','living-connection-clock','data-home-connection','cosmic-portals','orbit-heading','data-home-planets','data-home-portal="bond"'])if(!index.includes(token))errors.push(`index.html belum memuat Living Home ${token}`);

const bondSource=await readFile(resolve('js/features/our-bond.js'),'utf8');for(const token of ["id:'timeline'","id:'stats'",'createLoveTimeline','createRelationshipStats'])if(!bondSource.includes(token))errors.push(`our-bond.js belum memuat ${token}`);
const timelineSource=await readFile(resolve('js/features/love-timeline.js'),'utf8');for(const token of ['love_timeline_moments','timeline_enabled','our-universe:open-calendar'])if(!timelineSource.includes(token))errors.push(`love-timeline.js belum memuat ${token}`);
const statsSource=await readFile(resolve('js/features/relationship-stats.js'),'utf8');for(const token of ['couple_relationship_profiles','Relationship Journey','connected_on','first_chat_on','relationship_story','bond_pulses'])if(!statsSource.includes(token))errors.push(`relationship-stats.js belum memuat ${token}`);


const identitySource=await readFile(resolve('js/components/profile-menu.js'),'utf8');for(const token of ['Cosmic Identity','birth_date','nickname','love_language','favorite_things','personal_quote'])if(!identitySource.includes(token))errors.push(`profile-menu.js belum memuat ${token}`);
const authSource=await readFile(resolve('js/core/auth.js'),'utf8');for(const token of ['birth_date','nickname','hometown','love_language','favorite_things','personal_quote'])if(!authSource.includes(token))errors.push(`auth.js belum memuat ${token}`);
const v490Css=await readFile(resolve('css/v4.9-cosmic-identity-journey.css'),'utf8');for(const token of ['living-connection-clock','member-profile--cosmic','relationship-journey-map','profile-editor--cosmic'])if(!v490Css.includes(token))errors.push(`v4.9 CSS belum memuat ${token}`);
const migration490=await readFile(resolve('supabase/migrations/2026-08-06-v4-9-cosmic-identity-journey.sql'),'utf8');for(const token of ['add column if not exists nickname','add column if not exists connected_on','relationship_story','notify pgrst'])if(!migration490.toLowerCase().includes(token.toLowerCase()))errors.push(`migration v4.9 belum memuat ${token}`);


const replaySource=await readFile(resolve('js/features/memory-replay.js'),'utf8');
const cinemaSource=await readFile(resolve('js/features/love-cinema.js'),'utf8');
for(const [name,source] of [['memory-replay.js',replaySource],['love-cinema.js',cinemaSource]]){
  if(source.includes('`${entry.event_date}T12:00:00`'))errors.push(`${name} masih merusak timestamp Supabase dengan menambahkan T12:00:00`);
  for(const token of ['safeDate','Tanggal tidak tersedia'])if(name==='love-cinema.js'&&!source.includes(token))errors.push(`${name} belum memuat ${token}`);
}
if(!replaySource.includes('renderReplayCard(chosen'))errors.push('memory-replay.js belum memasang kartu sinkron');
if(!statsSource.includes('function isSchemaSetupError'))errors.push('relationship-stats.js belum mendefinisikan isSchemaSetupError');

if(!replaySource.includes('void saveReplayLog'))errors.push('memory-replay.js masih menahan tampilan pada pencatatan jejak');
if(!replaySource.includes("stage.dataset.state='ready'"))errors.push('memory-replay.js belum memasang runtime state ready');
if(!cinemaSource.includes('renderScene(0'))errors.push('love-cinema.js belum memasang scene sinkron');
if(!cinemaSource.includes('void logCinemaStart'))errors.push('love-cinema.js masih menahan scene pada pencatatan database');
const bondCss=await readFile(resolve('css/our-bond.css'),'utf8');for(const token of ['v4.9.5 Replay + Cinema final guard','bond-cinema-screen[data-state="playing"]','bond-replay-card.is-runtime-ready'])if(!bondCss.includes(token))errors.push(`our-bond.css belum memuat ${token}`);

const allInOne=await readFile(resolve('RUN-THIS-IN-SUPABASE-V4.9.3-ALL-IN-ONE.sql'),'utf8');
for(const token of ['bond_replays','love_timeline_moments','couple_relationship_profiles','birth_date','FINAL VERIFICATION'])if(!allInOne.includes(token))errors.push(`SQL ALL-IN-ONE belum memuat ${token}`);

if(errors.length){console.error(`Validasi gagal (${errors.length}):\n${errors.join('\n')}`);process.exit(1);}console.log(`Validasi berhasil. ${files.length} file diperiksa tanpa error sintaks atau referensi lokal.`);

const arcadeSource=await readFile(resolve('js/features/game-zone.js'),'utf8');
for(const token of ['gz-capsules','gz-card-choice','gz-modal-shade','capsules','type===\'roulette\'','type===\'card\''])if(!arcadeSource.includes(token))errors.push(`game-zone.js belum memuat interaksi ${token}`);
const connectSource=await readFile(resolve('js/features/couple-connect.js'),'utf8');
for(const token of ['!isArcadeRow(item)','metadata?.game!==\'arcade\'' ,'read_at:new Date().toISOString()'])if(!connectSource.includes(token))errors.push(`couple-connect.js belum memisahkan event Game Zone: ${token}`);
if(errors.length){console.error(`Validasi gagal: ${errors.length} masalah ditemukan.`);for(const error of errors)console.error(`- ${error}`);process.exit(1);}
