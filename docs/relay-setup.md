# Relay setup

Every user runs **their own** relay: a few serverless functions plus a small dashboard. Nobody shares a server, which is what keeps your phone private.

## Choosing a host
| Host | Cost | Effort | Status |
|---|---|---|---|
| **Netlify** (recommended) | Free tier | One-click button | ✅ Ready (this guide) |
| **Cloudflare Workers** | Free, with a generous daily limit | Medium | 🔨 Coming in v0.7 |
| Own server / Raspberry Pi | Free | Advanced | 💡 Roadmap |

The project itself started on Netlify and later moved to Cloudflare Workers for higher free limits and quicker replies. Start with Netlify. If you outgrow its free tier, switch to the Cloudflare version when it lands.

## One-click deploy (fastest)
Click **Deploy relay → Netlify** in the README. Netlify copies the repo to your GitHub account and asks for the three secrets below. Then skip to step 3.

## 1. Fork and import (manual)
1. Fork this repository on GitHub.
2. On https://app.netlify.com choose **Add new site → Import an existing project** and pick your fork.
3. Build settings come from `netlify.toml` (base `relay`, publish `public`, functions `netlify/functions`). Keep them as they are.

## 2. Set environment variables
**Site configuration → Environment variables**, add three long random values (`openssl rand -base64 32`):

| Variable | Used for |
|---|---|
| `SAHAKARYA_TOKEN` | Secret part of the MCP URL your AI connects to |
| `ADMIN_TOKEN` | Dashboard password |
| `DEVICE_SECRET` | Derives each device's key (changing it un-pairs every device) |

Redeploy after adding them. If any secret is missing or shorter than 16 characters, the relay refuses every request and the dashboard tells you which one to fix. This is on purpose, so a forgotten secret can never expose your phone.

## 3. Check it
- Open `https://<your-site>.netlify.app`. You should see the dashboard sign-in.
- Sign in with `ADMIN_TOKEN` and **Add device** (e.g. id `phone`, name `My phone`). Copy the device key it shows: you'll enter it in the app.

## 4. Your connector URL
```
https://<your-site>.netlify.app/mcp/<SAHAKARYA_TOKEN>?ai=claude
```
Use a different `?ai=` per assistant (`claude`, `gemini`, `chatgpt`, …). The phone then shows that assistant's name and glow colours. Leave it off and the phone shows a neutral "AI".

### Adding it to an assistant (examples)
- **Claude:** Settings → Connectors → *Add custom connector* → paste the URL.
- **Gemini:** on the web, Customise → Connectors → **+ Custom** → paste the URL.
- **Other MCP clients:** any client that supports remote MCP servers over HTTP (Streamable HTTP, JSON responses).

Note that some apps load connectors when a chat starts, so start a new chat after changing the URL.

## 5. In-app update prompt (optional)
The app checks `https://<your-relay>/app-release.json`. Edit `relay/public/app-release.json` with your release's `versionCode`, notes and APK URL.

## Limits
Netlify Functions time out at 10 s, so the device long-poll holds for at most 6 s. Commands wait up to 90 s for a sleeping device, then expire.

## Other hosts
A Cloudflare Workers port is on the [roadmap](../ROADMAP.md). The relay only needs: HTTP functions, a small key-value store, and environment variables, so ports to other serverless hosts are welcome.
