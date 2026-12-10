# Android setup

Works on Android 11 (API 30) and newer: phones and tablets.

## 1. Install
- Download `Sahakarya.apk` from your fork's **Releases** page (GitHub Actions builds it on every push to `main`), and allow your browser or file manager to install apps when Android asks.
- Or build it: `gradle -p android assembleRelease`, then install `android/app/build/outputs/apk/release/app-release.apk`.

## 2. Pair with your relay
Open Sahakarya and fill in **Connection**:
| Field | Example |
|---|---|
| Relay URL | `https://your-relay.example.com` |
| Device ID | `phone` (same id you added in the dashboard) |
| Device key | the key the dashboard showed |

Tap **Save & test connection**. You should see "Connected as …".

## 3. Grant what it needs (the Setup list in the app)
1. **Accessibility service:** Settings → Accessibility → Sahakarya → On. This is how it reads the screen and taps.
2. **Notifications:** so you always see when an AI is in control.
3. **Battery: no restrictions:** so Android doesn't stop it in the background.
4. **Phone maker battery settings:** some makers (e.g. OnePlus/OPPO/realme, Xiaomi, Samsung, Lenovo) have extra battery savers. The app shows a tip for yours. Also lock Sahakarya in Recents if your launcher supports it.
5. **Quick Settings tile (optional):** Android 13+ can add it with one tap from Setup. On older versions, pull down Quick Settings → edit (✏️) → drag *Sahakarya* in.

## 4. Turn it on
Switch on **Let AI control this device** (or tap the tile). The tile shows **Ready**.

Now ask your AI something like:
> "List my devices. Then on my phone, open Settings and tell me the Android version."

## What you'll see
- **Edge glow** in the assistant's colours while it acts
- **Pill** under the status bar: "Gemini · Opening YouTube…" with **Stop**
- **Activity list** in the app: what was done, by which assistant, and whether it worked

## Troubleshooting
| Problem | Fix |
|---|---|
| Device shows *offline* | Check internet; make sure the switch or tile is ON; remove battery restrictions |
| "Device removed" | The device was deleted in the dashboard: add it again and re-enter the key |
| Accessibility turns itself off | Usually a battery-saver kill: see step 3.4, then turn it back on |
| Screenshot is black | The app on screen blocks screenshots (banking, DRM). Use `read_screen` instead |
| AI says it can't reach Sahakarya | Check the connector URL (token, no trailing spaces); start a new chat |
