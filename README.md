# LocalAI for Android

**Your own AI, in your pocket.** A native Android app for your [LocalAI](https://localai.io) server. Chat with your models, talk to them hands-free, run agents, manage knowledge and models, and let the assistant browse the web for you. Everything runs on the server you choose.

The app is a remote control: your chats, agents, documents and models all stay on your server. The phone keeps only how to reach your servers and a few preferences.

*This is an independent app. It is not made by, affiliated with or endorsed by the LocalAI project.*

---

## Highlights

- 💬 **Chat** with any model on your server, with live replies that survive a dropped connection, clean formatting and foldable thinking
- 🎙️ **Talk assistant**: speak and hear the answer as your phone's assistant, with the wake phrase, speech recognition and voice running on the phone, kept apart from your chats with its own settings, connection and threads
- 📎 **Photos, files and voice notes** in any message
- 🎨 **Create** pictures, video, speech, music and 3D objects, write down recordings, and find things in pictures
- 🤖 **Agents** you can create, tune and talk to, and **automations** that work while you don't
- 🔔 **Inbox and notifications**: approve, reject and reply from your phone, straight from your own server with no Google service
- 📁 **Projects** that give chats and agents shared files, memory and tool choices
- 🗂️ **Files**: browse, preview, upload and share what you and your chats keep on the server, with history, undo and a Trash
- 📚 **Knowledge** collections the assistant can search, from documents and web pages, and **skills** it opens when a task fits them
- 🧠 **Your server** (administrators): overview, models, updates, people, usage, a model router, a privacy filter and several machines
- 🌐 **In-chat browser**: the assistant opens pages, clicks, types and scrolls, while you watch
- 🛡️ **Private by design**: the app talks to your server and nothing else (the browser and the check for app updates are the two exceptions, both off until you turn them on)
- 🔌 **Connections and add-ons**: chat apps, accounts and tool servers your agents use
- 📱 **The phone as a tool**, if you allow it: alarms, calendar, contacts and location, each after a yes
- 🌍 **In your language**, following your phone or chosen in the app
- ✨ **Polished Material Design** in your server's own branding, adapting to who is signed in, with a Developer mode for the technical extras

---

## Features

### Chat
- Conversations live on your server, so they are the same on the phone and in LocalAI's web interface.
- Replies stream in as they are written and are shown as rich text: headings, lists, tables, code blocks, quotes, bold, italics, strikethrough and maths. LaTeX formulas and symbols are drawn on the phone; wide ones scroll sideways, and reading aloud says them in words.
- **Replies keep coming through a bad connection.** If the phone loses the stream (switching networks, the screen locking), the app picks it up where it stopped instead of showing an error.
- **Thinking, out of the way.** While a model works, one bar floats over the top of the chat and says what it is doing; tap it for every step. Afterwards a small light bulb under the reply, with the time it took, opens the same steps. Common thinking tags are recognised automatically, and in Developer mode you can set your own. These are kept on the phone only.
- Tool use shows as small chips in the conversation, so you can see what happened at a glance.
- **Message controls**, like the web interface:
  - **Stop** a reply while it's being written.
  - **Copy** any message. Replies are copied without their thinking.
  - **Edit** one of your messages and send it again. The chat continues from there.
  - **Regenerate** the last reply, from its ⋯ menu.
  - **Rate** a reply with a thumb up or down. A thumb down asks what was wrong, if you want to say, and can have the model remember what you want instead. You see the note word for word, and can change it, before it is saved.
  - **Fork** the chat from any message into a new chat, leaving the original as it was.
  - **Read aloud** a reply with the voice you chose for the Talk assistant, or **share** it with another app.
  - Tap or hold your own message for its options. A reply has its buttons underneath it.
- **Write while it works.** A message sent during a reply waits above the box and reaches the model at its next step. You can change or remove it until then. A message the server doesn't take comes back to the box.
- **Choose what a chat can use.** The + button beside the message box opens a page that switches tools, add-ons, tool connections, skills and saved agents on or off for that chat, and says whether its words can leave your server.
- **Setups** keep a model, thinking effort and tool choices under a name, to start new chats from. They are the same ones as in the web interface.
- **Goals and loops:** give a chat a goal and it goes on by itself until it is reached, or repeat a message every few minutes or hours. Pause, resume or end them in the chat, beside the helpers at work for it.
- **Commands:** type `/` for `/goal`, `/loop`, `/compact`, `/clear`, `/skill`, `/agent`, your skills by name and your own commands.
- **Dictate:** tap the microphone and what you say is written into the message box, a sentence at a time, for you to read before it goes.
- Pick the model from the title bar, or switch the model of an open chat without losing its history.
- **Chat menu:** a new chat, rename, chat settings (extra instructions, creativity and thinking effort; more in Developer mode), start or close the browser, regenerate the last reply, clear, compact or delete.
- **Context and speed:** the ring at the top of a chat shows how full the model's context is, in percent, and turns red when it is nearly full. Tap it for a bubble with the figures LocalAI's web UI shows (context used and left, model, backend, tokens in and out, time to first token, speed) and a button that compacts the conversation. The server doesn't keep these figures, so they start with the first reply after you open a chat.
- The side panel lists your chats by day, the newest first. Each has a picture (its agent's letter, a folder for a project, or a speech bubble), the time it was last used, and its agent, project or model. A pulsing grey dot means the model is thinking, a blue one that a reply came while you were elsewhere in the app. The button beside **Chats** narrows the list to agent chats, automated ones or those of a project. **One search** on top finds titles and the words of any message on the server, and opens the chat there; it also leads on to a search in your files and knowledge. Hold a chat to rename it, move it to a project, duplicate, save or delete it.
- A grey dot blinks beside a chat while its model is working; a green dot shows a finished reply you haven't opened yet.
- Chats name themselves: after the first reply, the chat's own model writes a short title. A name you chose is never replaced, and the rename dialog can suggest one.
- **Live voice:** talk in an open chat and hear the answers there, and show it a picture while you talk.
- **Save a chat** to the phone as Markdown.

### Photos, files and voice notes
- **The + button** beside the message box adds photos and videos, a new photo from the camera, any file, or a voice note, and opens what the chat can use. What you add waits above the box until you send, and the server saves the files in the chat's folder.
- **Voice notes** are recorded in the app; the server writes down what you said for the model.
- **Long pastes** (over 250 characters) become a "Pasted text" card instead of filling the box. Tap it to read and edit it full screen. The model gets it as part of your message.
- Sent messages show their files, with photos loaded from your server.

### Create
- Say what it should be, or start from a picture: pictures, video, speech, music and sound, and 3D objects. Change a picture with words, paint over the part to change, enlarge it or make it move.
- **Write down speech** with who said what and subtitles, **clean up a recording**, or **record a meeting** with the screen off. Tell everyone that you record.
- **Find in a picture:** things, depth and faces. **Whose voice is this?** compares a recording with the voices your server knows. Guesses about age, gender and mood are off until you turn them on.
- **Your voices:** record a voice for your server to speak with, if it is yours or you may use it.
- What is made is saved in your files on the server, in the folder **Create**, with how it was made, so you can change something and run it again. You can leave the app while your server works.
- A tile your server has no model for says so.

### The phone as a tool
- Off until you turn a switch on, for all chats or one: set alarms and timers, read and add to the calendar, look up a contact, share an approximate location.
- Every action shows a card first, and nothing runs without your yes. What a tool finds goes to your server as part of the chat. Such a chat runs from the phone, like one with the browser, and stops when the app is closed.

### Around the phone
- **Share to LocalAI** from any app, or select text and choose **Ask LocalAI**: summarise, translate, explain, check facts, continue a chat, or keep it in Knowledge.
- **Widgets:** ask, talk or make a picture, the result of an automation, and how your server is doing. A project, an agent or an automation can have its own icon on the home screen.
- **Several servers,** each with an address at home and one for when you are away. The app talks only to the one in use.
- **App lock** with fingerprint, face or phone PIN, and hiding the app in recent apps.
- **Languages:** English, German, Spanish, French, Italian, Portuguese (Brazil), Swedish, Turkish, Indonesian, Korean, Chinese (simplified) and Bangla.

### Talk assistant
Talk to your models and hear them answer, like a voice assistant. The Talk assistant is its own part of the app: it has its own section in Settings (**More > App settings > Talk assistant**), its own server connection, its own prompt and its own threads, and it never reads or changes your chats.

- **Start it your way:** your phone's assistant gesture (hold the power button, or swipe up from a bottom corner) once the app is your phone's assistant, the wake phrase, a long press on the app icon (**Talk**), **Try a talk** in its settings, or **Continue by talking** on one of its threads. Every way opens the same talk window, which uses only the Talk assistant's settings.
- **Its own connection:** a server address (and one for when you are away), API key and proxy headers of its own, copied from the app's connection the first time you open Talk and independent of it from then on. **Copy from the app** fills them in again on request.
- **A sheet that listens and answers.** It shows what it heard, sends it to the talk thread on Talk's server and shows the reply as it is written. Each part is read aloud as soon as it is done: what the model says before using a tool (“Let me look into that”) is heard while the tool runs, and a follow-up the server starts by itself is read too. It always says what it is doing: thinking (for how long, and with which tool), writing, reading aloud or reconnecting. While you wait, a soft tick every few seconds says the same without looking (**Sound while thinking**, on by default). With **Keep the conversation going** it listens again after each reply until you stop.
- **Interrupt it** by talking over it or with a tap. It can ignore voices in the background, and with **Only my voice** other people can't stop a reply: you read three sentences once, and the voice print made from them stays on the phone.
- **Talks with whoever you chose last**, a model or one of your saved agents on Talk's server, until you pick another in the talk window or in its settings.
- **Talk threads:** talks are kept in a **Voice** project on Talk's server, one thread per agent and one for the models, and a talk carries on in the last thread while it is recent. They are listed in the side panel under their own folding **Talk threads** heading, apart from your chats, and a talk never continues one of your chats. Open a thread to read it, delete it, or carry on by talking.
- **Talk prompt:** the instructions, creativity, focus, thinking effort and context size every new talk thread starts with, set once when the thread starts. The instructions start as plain-speech rules (one short paragraph, no Markdown or emoji) that you can edit, add to, or reset. None of it touches your chats' settings.
- **Ends when you say goodbye:** the default instructions ask the model to end its goodbye with `[[end]]` when you wrap up ("thanks, that's all"). The talk reads the goodbye (the marker itself is neither read nor shown), stops listening and closes, ready for the wake phrase again.
- **Agents can start a talk.** Turn on **Start a talk** for an automation, on its page or while you make it, and its answer rings on this phone as **Wants to talk**. Tap **Talk**: it reads the answer aloud and listens for yours, in the chat of that run on the app's own server. **Not now** leaves it in the inbox. Nothing on the server can turn this on. In **Settings > Talk assistant > When an agent starts a talk** you choose between **Ring and wait for me** (the default) and **Speak at once**, which begins by itself while you use the phone if LocalAI is its assistant, and still rings when the phone is locked, in a call or on Do Not Disturb. An automation you agree to in a talk ("in ten minutes, tell me to check the oven") calls back the same way when Talk uses the app's server. It needs phone notifications, and opens no connection of its own.
- **Wake phrase** (off by default): say "Hey Local", or a phrase of your own, to start talking without touching the phone. A plain warning above the switch explains the trade-offs first: the microphone stays open in the background, it uses more battery, and Android requires a notification, which the app keeps silent, without a dot on the icon, at the bottom of your notifications. Listening for the phrase happens on the phone; nothing is sent until it hears it. It pauses during calls and when another app uses the microphone, and the notification offers **Pause for an hour** and **Turn off**. A pause ends by itself also when the phone slept or restarted, and **Listen now** ends it early. On a locked phone it stays silent unless you turn on **Answer on the lock screen**; approvals need the phone unlocked either way.
- **On the phone or on Talk's server:** a normal setting chooses where speech recognition and the voice run. On the phone, the built-in models work offline and nothing leaves the phone until your words go to the thread. On the server, LocalAI's own speech models and voices are used.
- **Eight phone voices**, or any voice the server offers, at the speed you like.
- **Other apps' voice typing** can use the same speech recognition, on Talk's settings, since Android asks the phone's assistant to provide it.
- **English on the phone:** the built-in wake phrase, speech recognition and voice understand English only. For other languages, choose your server's speech models.
- **Advanced talk settings**, a switch of its own apart from the app's Developer mode, picks the server's speech models and voice, swaps any phone model for one from Talk's server (checked by address and, if you give it, SHA-256), tunes the pause before a turn ends and the wake phrase sensitivity, sets thinking tags and proxy headers, and shows error details. Your choices stay when it is turned off.

### In-chat browser
When fetching a page isn't enough, the assistant can use a real web browser on your phone, built on Firefox's engine.

- **You decide, chat by chat.** Tap the globe at the top of a chat and allow it. It stays off everywhere else.
- **Always visible.** While the browser is on, the globe is green, with a dot that blinks while the assistant works in it. The thinking bar says what it is doing ("Opening…", "Clicking…", "Scrolling down…").
- **Watch it live.** Tap the globe to see the page. Each click, each field it types into and each scrolled area is outlined in green. You can tap and type in the page yourself, for example to sign in.
- **A browser for you too.** Type an address or words to search for, find words on the page, go back and forward, load again, fill the screen with a video, or open the page in your own browser. Lists, calendars, messages, sign-in windows and file fields of a page work as you expect.
- **Up to four pages in a chat,** so the assistant can compare them. They share their sign-ins, and a window that a page opens is one of them.
- **Files go to your server.** When a page offers a file, you are asked first. It is put into the folder "Browser" of your files on the server, and the assistant gets what it says (a PDF's words need Android 15; before that, a model that can see gets its first page as a picture).
- **Share a page to it.** Share a link from any app, choose LocalAI and *New chat with the browser*.
- **Take over at any time.** *Take over* has the assistant wait while you use the page, and *Give back* shows it the page as you left it. *Stop* ends its work.
- **Carries on without you.** When you leave the app, the assistant finishes its answer under a silent notification that says what it does, and tells you when it is done or needs you. Turn this off under **Settings > Browser**.
- **It can do real work:** search the web (with DuckDuckGo, or another you pick under **Settings > Browser**), open addresses, read the page or only its main text, click, fill in whole forms at once and send them, go back, and scroll (up, down, to the top or bottom, to a given item, or inside panels with their own scroll bar).
- **Reads the page** as text, a part at a time from where it is scrolled to, with what is inside embedded frames. A model that can see images may ask for a picture too.
- **Made to be quick.** It goes on as soon as a page can be read, without waiting for pictures and ads, and answers appear as they are written. *Quick steps* (**Settings > Browser**, on by default) has the model think less while it browses. In Developer mode every step says how long the model and the browser took.
- **Passwords stay yours.** What is in a password or payment card field is never given to the model.
- **Ad blocking built in:** uBlock Origin and Decentraleyes come with the app.
- **Kept apart.** Each chat gets its own private browser, with its own cookies and sign-ins. Nothing is kept on the phone (a copy of a file you give a page goes when the browser closes) and nothing is shared between chats. Up to three chats can use the browser at the same time.
- **Asks first.** It asks you before it opens an address on your home network, and before it sends a form, showing what is filled in. Searches need no question, and you can turn the question about forms off until the browser closes.
- **Saved when you're done.** *Close the browser* is in the ⋮ menu of the chat and of the page. The conversation is saved to your server's chat list (as a chat of its own when the one you started from has an agent, files or other things a copy would lose), and the browser is fully unloaded once no chat uses it.

### Projects
- Open **Projects** in **Library**: filter by active, archived or broken, make a new one, or open one.
- A project page shows an overview, its chats, its memory (the index every chat reads and topic files), its tool defaults (always-on tools and an optional limit) and its agents, with tabs for its files, its own skills, what runs by itself in it, and the chat apps its agents answer in.
- Start a chat in a project from its page or from the chip on a new chat. Move a chat, or let it read from up to eight other projects, in its chat settings.
- Projects others share with you are listed below your own: read their memory, or start a chat that reads from one.
- Archive, restore or delete a project. A delete waits 8 seconds so you can undo it. The Talk assistant's Voice project is listed too; Talk keeps working if you rename, archive or delete it.

### Files
- Open **Files** in **Library** for everything you and your chats keep on your server: folders, search by name or by the words inside, and the folders others share with you.
- **Look at a file without another app:** photos with zoom, PDF, sound, video, Markdown, text and code, and the tables, text and slides of Excel, CSV, Word and PowerPoint files. Text and tables are cut when very long.
- **Save** a file to the phone, **share** it to another app, or **ask about it** in a new chat.
- Add files or folders, rename, move and unpack archives. Hold one to choose several, and move or delete them together. When a name is taken, you choose to keep both, replace or skip.
- **Nothing is lost by accident.** Deleted files go to the Trash, and History shows every change, also those a chat made, each with Undo.
- Files you sent, and files a reply made, open with a tap in the chat.
- To show or share a file, the app keeps a copy for as long as that takes, and clears any that is left when it next starts. Sharing a folder with other people is done on LocalAI's web page.

### Knowledge
- Collections of your own, and those shared with you.
- Add documents from the phone (they keep uploading when you leave the page, and one that fails doesn't stop the others), read and remove them, and add web pages the server re-reads on a schedule.
- **Try a search** to see what the assistant would find, with match scores.
- Empty or delete a collection, and get a warning when the server's search model needs attention.

### Ratings
- Open **Ratings** in **Library** for the replies you rated and what the model remembers from them. Tap a rating to open its chat, or delete a rating or a note.
- Ratings are files on your server, in the folder **Ratings**, one for each chat. Each keeps a copy of the reply and up to seven messages before it, so they could train a model later. Deleting a chat in the app moves its ratings to the Trash.
- The notes are lines in LocalAI's own memory, for every chat or for one agent, and follow its memory switches.

### Skills
- Open **Skills** in **Library**: instructions the model opens when a task fits them, by where they come from (yours, your agents', your server's).
- Read one, use it in a new chat, write your own, or import a `.md` or `.zip` file from this phone. Your own can be saved to the phone as a `.zip`. Scripts in a skill are only stored on the server; the app runs nothing.
- Deleted skills go to the Trash of your files. Plugins are added on LocalAI's web page.

### Agents
- Browse your agents, start a new one from scratch or from one of the server's templates, and chat with any of them.
- Edit everything in tidy, folding groups: about, model, tools and knowledge, abilities, and memory.
- When you delete an agent, choose whether to keep or delete what it remembered.

### Automations
- In **Agents**, see what your server does by itself: what runs when, how the last run went, and a switch for each. **Runs** lists the latest runs of all of them; tap one to read its chat or its steps.
- Make one by answering four questions: when it should happen (at a time, when a file arrives, or when a web call does), what to do, where the answer goes, and what it may do on its own. It only reads and answers unless you allow more.
- Or ask for one in a chat, in your own words, and confirm what the model proposes.
- Run one now, edit it, or delete it. Automations with several steps show each step and can be stopped. Steps that ask an agent, look for words, send a message or tell your inbox are added in the app; other kinds on LocalAI's web page.

### Inbox and notifications
- **Inbox** (under More) lists what happened on your server, by day, with filters. What needs you comes first: automations that ask before a step, and changes your models proposed, each with its answers.
- Tap an item to open its chat, or its page on LocalAI's web interface when the app has no page for it. Mark items read, delete them, or clear everything you have read.
- **Phone notifications** (off by default; More > App settings > Notifications): news, approvals, and replies that finish after you leave the app. Approve, reject, reply, talk or mark read from the notification. Approving, rejecting, replying and talking ask you to unlock the phone.
- They arrive at once, because the app keeps one connection to your server open. Android shows a permanent, silent notification for it, with **Turn off**, and it uses some battery. Nothing polls, and no push service or Google service takes part.
- You choose what the lock screen shows: only that something is there, the title, or everything.
- If they come late while the phone sleeps, set the app to "Not optimised" in Android's battery list; the settings lead there.

### Connections and add-ons
Both are in **More**.

- **Chat apps:** choose which agent answers in each, who may write to it and what they may do. Pair a person with a code before they can do anything sensitive.
- **Accounts** your agents may use. Signing in to one opens LocalAI's web page.
- **Tool servers** (MCP), at a web address or as a command on the server, with tokens, headers or environment values that are write-only once saved. Limit one to agents only, switch it on or off, test it to see each tool it offers, or remove it.
- **Add-ons:** see what is installed, its page's place in More, and what is next in your calendar. LocalAI takes installing, updating and changing add-ons from its own web page only, so those buttons lead there.

### Train a model
- Teach a model with your own examples: pick a file, choose how, and watch the error fall. Stop when you like, and use any saved copy.
- **Make a model smaller**, so it needs less memory.
- Both are in **More** for everyone the server allows it to, and need an engine for it on the server.

### Your server (administrators)
- **Overview:** what needs you, memory and disk, what is loaded, and the last 24 hours.
- **Updates and storage:** update engines, models and LocalAI's parts, and free up space.
- **People:** accounts, what each may use, limits and invitations. **Usage:** tokens, requests and logs.
- **Model router** picks a model for each message. **Privacy filter** hides private words before a model sees them; try it on a message first.
- **Cluster:** the machines that work together, where models run, paired devices, and other servers whose models yours uses.

### Models (administrators)
- See every installed model and its state: in memory, kept loaded, or switched off.
- Load and unload, keep loaded, hold at its version, switch off, delete, or re-read model files.
- Give a model other names, choose a stand-in for when it fails, change its settings and read its log.
- **Add a model** that fits your server from the gallery, Hugging Face or Ollama, from a link, or from another server. Installs run on the server, so you can leave the page; they show with their progress, also when started elsewhere, and can be paused or cancelled.

### Server settings (administrators)
- The server's settings, grouped into folding sections with plain names.
- Everyday settings by default, and every setting in Developer mode.

### Your account
- Change your name and password, and see how much you used.
- Create API keys with an expiry date (shown once) and revoke them.

### Your server's branding
- The app shows your server's name, tagline, logo and accent colours exactly as set in LocalAI (Settings > Branding in the web interface): in the side panel, on the welcome and Settings screens, and on a new chat.
- Until the app connects, and if a logo is in a format Android can't show (SVG), LocalAI's own logo stands in.
- The app's home-screen icon and name come from LocalAI itself: the build takes the llama logo from LocalAI's GitHub repository (pinned and checked), and the app is called "LocalAI".

### Made for everyone
- **One side panel for everything:** ☰ on every main page, or a swipe from the left edge, opens New chat, Create, Library (projects, files, knowledge, skills and ratings), Agents (with automations), More (inbox, connections, add-ons, app settings, and for administrators everything about the server) and your chats. At its foot are your name, your server and whether it answers, and the settings. The number on ☰ says how much is new. While you type in a running chat, the title and the buttons under replies hide; pull the messages down to see the title. On a tablet the panel always stays beside the page.
- **Appearance** (More > App settings > Appearance): light, dark or as the phone; the main colour, which can follow your wallpaper (Android 12 and newer) and otherwise is your server's; and the text size in chats. It is kept on the phone only.
- **Shows only what you may use.** The app asks the server who is signed in and shows only the sections that person has access to. Administrators see everything, and a server without user accounts shows everything.
- **App updates** (More > App settings > App updates): choose how often the app looks for a new version of itself, from every hour to every 5 days, or Never, as it starts. It downloads a new version on Wi-Fi, or on mobile data when you say so, and a notification asks you to update. Read what is new first, or tap **Update**. Android asks you once to allow the app to install its updates; before Android 12 it also asks each time.
- **Plain-language messages.** Problems are explained in everyday words instead of error codes.
- **Developer mode** (More > App settings) shows the technical extras when you want them: every server setting with its real name, a model's raw settings, more chat settings, limits and cron schedules for automations, reverse-proxy headers, custom thinking tags, and the technical detail behind each message. It is kept on the phone only.
- **About** (More > App settings > About) shows the app's version, its license, the source code address and the open-source licenses of everything it is built with, all inside the app.

---

## Getting started

1. Download `LocalAI-Chat-<version>.apk` from this repository's **Releases** page.
2. Open it on your phone and allow installing from that source when Android asks. Later versions can come by themselves: see **App updates** in the app's settings.
3. Open **LocalAI** and enter your server:
   - **Server address:** where LocalAI listens, for example `http://192.168.1.10:8080`.
   - **API key:** only if your LocalAI uses keys or user accounts. You can create one in LocalAI's web interface.
4. Tap **Connect** and pick a model from the title bar.
5. Optional: to talk to it with the assistant gesture or a wake phrase, open More > App settings > Talk assistant and tap **Make LocalAI your phone's assistant**.

**Behind a login proxy?** Turn on Developer mode on the first screen, then add the headers your proxy expects, one `Name: value` per line, such as `CF-Access-Client-Id: …`. They are sent with every request.

Your phone needs to reach the server, on the same Wi-Fi or through a VPN. Chats need to be on in LocalAI, which they are by default.

**Requirements:** Android 8.0 or newer on a phone with a 64-bit ARM processor, which covers nearly every phone from recent years. The app is about 200 MB, most of it the browser engine and the on-phone speech models.

---

## Privacy and security

- **One server, nothing else.** Apart from the two exceptions below, every request goes to the server in use, at an address you entered. When it has two addresses, the app first checks, without your key, that LocalAI answers at the one at home. The Talk assistant has a server of its own, which is the same one unless you change it. What LocalAI allows only on its web page opens in your phone's browser, when you tap it. Redirects are never followed, and only `http` and `https` addresses are accepted.
- **Nothing the app shows or runs on is fetched at runtime.** There are no web fonts, remote images, CDNs, analytics or Google Play Services. Everything the app shows is built into it, and links and images in replies are shown as text, never opened.
- **Minimal permissions.** The app needs network access, and the microphone for dictation, voice notes, meetings and the Talk assistant (asked the first time you use one). Calendar, contacts and approximate location are asked for only when you turn on that switch under Phone as a tool. The wake phrase also needs a microphone background service and its notification, used only while that switch is on. Notifications, when you turn them on, need Android's permission, a background service for the one connection to your server, and starting again after the phone restarts. Photos, the camera and files go through Android's own pickers and camera app, which need no permission. A few more are granted by Android without asking: setting an alarm, seeing whether the phone is online, staying awake while an answer comes in, and updating itself without a second question once you allowed it to install its updates. Other apps can open only the main screen, the share sheet (which sends nothing until you say so) and the on-phone speech recognition (which requires them to hold the microphone permission themselves); only Android itself can start the assistant.
- **Your voice stays on the phone by default.** The wake phrase, voice detection, speech recognition and the voice run on the phone with models built into the app. Only the words you said go to your server, as a chat message. The voice print of **Only my voice** never leaves the phone, and is deleted when you turn that off. Choosing "on your server" sends the recording to your LocalAI server instead, and nowhere else. Dictation and reading aloud in chats follow the same choice, and use the app's own server, never the Talk assistant's if that is another one.
- **Notifications come from your server only.** The phone remembers which items it has shown, never their words. The buttons can be used only by Android and the app itself.
- **No backups of your data.** The app's data is excluded from cloud backup and from device-to-device transfer.
- **Files:** the app only reads files you pick yourself, to send in a chat or add to a knowledge collection. Photos taken and voice notes recorded for a message wait in the app's private cache and are deleted once sent. A recorded meeting waits in the app's private storage until the server has written it down. The Talk assistant keeps no recordings.
- **HTTPS** trusts only the system's certificate authorities. Plain `http` is allowed because LocalAI usually runs on a home network. Use HTTPS if your network isn't trusted.
- **The browser is one exception**, because visiting websites is its job, and it is opt-in for each chat. It runs in its own sealed-off process, with private sessions, strict tracking protection, no saved passwords, no remote debugging and no Google Safe Browsing lookups. It opens only web pages, and one on your home network only after you allow that address; pages from the internet can't reach into your home network. It fetches a file only when you say yes, straight to your server, refuses links to other apps, and it never gives pages your camera, microphone, location or notifications. uBlock Origin may refresh its filter lists from the internet while the browser is open. Passkeys aren't supported in this browser.
- **App updates are the other exception**, and off until you choose how often to check. The app then asks GitHub, where it is published, for the latest version. GitHub sees your internet address, and nothing about you, your phone, your chats or your server. Only this part of the app knows GitHub, reaches nothing else, and runs in its own process, which ends after each check. On **Never** it is disabled in Android itself, so nothing can start it, and it is stopped at once if it runs. A download is checked against GitHub's SHA-256 and this app's signing key, and Android accepts only an update signed with that key.
- **Release builds** are minified and not debuggable.

---

## For developers

Built with Kotlin and Jetpack Compose (Material 3), plus a few well-known libraries: the CommonMark parser for rich text, ZXing to draw QR codes, GeckoView for the browser and sherpa-onnx for the Talk assistant. Networking uses Android's own `HttpURLConnection` and `org.json`. The code favours small, single-purpose pieces:
- `core/` holds what every part needs: `Http` is the only way to the server (every request goes to the configured one, and every name in a path is encoded), `Route` chooses between its address at home and the one for away, `Live` keeps an event stream going, `Server` is one object per server, `Pages` lists the app's pages and the way back, and `Words` has the texts in other languages.
- Each part of the app has a package with its data and its screens together: `chat`, `create`, `projects`, `files`, `knowledge`, `skills`, `agents`, `automations`, `connections`, `inbox`, `server`, `routing`, `training`, `ratings`, `phone` and `settings`. `ui/` holds the pieces they share.
- `AppViewModel` only does what spans several parts, and `Feedback` shows every failure in plain words.
- **Texts** are written in English in the code, as `tr("Moved {} to the Trash.", name)`. `app/src/main/assets/words/` has one file per language; a test fails when a text is missing, left over, or has other gaps than the English one.
- `browser/` holds the in-chat browser, which runs in its own process.
- `updates/` has the app update itself: `Updates` is the choice, the files and the schedule, `UpdateService` checks and downloads in its own process, `GitHub` is the only code that talks to GitHub, and `Installer` hands the new version to Android.
- `talk/` holds the Talk assistant, apart from the app's chats: its own settings and storage (`TalkSettings`, `TalkStore`), threads (`TalkThreads`, `TalkThreadList`), the listening pipeline (`Ears`, `WakePhrase`, `Speech`, `Talk`), what a talk is doing (`Doing`), its screens (`TalkActivity`, `TalkSettingsActivity`, `TalkThreadActivity`), the phone's assistant (`Assistant`) and the wake phrase service (`WakeService`). It shares the plain server code (such as `Http`, `Chats`, `Models`, `Agents` and `Projects`) and the screen pieces, never the app's own state.
- `Notices` lists every third-party project for the in-app licenses page; keep it in step with [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) (a test checks they match).

Building needs JDK 21 and the Android SDK.

```sh
./gradlew testDebugUnitTest lintRelease   # tests (with a fake LocalAI and a simulated phone) and lint
./gradlew assembleRelease                 # builds the app
```

Everything from outside (the browser's ad blockers, LocalAI's logo, the speech engine and its models, and ONNX Runtime's license notices) is downloaded once at build time, checked against a pinned SHA-256 fingerprint and packed into the app; the phone never downloads them. GitHub Actions tests every pull request.

**Releasing:** raise `appVersion` in `gradle.properties`, in a pull request or directly on `main`. Once it is on `main`, GitHub Actions signs the app and publishes it as a release with that version. Don't create the release or its tag by hand: a version that already has a tag is skipped.

## License

LocalAI for Android is free software under the GPL-3.0, see [LICENSE](LICENSE). It comes with no warranty.

It is built with other open-source projects: AndroidX and Jetpack Compose, Kotlin, CommonMark, ZXing, GeckoView, uBlock Origin, Decentraleyes, sherpa-onnx, ONNX Runtime and the speech models listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), with their licenses, copyright lines and how each license's terms are met. The same notices are in the app under More > App settings > About > Open-source licenses.

"LocalAI" and the LocalAI logo belong to the LocalAI project. The app uses them, under the LocalAI repository's MIT license, only to show which server it works with.
