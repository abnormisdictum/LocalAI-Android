# LocalAI Chat for Android

A small native Android chat app (Kotlin, Jetpack Compose) for your own [LocalAI](https://localai.io) server.
It uses LocalAI's OpenAI-compatible API for everything: the model list (`/v1/models`) and streaming chat (`/v1/chat/completions`).

## Principles

- **Keep it simple.** Three libraries only: Material 3, Activity Compose, ViewModel Compose. HTTP is the JDK's `HttpURLConnection`, JSON is Android's built-in `org.json`.
- **Small single-job pieces.** `Api` talks to the server, `Json` converts data, `Store` saves chats, `Settings` saves the address, `ChatViewModel` connects them, `ui/` draws.
- **One server, nothing else.** See *Security* below.

## Install

1. Download `LocalAI-Chat-<version>.apk` from the repository's **Releases** page.
2. On the phone, open the file and allow installing from that source when Android asks.
3. Open **LocalAI Chat**. The first screen asks for the server.

## Set the server

- **Server address:** where LocalAI listens, for example `http://192.168.1.10:8080` (no `/v1`; the app adds it).
- **API key:** only if you started LocalAI with `API_KEY` / `--api-keys`. Leave empty otherwise.
- Tap **Save and connect**. Pick a model from the title bar. Change the server later from the side menu, **Server settings**.

Your phone must reach that address (same Wi-Fi, or VPN). Chats are kept only on the phone.

## Security

- The only permission is `INTERNET`. Nothing but the launcher activity is exported; the library receiver that would be exported is removed from the manifest.
- Every request URL is built from the saved server address, redirects are never followed, and only `http`/`https` addresses are accepted.
- Nothing is downloaded at runtime: no web views, remote fonts, images or CDNs, no analytics, no Google Play Services. Icons are bundled vector drawables, fonts are the system's, and the EmojiCompat font download is removed.
- `allowBackup` is off and data-extraction rules exclude everything from cloud backup and device-to-device transfer.
- Only system certificate authorities are trusted for HTTPS. Plain `http` is allowed because LocalAI usually runs on a LAN without TLS; put LocalAI behind HTTPS if your network is not trusted.
- Release builds are minified with R8, not debuggable, and carry no dependency metadata blob.

## Build

Needs JDK 21 and the Android SDK (`ANDROID_HOME` or `local.properties` with `sdk.dir=`).

```sh
./gradlew testDebugUnitTest lintRelease   # tests + lint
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
Pushing a tag like `v1.0.0` also builds a signed APK and publishes it as a GitHub Release.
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
