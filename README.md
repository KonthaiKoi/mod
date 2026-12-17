# BotChat 3.0 Preview

An Android workspace for managing Discord bot accounts and using their permitted server text channels. This is an independent client built on the official Discord API; it is not an official Discord app and does not log in as a human user.

## What's new in v3
- Multiple saved bot-account profiles, with Bot Tokens encrypted locally using Android Keystore (AES-GCM).
- Bot account verification through Discord's `GET /users/@me`.
- Server discovery from Gateway guild events, with a manual Server ID fallback and an explicit ID confirmation step.
- Server overview and ordered text, announcement, and forum channel listing.
- Redesigned dark interface with account workspace, server cards, channel list, message cards, timestamps, attachment links, and embed text.
- Message actions: reply, copy, add reactions, edit or delete the bot's own messages.
- Image/file attachment, typing indicator, presence selection, message refresh and polling.
- Gateway heartbeat acknowledgement handling and reconnect backoff.

## Important Discord API boundaries
- The app uses a **Bot Token**, not a user token. It cannot sign in as a normal Discord user or access user-only features.
- Server discovery depends on Gateway READY / GUILD_CREATE events and the bot's membership. A server may not appear immediately; manual Server ID entry is available.
- The bot can only view channels and messages allowed by its server/channel permissions.
- Message content may require the privileged Message Content Intent to be enabled and, for some applications, approved by Discord.
- Voice channels, calls, user DMs, member moderation, slash-command management, and other unavailable bot-client features are intentionally not represented as working controls.
- This preview is not a complete recreation of Discord. It uses familiar chat interaction patterns while keeping Discord branding and account boundaries clear.

## Build
GitHub Actions builds a debug APK on pushes to the development branches or via workflow dispatch:
**Actions → Build BotChat APK → latest successful run → Artifacts → BotChat-debug-apk**.

## Safety and token handling
Use only bot tokens you own or are authorized to manage. Never send a token in chat or commit it to source control. The app encrypts stored tokens using Android Keystore, but no local storage method can protect a token if the device itself is compromised. Revoke and regenerate any exposed token in the Discord Developer Portal.

The APK produced by this workflow is an unsigned debug build for testing, not a Play Store release. The build passing confirms compilation only; test on a real device and a test server before relying on live Discord operations.
