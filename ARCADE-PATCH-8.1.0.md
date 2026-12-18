# Our Universe Arcade 8.1.0 — patch notes

## Included
- Realtime event updates remain the primary multiplayer path; a 2.2-second sync fallback runs only while a game overlay is open. This covers Game Zone and the legacy Snakes & Ladders panel.
- Incoming start events move a client from the lobby into the active game view automatically.
- Galaxy 35 no longer deals negative-value cards. Legacy negative cards are filtered from hands/decks and negative legacy card events are ignored.
- Three game-specific chance-card catalogs (8 variations each) are dealt at game start: 5 per player, plus 5 bonus cards when that player's loss streak is at least 3.
- Chance effects are replay-safe: random deck/capsule outcomes are included in the saved event, never generated while replaying history.
- Ular Tangga now has visible illustrated snake and ladder overlays, board markers, and animated player tokens.
- Cosmic Bomb Roulette has stronger capsule visuals, bomb icons, motion, and more colorful visual treatment.
- Shared UI improvements: active-turn glow, card movement/shine, responsive chance-card tray, and reduced-motion support.
- Non-blocking error feedback replaces the temporary debugging alert.
- Service-worker cache version bumped so updated assets can be fetched.

## Data and compatibility
- No database schema, SQL migration, RLS policy, or existing table is changed.
- Existing arcade event history remains the source of truth.
- Old Galaxy 35 sessions remain replayable; old negative-value cards are ignored for future actions.
- Game actions still use `couple_messages` metadata and a non-empty body for `kind='text'`.

## Validation
- `npm test`
- `npm run build`
