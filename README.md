# BotChat Studio 4.3.1 Preview

BotChat Studio is an independent Android workspace for managing Discord bot accounts and using server resources those bots are authorized to access. It is not an official Discord app and does not log in as a human Discord user. Bot Tokens only.

## 4.3.1 improvements

- Fit the in-app player using video pixel-aspect-ratio and rotation metadata, improving portrait, anamorphic, and rotated-video sizing.
- Guard ExoPlayer release so closing the video dialog and stopping the activity do not release the same player instance twice.

## 4.3.0 improvements

- Media3 ExoPlayer replaces the previous VideoView playback path, with decoder fallback enabled and an in-app error dialog that offers explicit open-with-another-app, copy-link, and download actions.
- Broader video filename detection, including MP4, WebM, MOV, MKV, AVI, MPEG/MPG, OGV, FLV, WMV, MTS/M2TS, TS, VOB, ASF, 3G2, and other common formats.
- Load older messages in pages of 50 and search/filter the messages currently loaded in the app.
- Message font size choices (12/14/16/18).
- Richer message rendering for Markdown-style formatting and embeds.
- Custom emoji reaction display and add/remove reaction behavior.
- Improved Gateway fatal-close handling, typing-name display, HTTP 429 retries, network-toast throttling, and avoiding unnecessary message-list refreshes.

## 4.1.x features retained

- Discord-style mention picker for `@everyone`, `@here`, individual users, and server roles. Outgoing requests specify `allowed_mentions`, and global/role notifications require confirmation.
- Blue styling for user, role, `@everyone`, and `@here` mention tokens.
- Inline image previews, audio playback, PDF page preview, text preview for TXT/MD/JSON/XML/CSV/LOG, and downloads for other files.
- Multiple bot profiles with tokens encrypted locally using Android Keystore (AES-GCM).
- Channel categories grouped by `parent_id`, collapsible categories, channel search, channel topics, pinned-message viewer, replies, reactions, copy, edit/delete own bot messages, timestamps, embed rendering, and typing indicator.

## Build configuration

- Application ID: `com.example.botchat` (keep stable for Android updates).
- Version name: `4.3.1`; version code: `11`.
- Minimum SDK 26; compile/target SDK 34.
- Android Gradle Plugin 8.5.2; CI Java 17 and Gradle 8.7.
- OkHttp 4.12.0; Glide 4.16.0; AndroidX Media3 ExoPlayer/UI 1.3.1.

Pushes to development branches create a Debug APK and a complete source/APK ZIP. Stable Release signing is conditional on private GitHub Actions secrets documented in [SIGNING.md](SIGNING.md). Never commit a keystore or signing password. Because older CI debug APKs can have different signing certificates, Android may require a one-time migration before updating from a preview build. Back up important local data before uninstalling.

## Discord API boundaries

- Use only Bot Tokens that you own or are authorized to manage; never use personal/user tokens.
- The bot must be in the target server and have the permissions required for each action.
- Member autocomplete uses the Search Guild Members API. Some member features require privileged `GUILD_MEMBERS` intent.
- Message content, embeds, and attachments may require the `MESSAGE_CONTENT` privileged intent.
- Voice/Stage calls, DMs, full moderation, slash-command management, and Forum/Media posting/thread interaction are not implemented in this preview.

## Video compatibility

ExoPlayer improves the in-app playback path, but no Android player can guarantee playback of every codec/profile/container on every device. Unsupported clips show an error in the app with explicit alternatives. External apps are user-selected; the app should not silently switch away from the in-app player.

## Token safety

Saved tokens are encrypted locally with Android Keystore, but a compromised or unlocked device may still expose app data. Never send tokens in chat or commit them to source control. Revoke any token that has been exposed.
