# Changelog

All notable changes. Versions follow `MAJOR.MINOR.PATCH`.

## 0.6.1
- Security: the relay now fails closed. Every endpoint refuses requests until `SAHAKARYA_TOKEN`, `ADMIN_TOKEN` and `DEVICE_SECRET` are set and at least 16 characters long, and the dashboard explains what's missing.

## 0.6.0
- Works with any MCP-capable assistant; one switch for all ("Let AI control this device")
- Per-assistant glow colours and name in the pill and activity list (`?ai=` on the connector URL)
- Quick Settings tile with live status; Android 13+ "Add tile" shortcut
- New adaptive and themed launcher icon
- `play_youtube` waits for YouTube to come to the front; `tap_text` ignores the status bar
- Release signing from GitHub Secrets (debug key fallback)

## 0.5.x
- `read_screen` element ids + `tap_element` stale guard; `do_steps` with `expect` checks
- `play_youtube` (queue), `open_url`
- Stays on until switched off; offline detection; network-return wake-up
- In-app update prompt via `/app-release.json`

## 0.4
- Edge glow + status pill with Stop; long-poll for fast replies
- Dashboard "now doing" strip and activity history

## 0.1 to 0.3
- First Accessibility Service agent, relay with MCP endpoint, multi-device support
