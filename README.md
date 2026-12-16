# LocalAI Chat for Android

**Your own AI, in your pocket.** LocalAI Chat is a native Android app for your [LocalAI](https://localai.io) server. Chat with your models, run agents, manage knowledge and models, and let the assistant browse the web for you. Everything runs on the server you choose.

The app is a remote control: your chats, agents, documents and models all stay on your server. The phone keeps only the server's address, your key and a few display preferences.

---

## Highlights

- 💬 **Chat** with any model on your server, with live replies, clean formatting and foldable thinking
- 🤖 **Agents** you can create, tune and talk to
- 📚 **Knowledge** collections the assistant can search, from documents and web pages
- 🧠 **Models**: load, pin, switch off, install and remove (administrators)
- 🌐 **In-chat browser**: the assistant opens pages, clicks, types and scrolls, while you watch
- 🛡️ **Private by design**: the app talks to your server and nothing else (the browser is the one, opt-in exception)
- 🎨 **Polished Material Design** that adapts to who is signed in, with a Developer mode for the technical extras

---

## Features

### Chat
- Conversations live on your server, so they are the same on the phone and in LocalAI's web interface.
- Replies stream in as they are written and are shown as rich text: headings, lists, tables, code blocks, quotes, bold, italics and strikethrough.
- **Thinking, folded away.** When a model thinks before it answers, the thinking sits in a card you can tap open. Common thinking tags are recognised automatically, and in Developer mode you can set your own. These are kept on the phone only.
- Tool use shows as small chips in the conversation, so you can see what happened at a glance.
- **Message controls**, like the web interface:
  - **Stop** a reply while it's being written.
  - **Copy** any message. Replies are copied without their thinking.
  - **Edit** one of your messages and send it again. The chat continues from there.
  - **Regenerate** the last reply.
  - **Fork** the chat from any message into a new chat, leaving the original as it was.
  - Tap or hold your own message for its options. A reply has its buttons underneath it.
- Pick the model from the title bar, or switch the model of an open chat without losing its history.
- **Chat menu:** rename, chat settings (extra instructions, creativity and thinking effort; more in Developer mode), regenerate the last reply, clear, compact or delete.
- Chats in the side panel are grouped by day (Today, Yesterday, Previous 7 days…), with a search and an Agents filter. Hold a chat to rename, duplicate or delete it.
- A grey dot blinks beside a chat while its model is working; a green dot shows a finished reply you haven't opened yet.
- Chats name themselves: after the first reply, the chat's own model writes a short title. A name you chose is never replaced, and the rename dialog can suggest one.

### In-chat browser
When fetching a page isn't enough, the assistant can use a real web browser on your phone, built on Firefox's engine.

- **You decide, chat by chat.** Tap the globe at the top of a chat and allow it. It stays off everywhere else.
- **Always visible.** While the browser is on, a bubble above the message box shows what the assistant is doing ("Opening…", "Clicking…", "Scrolling down…").
- **Watch it live.** Tap the bubble to see the page. Each click, each field it types into and each scrolled area is outlined in green. You can tap and type in the page yourself, for example to sign in.
- **It can do real work:** open addresses, read the page, click, type and send forms, go back, and scroll (up, down, to the top or bottom, to a given item, or inside panels with their own scroll bar).
- **Sees the page** as text, and as a picture when your model can see images.
- **Ad blocking built in:** uBlock Origin and Decentraleyes come with the app.
- **Kept apart.** Each chat gets its own private browser, with its own cookies and sign-ins. Nothing is kept on the phone and nothing is shared between chats. Up to three chats can use the browser at the same time.
- **Saved when you're done.** Tap × on the bubble to close the browser. The conversation is saved to your server's chat list, and the browser is fully unloaded once no chat uses it.

### Agents
- Browse your agents, start a new one from scratch or from one of the server's templates, and chat with any of them.
- Edit everything in tidy, folding groups: about, model, tools and knowledge, abilities, and memory.
- When you delete an agent, choose whether to keep or delete what it remembered.

### Knowledge
- Collections of your own, and those shared with you.
- Add documents from the phone, read and remove them, and add web pages the server re-reads on a schedule.
- **Try a search** to see what the assistant would find, with match scores.
- Empty or delete a collection, and get a warning when the server's search model needs attention.

### Models (administrators)
- See every installed model and its state: in memory, kept loaded, or switched off.
- Load and unload, keep loaded, switch off, delete, or re-read model files.
- Search the model gallery and install, with progress as it downloads.

### Server settings (administrators)
- The server's settings, grouped into folding sections with plain names.
- Everyday settings by default, and every setting in Developer mode.

### Tool connections (Developer mode)
- Add MCP tool connections (web or command), with tokens, headers or environment values that are write-only once saved.
- Limit a connection to agents only, switch it on or off, test it to see each tool it offers, or remove it.

### Your account
- Change your name and password.
- Create API keys with an expiry date (shown once) and revoke them.

### Photos, files and voice notes
- **The + button** beside the message box adds photos and videos, a new photo from the camera, any file, or a voice note. They wait above the box until you send, and the server saves them in the chat's folder.
- **Voice notes** are recorded in the app; the server writes down what you said for the model.
- **Long pastes** (over 250 characters) become a "Pasted text" card instead of filling the box. Tap it to read and edit it full screen. The model gets it as part of your message.
- Sent messages show their files, with photos loaded from your server.

### Your server's branding
- The app shows your server's name, tagline, logo and accent colours exactly as set in LocalAI (Settings > Branding in the web interface): in the side panel, on the welcome and Settings screens, and on a new chat.
- Until the app connects, and if a logo is in a format Android can't show (SVG), LocalAI's own logo stands in.
- The app's home-screen icon and name come from LocalAI itself: the build takes the llama logo from LocalAI's GitHub repository (pinned and checked), and the app is called "LocalAI".

### Made for everyone
- **A floating dock** for Chat, Agents, Knowledge, Models and Settings. In a running chat it folds into a round button beside the message box, so the messages keep the room.
- **Shows only what you may use.** The app asks the server who is signed in and shows only the sections that person has access to. Administrators see everything, and a server without user accounts shows everything.
- **Plain-language messages.** Problems are explained in everyday words instead of error codes.
- **Developer mode** (Settings > This phone) shows the technical extras when you want them: every server setting with its real name, tool connections, reverse-proxy headers, custom thinking tags, and the technical detail behind each message. It is kept on the phone only.

---

## Getting started

1. Download `LocalAI-Chat-<version>.apk` from this repository's **Releases** page.
2. Open it on your phone and allow installing from that source when Android asks.
3. Open **LocalAI Chat** and enter your server:
   - **Server address:** where LocalAI listens, for example `http://192.168.1.10:8080`.
   - **API key:** only if your LocalAI uses keys or user accounts. You can create one in LocalAI's web interface.
4. Tap **Connect** and pick a model from the title bar.

**Behind a login proxy?** Turn on Developer mode, then add the headers your proxy expects, one `Name: value` per line, such as `CF-Access-Client-Id: …`. They are sent with every request.

Your phone needs to reach the server, on the same Wi-Fi or through a VPN. Chats need to be on in LocalAI, which they are by default.

**Requirements:** Android 8.0 or newer on a phone with a 64-bit ARM processor, which covers nearly every phone from recent years.

---

## Privacy and security

- **One server, nothing else.** Every request goes to the address you entered. Redirects are never followed, and only `http` and `https` addresses are accepted.
- **Nothing is fetched at runtime.** There are no web fonts, remote images, CDNs, analytics or Google Play Services. Everything the app shows is built into it, and links and images in replies are shown as text, never opened.
- **Minimal permissions.** The app needs network access, and the microphone for voice notes (asked the first time you record one). Photos, the camera and files go through Android's own pickers and camera app, which need no permission. The browser engine adds two that Android grants without asking (checking whether the phone is online, and keeping the screen awake for video). Only the main screen can be opened by other apps.
- **No backups of your data.** The app's data is excluded from cloud backup and from device-to-device transfer.
- **Files:** the app only reads files you pick yourself, to send in a chat or add to a knowledge collection. Photos taken and voice notes recorded for a message wait in the app's private cache and are deleted once sent.
- **HTTPS** trusts only the system's certificate authorities. Plain `http` is allowed because LocalAI usually runs on a home network. Use HTTPS if your network isn't trusted.
- **The browser is the one exception**, because visiting websites is its job, and it is opt-in for each chat. It runs in its own sealed-off process, with private sessions, strict tracking protection, no saved passwords, no remote debugging and no Google Safe Browsing lookups. It opens only web pages. It refuses downloads and links to other apps, and it never gives pages your camera, microphone, location or notifications. uBlock Origin may refresh its filter lists from the internet while the browser is open. Passkeys aren't supported in this browser.
- **Release builds** are minified and not debuggable.

---

## For developers

Built with Kotlin and Jetpack Compose (Material 3), plus a few well-known libraries: the CommonMark parser for rich text, and GeckoView for the browser. Networking uses Android's own `HttpURLConnection` and `org.json`. The code favours small, single-purpose pieces:
- `Api` is the only network code: every request goes to the configured server, and every name in a path is encoded.
- Each server feature has its own file (`Chats`, `Agents`, `Knowledge`, `Connectors`, `Models`, `ServerSettings`, `Account`, `Branding`), and `Completions` makes one-off model requests (chat titles, browser turns).
- What the screens show is split by job: `Session` (the server and this phone's choices), `ChatList` (the side panel), `Conversation` (the open chat and its live stream) and `browser/BrowserChats` (chats using the browser). `AppViewModel` only does what spans them, and `Feedback` shows every failure in plain words.
- `ui/` holds one file per screen plus shared pieces in `Section.kt`.
- `browser/` holds the in-chat browser, which runs in its own process.

Building needs JDK 21 and the Android SDK.

```sh
./gradlew testDebugUnitTest lintRelease   # tests (against a fake LocalAI) and lint
./gradlew assembleRelease                 # builds the app
```

Everything from outside (the browser's ad blockers and LocalAI's logo) is downloaded once at build time, checked against a pinned SHA-256 fingerprint and packed into the app; the phone never downloads them. GitHub Actions tests every change and attaches a built app to each release.

## License

GPL-3.0, see [LICENSE](LICENSE).
