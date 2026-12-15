# LocalAI Chat for Android

A small native Android app (Kotlin, Jetpack Compose) that remote-controls your own [LocalAI](https://localai.io) server.
Everything lives and runs on the server; the phone keeps only the server address, the optional API key and the model picked for new chats.

## What it does

| Section | On the server | API |
| --- | --- | --- |
| Chat | Conversations with live replies in Markdown, foldable thinking and tool use; chat with a saved agent | `/api/chats` |
| Agents | List, start blank or from a server template, edit in folding groups (about, model, tools and knowledge, abilities, memory and note saving), delete (keeping or deleting its notes), chat with one | `/api/chats/agents` |
| Knowledge | Collections (yours and shared with you): create, empty, delete; add, read and delete documents; web pages read on a schedule; try a search with match scores; search-model warnings | `/api/collections` |
| Tool connections (MCP, developer mode) | Add http or command connections with token, headers or environment (write-only), only-for-agents, on/off, test with each tool's description, remove | `/api/chats/mcp-connectors` |
| Models | Installed models with their state (in memory, kept loaded, off); load, unload, keep loaded, turn off, delete; read model files again; gallery search and install with progress (administrators) | `/api/models/capabilities`, `/backend/*`, `/models/*` |
| Server settings | Runtime settings in folding groups with plain names; everyday ones by default, all of them in developer mode (administrators) | `/api/settings` |
| Chat options | Rename, per-chat settings (extra instructions, creativity, thinking effort; top P, top K and context size in developer mode), switch model, regenerate, clear, compact, delete | `/api/chats/:id` |
| Your account | Name, password, your API keys (make with an expiry, shown once; revoke) | `/api/auth/*` |

The server's admin and operations pages (nodes, traffic, P2P, users...) stay in LocalAI's own web interface.
Chats must be turned on in LocalAI (they are by default).

## Principles

- **Keep it simple.** Few libraries: Material 3, Material icons, Activity Compose, ViewModel Compose, and the CommonMark parser (with its GitHub tables and strikethrough extensions) for Markdown. HTTP is the JDK's `HttpURLConnection`, JSON is Android's built-in `org.json`.
- **Small single-job pieces.** `Api` is the only network code; one file per server feature (`Chats`, `Agents`, `Knowledge`, `Connectors`, `Models`, `ServerSettings`) maps that feature's endpoints; `Settings` saves the address; `ChatViewModel` runs the chat; `ui/` has one file per screen.
- **One server, nothing else.** See *Security* below.

## Install

1. Download `LocalAI-Chat-<version>.apk` from the repository's **Releases** page.
2. On the phone, open the file and allow installing from that source when Android asks.
3. Open **LocalAI Chat**. The first screen asks for the server.

## Set the server

- **Server address:** where LocalAI listens, for example `http://192.168.1.10:8080` (no `/v1`; the app adds it).
- **API key:** only if your LocalAI uses API keys or user accounts (create a key under API keys in the web interface). Leave empty otherwise.
- **Reverse proxy headers** (turn on **Developer mode** under *This phone* first): if LocalAI sits behind an authenticating proxy, add the headers it checks, one `Name: value` per line (for example `CF-Access-Client-Id: …` and `CF-Access-Client-Secret: …`, or `Authorization: Basic …`). They go with every request and replace a header of the same name, the API key's `Authorization` included. Both secret fields show dots until you tap the eye.
- Tap **Connect**. Pick a model from the title bar.

### Getting around

A floating dock at the bottom leads to **Chat, Agents, Knowledge, Models and Settings** (on the chat screen it shows on a new chat while the keyboard is down). The side menu holds your chats, grouped by day (Today, Yesterday, …) with a search; hold a chat to delete it.

The app asks the server who is signed in (`/api/auth/status`) and what runs there (`/api/features`), and shows only what that user may use: Agents, Knowledge and tool connections need those permissions, and Models and Server settings are for administrators. A server without user accounts, or one too old to answer, shows everything.

**Developer mode** (Settings > This phone) shows what most people don't need: every server setting with its technical name, tool connections (MCP), proxy headers, thinking tags, and the technical text behind error messages. It is stored on the phone only.

### Replies and thinking

Replies are shown as Markdown: headings, lists, code blocks, quotes, tables, bold, italics, strikethrough. Links and images appear as text only; the app never opens or fetches them.

Thinking that a model writes inside its reply is folded into a "Thinking" card you can tap open. The app recognises `<think>`, `<thinking>`, `<thought>`, `<reasoning>`, `<reflection>` and `<|begin_of_thought|>` by itself, also when only the closing tag appears. If your model uses other tags, set them under **Settings > This phone** (developer mode): they are stored on the phone only and never sent to the server.

Your phone must reach that address (same Wi-Fi, or VPN). Server settings need an administrator key.

## Security

- The only permission is `INTERNET`. Nothing but the launcher activity is exported; the library receiver that would be exported is removed from the manifest.
- Every request URL is built from the saved server address, redirects are never followed, and only `http`/`https` addresses are accepted.
- The only files read from the phone are the documents you pick to upload to a knowledge collection.
- Nothing is downloaded at runtime: no web views, remote fonts, images or CDNs, no analytics, no Google Play Services. Icons come from Google's Material icons library compiled into the app, fonts are the system's, and the EmojiCompat font download is removed.
- `allowBackup` is off and data-extraction rules exclude everything from cloud backup and device-to-device transfer.
- Only system certificate authorities are trusted for HTTPS. Plain `http` is allowed because LocalAI usually runs on a LAN without TLS; put LocalAI behind HTTPS if your network is not trusted.
- Release builds are minified with R8, not debuggable, and carry no dependency metadata blob.

## Build

Needs JDK 21 and the Android SDK (`ANDROID_HOME` or `local.properties` with `sdk.dir=`).

```sh
./gradlew testDebugUnitTest lintRelease   # tests (against a fake LocalAI) + lint
./gradlew assembleRelease                 # app/build/outputs/apk/release/app-release.apk
```

## Signing

Without a key, `assembleRelease` signs with your local debug key (fine for trying it, not for updates).
With a key, create `keystore.properties` next to `settings.gradle.kts` (git-ignored):

```properties
storeFile=/full/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

### Releases from GitHub Actions

`.github/workflows/android.yml` tests and lints every push and pull request.
Pushing a tag like `v1.0.0`, or creating a release with a new `v` tag on GitHub, also builds a signed APK and attaches it to that GitHub Release.
It needs four repository secrets (**Settings > Secrets and variables > Actions**):

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | the keystore file, base64-encoded on one line (`base64 -w0 release.jks`) |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | key alias |
| `KEY_PASSWORD` | key password |

Never commit the keystore or its passwords. Keep an offline copy: every update must be signed with the same key.

## License

GPL-3.0, see [LICENSE](LICENSE).
