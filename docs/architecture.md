# Architecture

## Components

### Relay (`relay/`)
| File | Role |
|---|---|
| `netlify/functions/mcp.mts` | Stateless MCP server (Streamable HTTP, JSON). Path `/mcp/:token`. Builds the tool list, queues commands, waits for results |
| `netlify/functions/phone.mts` | Device API: `/api/device/ping`, `/poll` (long-poll up to 6 s), `/result`. Auth: `x-device-id` + `x-device-key` |
| `netlify/functions/admin.mts` | Dashboard API: `/api/admin/...` (devices, log, status). Auth: `Authorization: Bearer <ADMIN_TOKEN>` |
| `lib/shared.mts` | Store helpers (Netlify Blobs), constant-time token check, device key derivation (HMAC-SHA256 of `DEVICE_SECRET`), redaction for logs |
| `public/` | Dashboard (vanilla HTML/CSS/JS) and `app-release.json` |

**Storage keys (Netlify Blobs, store `sahakarya`):**
`devices/<id>`, `status/<id>`, `q/<id>/<time>-<cmdId>` (queue), `res/<cmdId>` (results), `log/<time>-<cmdId>`, `shot/<id>` (last screenshot).

### Android app (`android/app/src/main/java/io/github/sahakarya/`)
| File | Role |
|---|---|
| `AgentService.kt` | Accessibility Service: poll loop, runs every tool, waits for the UI to settle, reports results |
| `ControlOverlay.kt` | Edge glow (SweepGradient) + status pill with Stop; hidden during screenshots |
| `AiTheme.kt` | Maps the assistant's name to colours (Claude, Gemini, ChatGPT, generic) |
| `SahakaryaTile.kt` | Quick Settings tile |
| `MainActivity.kt` | Settings screen: pairing, setup checklist, activity list |
| `Prefs.kt` | Settings and activity log (SharedPreferences) |
| `Relay.kt` | HTTP client for the device API |
| `Updates.kt` | In-app update prompt from `/app-release.json` |

## A command's journey
1. AI → `POST /mcp/<token>?ai=gemini` with `tools/call read_screen {device:"phone"}`.
2. Relay checks the token, writes `q/phone/...` = `{cmdId, action, args, ai:"gemini"}`, and waits up to 25 s for `res/<cmdId>`.
3. App's long-poll `GET /api/device/poll?wait=6000` returns that command.
4. App shows the glow in Gemini's colours, runs the action, and `POST /api/device/result`.
5. Relay returns the result to the AI. If it took longer than 25 s, the AI calls `get_result`.

## Polling and battery
- **Hot** (an AI was active in the last 2 min): long-poll, so replies are near-instant.
- **Armed idle:** check every 15 s with the screen on, 60 s with it off.
- **No network:** sleep until Android reports the network is back.
- Commands expire after 90 s if the device never picks them up.

## Design rules
- No third-party Android libraries.
- The user must always see when an AI is in control, and be able to stop it.
- `read_screen` and the stale guard come before coordinate taps: prefer accuracy over speed.
