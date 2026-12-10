<div align="center">

<img src="docs/media/logo.svg" alt="Sahakarya logo" width="96" />

# Sahakarya

### Your AI co-worker for Android

**Let Claude, Gemini or any MCP-capable AI use your phone, from anywhere.**
<sub>सहकार्य (sa-ha-kaar-ya) means "co-work".</sub>

<a href="https://github.com/Durgesh2009git/sahakarya/releases/latest"><img src="https://img.shields.io/badge/Download%20APK-Android%2011%2B-2ea043?style=for-the-badge&logo=android&logoColor=white" alt="Download APK" /></a>
<a href="#-get-started-in-4-steps"><img src="https://img.shields.io/badge/Get%20started-↓-555?style=for-the-badge" alt="Get started" /></a>
<a href="https://app.netlify.com/start/deploy?repository=https://github.com/Durgesh2009git/sahakarya"><img src="https://img.shields.io/badge/Deploy%20relay-Netlify-00C7B7?style=for-the-badge&logo=netlify&logoColor=white" alt="Deploy relay to Netlify" /></a>

<a href="https://github.com/Durgesh2009git/sahakarya/stargazers"><img src="https://img.shields.io/github/stars/Durgesh2009git/sahakarya?style=flat&logo=github&label=Star&color=FFD700" alt="Stars" /></a>
<a href="https://github.com/Durgesh2009git/sahakarya/releases"><img src="https://img.shields.io/github/v/release/Durgesh2009git/sahakarya?include_prereleases&label=version" alt="Version" /></a>
<a href="https://github.com/Durgesh2009git/sahakarya/actions/workflows/build-apk.yml"><img src="https://img.shields.io/github/actions/workflow/status/Durgesh2009git/sahakarya/build-apk.yml?branch=main&label=build" alt="Build" /></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-green" alt="MIT License" /></a>

<sub>No root · No ADB · No computer · Open source · You own the relay</sub>

</div>

---

You already pay for a smart AI. **Sahakarya gives it hands.** Install the app, run your own tiny relay (free), and the Claude or Gemini app on *any* device (your laptop, another phone, the web) can see your Android screen and tap, swipe, type, open apps and play videos for you.

While an AI is in control, the screen edges **glow in that AI's colours** and a small pill shows what it's doing, with a **Stop** button you can press any time.

## ✨ Why Sahakarya

<table>
<tr>
<td align="center" width="25%" valign="top">🤝<br/><b>Bring your own AI</b><br/><sub>Works with the Claude or Gemini app you already use. No extra API keys or bills</sub></td>
<td align="center" width="25%" valign="top">📡<br/><b>From anywhere</b><br/><sub>Control your phone from your laptop, tablet or the web, over the internet</sub></td>
<td align="center" width="25%" valign="top">🔒<br/><b>Yours, end to end</b><br/><sub>Your own relay, your own secret link. No shared server, no account with us</sub></td>
<td align="center" width="25%" valign="top">👀<br/><b>Always visible</b><br/><sub>Glow + pill + notification while an AI acts; one tap to stop</sub></td>
</tr>
</table>

## 💬 Try saying…

> "On my phone, play these 3 YouTube songs in order: …"
>
> "Open my tablet's Files app and list the biggest folders in Download."
>
> "Call Mom on speaker." <sub>(it uses your contacts; you see everything happen)</sub>
>
> "Open Settings on my phone and tell me the Android version and free storage."
>
> "Update all apps on my tablet from the Play Store."
>
> "Read what's on my screen and suggest a reply." <sub>(it won't send anything without your OK)</sub>

## 🚀 Get started in 4 steps

1. **Deploy your relay** (free): click **Deploy relay → Netlify** above, or follow [docs/relay-setup.md](docs/relay-setup.md). Set three secrets: `SAHAKARYA_TOKEN`, `ADMIN_TOKEN`, `DEVICE_SECRET`.
2. **Install the app** from [Releases](https://github.com/Durgesh2009git/sahakarya/releases/latest) (Android 11+).
3. **Pair:** open your relay's dashboard → **Add device** → enter the relay URL, device id and key in the app → turn on Accessibility and **Let AI control this device**.
4. **Connect your AI:** add a custom connector with
   `https://<your-relay>/mcp/<SAHAKARYA_TOKEN>?ai=claude` (use `?ai=gemini` for Gemini, and so on).

Then ask: *"List my devices."* 🎉

Detailed guide: [docs/android-setup.md](docs/android-setup.md)

## 🧭 Where to host your relay

Each user runs **their own** relay. That's what keeps your phone private.

| Host | Cost | Effort | Status |
|---|---|---|---|
| **Netlify** ⭐ recommended | Free tier | One-click button, 3 secrets | ✅ Ready (this repo) |
| **Cloudflare Workers** | Free (generous daily limit) | Medium | 🔨 Coming in v0.7 |
| Your own server / Raspberry Pi | Free | Advanced | 💡 On the roadmap |

**Our setup:** the project started on Netlify (simplest), then moved to Cloudflare Workers for higher free limits and faster replies. If Netlify's free tier feels tight for you, watch for the Cloudflare version.

## 🆚 How it compares

| | **Sahakarya** | Computer-based MCP servers | On-device agent apps |
|---|---|---|---|
| Needs a computer / ADB | ❌ No | ✅ Yes (USB or ADB) | Usually wireless-debugging pairing |
| Uses the AI app you already have | ✅ Claude, Gemini, any MCP client | ✅ (desktop agents) | ❌ Needs its own model or API key |
| Control from another device / the web | ✅ | ⚠️ Same machine or network | ❌ On the phone itself |
| Visible "AI in control" glow + Stop | ✅ | ❌ | Varies |
| Root needed | ❌ | ❌ | ❌ |

<sub>Every approach has its place. Pick the one that fits how you work.</sub>

## 🛠 Tools your AI gets

`list_devices` · `read_screen` · `screenshot` · `tap_element` · `tap` · `long_press` · `swipe` · `tap_text` · `type_text` · `press_key` · `open_app` · `list_apps` · `open_url` · `play_youtube` · `do_steps` · `get_result`

- **See before acting:** `read_screen` gives numbered elements, and `tap_element` refuses to tap if the screen changed (a stale guard).
- **Fast:** `do_steps` runs up to 12 actions in one call, with checks after each.

Full reference: [docs/tools.md](docs/tools.md)

## 🧩 How it fits together

```mermaid
flowchart LR
    ai["Your AI app<br/>(Claude, Gemini, …)"] -- "MCP over HTTPS<br/>secret link" --> relay["Your relay<br/>(Netlify, free)"]
    relay -- "long-poll" --> app["Sahakarya app<br/>on your phone"]
    app -- "Accessibility API" --> apps["Your apps"]
    app -- "results" --> relay
```

More: [docs/architecture.md](docs/architecture.md)

## 🔒 Privacy & safety

- **No Sahakarya server.** Commands go only through the relay *you* deploy, on a secret link only you know.
- **You're in control:** nothing runs unless the switch or tile is ON, and you can stop at any moment.
- Each device has its **own key**, and removing a device revokes it instantly.
- It **refuses to type into password fields**, and banking or DRM screens can't be captured.
- AIs are instructed never to enter passwords or payment details, and never to send, post, buy or delete without your OK.

Read [SECURITY.md](SECURITY.md) before exposing your relay.

## 🗺 Roadmap

**Next:** Cloudflare Workers relay · QR-code pairing · one link per AI · per-AI permissions · confirmation gates · Hindi and Marathi translations. See [ROADMAP.md](ROADMAP.md).

## 🤝 Contributing

New here? Great first contributions are translations, docs, screenshots and the issues labelled **good first issue**. Read [CONTRIBUTING.md](CONTRIBUTING.md) and our [Code of Conduct](CODE_OF_CONDUCT.md).

<p align="center">⭐ <b>If Sahakarya saves you time, star the repo.</b> It helps other people find it.</p>

## 📈 Star history

<a href="https://star-history.com/#Durgesh2009git/sahakarya&Date">
  <img alt="Star history" src="https://api.star-history.com/svg?repos=Durgesh2009git/sahakarya&type=Date" width="560" />
</a>

## 💛 Contributors

<a href="https://github.com/Durgesh2009git/sahakarya/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=Durgesh2009git/sahakarya" alt="Contributors" />
</a>

## 📄 License

[MIT](LICENSE). Not affiliated with Anthropic, Google, OpenAI or any AI provider; product names are used only to describe compatibility.
