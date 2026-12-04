<!-- Published from the memory in Ponistra; written again on every change, so never edited here. Change it with the `memory_write` tool. -->

## Rules

The whole text of a rule in brackets: the `memory_read` tool.

### Working rules

- Ask OPUS · Library on the spot for everything about what exists, pictures, radio stations and map tiles included, keep only where someone stopped, and never fetch from the internet in the player. `[opus-player/no-catalogue]`
- Choose playback (`native`, `html5`, `cast`) and surface (`tv`, `desktop`, `tablet`, `mobile`) independently, the surface from device capability (`pointer`, `hover`, width) with an explicit override, never from the user agent. `[opus-player/two-seams]`

### Further rules

- Never narrow films and series by person or role: per person go only progress, "continue" and shelf order, and a guest's circle narrows photographs alone. `[opus-player/catalogue-for-everyone]`
- Decide which paths a person, a box, a car or a module may reach only in `opus/auth.py`; the door protocol (session cookie, `X-OPUS-Token`, role words, roster client) stays in the `opus-auth` submodule. `[opus-player/door-paths]`
- Let `say/says.ts` alone decide what a season, an episode or a line of one says; a new screen calls it and composes no words of its own. `[opus-player/named-once]`
- On a weak connection aim low and without stalls: measure the reach at the start of a film, step down only on a stall, climb back only at the next film, and propose no HLS variants or ABR. `[opus-player/stable-over-quality]`
- After a round of parallel chats run `./check.sh` from the repo root. `[opus-player/tests-after-consolidation]`
- Make web and television differ in layout and in how you move, never in content or name: the web draws the shared `opus-ui` pages, the television the ten-foot surface under `tv/` and `tvui/`, and `surface.isTv` serves only that. `[opus-player/tv-differs-in-layout]`
- Never let the television's engine fail quietly: `Engine.kt` keeps the panel at the film's rate across a stop, resynchronises on a mode change, reopens once when the decoder stops drawing and otherwise puts the error on the film screen. `[opus-player/tv-engine-loud]`
- Keep the words of `opus-ui` components only in the package (`frontend/src/lib/opus/words/`) and in the module's `hr.ts` and `en.ts` only what it alone knows, both catalogues key for key in the same order. `[opus-player/words-in-package]`
