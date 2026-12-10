# Roadmap

Sahakarya follows small, frequent releases. Items move between phases as contributors pick them up.
Want to work on one? Comment on its issue (or open one) so we don't duplicate effort.

Legend: ✅ done · 🔨 in progress · 🟢 good first issue · 🔵 needs design discussion

---

## v0.6: Multi-assistant foundation ✅ (current)
- ✅ Works with any MCP-capable assistant, with one switch for all
- ✅ Per-assistant glow colours and names (`?ai=` on the connector URL)
- ✅ Quick Settings tile with live status
- ✅ Adaptive and themed launcher icon
- ✅ Stale-tap guard, `do_steps` with `expect` checks, YouTube queue
- ✅ Battery-aware polling, offline detection, in-app update prompt

## v0.7: Easier to self-host (next)
- 🟢 One-click "Deploy to Netlify" button in the README
- 🔨 **Cloudflare Workers relay** (Durable Objects or KV queue) as a second, free-tier-friendly option
- 🟢 Setup wizard in the app: scan a QR code from the dashboard instead of typing the URL and key
- 🟢 Dashboard shows which assistant ran each command
- 🟢 Translations (Hindi, Marathi, Spanish… via `strings.xml`)
- 🟢 Screenshots and a short demo GIF for the README

## v0.8: Safety and control
- 🔵 **One link per assistant.** Separate tokens, each revocable from the dashboard
- 🔵 **Per-assistant permissions.** E.g. read-only, media-only, full control
- 🔵 **Confirmation gates.** The phone asks you before sensitive actions (sending, purchases, deleting)
- 🔵 **One assistant at a time.** A control lock with "device busy with Claude"
- 🟢 Usage meter and an alert near the relay's free-tier limit
- 🟢 App and site allow-list and block-list (e.g. never open banking apps)

## v0.9: Speed and reliability
- 🔵 Push wake-up (FCM or UnifiedPush) instead of polling while idle
- 🟢 Smarter `read_screen`: collapse long lists, include scroll position
- 🟢 Pause and take-control: hold the pill to pause the AI mid-task
- 🟢 Instrumented tests for the Accessibility actions on the emulator

## v1.0: Stable
- Stable MCP tool schema (semantic versioning for tools)
- F-Droid listing, with reproducible builds
- Security review and threat-model document
- Full docs site

## Ideas (not scheduled)
- Offline routines: run saved `do_steps` recipes without an AI
- Desktop companion (control from a PC browser)
- Wear OS tile
- Local-only mode: relay on your own LAN or Raspberry Pi

Have an idea? Open a **Feature request** issue.
