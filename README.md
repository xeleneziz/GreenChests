# Royale Pilot 0.6

Android/Kotlin continuation of the supplied Royale Pilot project.

## Implemented
- MediaProjection screen capture and frame diagnostics.
- Coarse color/brightness features for arena, lower UI, possible elixir region and four card slots.
- Floating diagnostics panel and Android accessibility gesture service scaffold.
- Guarded normalized-coordinate tap dispatch with screen-bound clamping.

## Limitations
This is an early prototype, not an autonomous Clash Royale bot. It does not recognize card identities, exact elixir, troops, towers, buildings, opponent actions, match state or game events. No autonomous gameplay or game taps are connected. Device validation has not been performed.

## Build
GitHub Actions builds a debug APK and publishes it as a workflow artifact.
