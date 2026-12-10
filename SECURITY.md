# Security Policy

Sahakarya can control a real phone, so security matters a lot here.

## Reporting a vulnerability
**Please do not open a public issue for security problems.**
Use GitHub's **"Report a vulnerability"** button (Security tab → Advisories) on this repository. We aim to reply within 7 days and to fix confirmed issues before disclosing them.

## Supported versions
Only the latest release receives security fixes.

## Hardening checklist for self-hosters
- [ ] Use long random values (32+ characters) for `SAHAKARYA_TOKEN`, `ADMIN_TOKEN` and `DEVICE_SECRET`. Generate one with `openssl rand -base64 32`. **The relay refuses to work (fails closed) if any of them is missing or shorter than 16 characters.**
- [ ] Never commit `.env`, keystores, or screenshots that show your tokens or device keys.
- [ ] Treat the MCP URL (it contains `SAHAKARYA_TOKEN`) like a password. Share it only with assistants you trust.
- [ ] If a token leaks, change it in your relay settings, then update every connector.
- [ ] Remove devices you no longer use from the dashboard. Their keys stop working immediately.
- [ ] Keep **Let AI control this device** OFF when you don't need it (the Quick Settings tile makes this easy).
- [ ] Sign your release APKs with your own key, stored in GitHub Secrets, never in the repo.

## Threat model (short)
| Risk | Mitigation |
|---|---|
| Someone gets your MCP URL | Token is checked in constant time; rotate it; control works only while switched on |
| A malicious web page tells the AI to do something | The MCP instructions tell assistants to treat on-screen text as data; sensitive actions need the user's OK; confirmation gates are on the roadmap |
| Stolen device key | Keys are per device (HMAC of `DEVICE_SECRET`); remove the device to revoke it |
| AI types a password | `type_text` refuses password fields |
| Screen capture of sensitive apps | Android blocks screenshots of FLAG_SECURE screens |
