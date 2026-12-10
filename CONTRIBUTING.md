# Contributing to Sahakarya

Thanks for helping! Every contribution counts, from fixing a typo to porting the relay.

## Ways to help
- **Report bugs:** use the *Bug report* template and include your Android version and device type (not personal info).
- **Suggest features:** use the *Feature request* template, or pick one from [ROADMAP.md](ROADMAP.md).
- **Code:** issues labelled `good first issue` are a gentle start.
- **Docs and translations:** always welcome.

## Development setup

### Android app (`android/`)
- JDK 17, Android SDK 35, Gradle 8.14+ (or open `android/` in Android Studio).
- Build: `gradle -p android assembleDebug`
- No third-party libraries. Please keep it that way unless discussed in an issue first.
- Package: `io.github.sahakarya`. Min SDK 30 (Android 11).

### Relay (`relay/`)
- Node 20+, Netlify CLI: `npm i -g netlify-cli`
- `cd relay && npm install`
- Copy `.env.example` to `.env` with test values, then run `netlify dev` from the repo root.
- MCP endpoint locally: `http://localhost:8888/mcp/<SAHAKARYA_TOKEN>`

## Pull request checklist
- [ ] One focused change per PR, with a clear title (e.g. `app: retry poll on 502`)
- [ ] CI is green (APK build + emulator smoke test)
- [ ] New tools are documented in `docs/tools.md` and safe by default
- [ ] **No secrets, tokens, keystores, personal device names, phone numbers or screenshots of personal data**
- [ ] User-facing text is short and plain

## Code style
- Kotlin: official style, small functions, comments that explain *why*.
- TypeScript: strict types where practical, no new runtime dependencies without discussion.
- Prefer clear names over clever code.

## Safety principles for new features
1. The user must always be able to see that an AI is in control, and stop it instantly.
2. Nothing runs unless the user has switched control on.
3. Never automate entering passwords or payment details.
4. Sensitive actions (sending, buying, deleting) should be confirmable by the user.

## Commit messages
`area: short summary` (areas: `app`, `relay`, `dashboard`, `docs`, `ci`)

By contributing you agree that your work is released under the [MIT License](LICENSE) and you follow the [Code of Conduct](CODE_OF_CONDUCT.md).
