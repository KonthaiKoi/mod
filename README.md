# BotChat Studio 4.1.2 Preview

BotChat Studio is an independent Android workspace for managing Discord bot accounts and using server resources that those bots are permitted to access. It is not an official Discord app and does not log in as a human Discord user.

## V4.1.1 bug fixes
- Ignore the bot's own Gateway typing event and automatically clear other users' typing indicator after a short interval.
- Render actual user, role, `@everyone`, and `@here` mentions in blue with a subtle highlight.
- Replace multiple inline video surfaces with consistent video cards and a single aspect-ratio-fitted player dialog so each attachment can be opened independently.
- Recognize additional common video filename extensions (MKV, AVI, MPEG/MPG, OGV, FLV, WMV, MTS/M2TS, TS, VOB, ASF, and 3G2) even when the server provides a generic MIME type.

## V4.1 improvements
- Discord-style mention picker for `@everyone`, `@here`, individual users, and server roles. Sends explicit `allowed_mentions`, and asks before global or role notifications. Discord permissions still determine whether notifications are delivered.
- Inline image previews (including animated formats supported by Glide), inline video playback, audio playback controls, PDF page preview, and text preview for common text formats.
- Other attachment types can be downloaded through Android's Download Manager and opened with a compatible installed app.

## V4 improvements
- Channel list grouped by its actual category (`parent_id`), with category collapse and channel search.
- Circular bot and member avatars, profile identity sheet, and subtle page/message entrance motion.
- Member mention autocomplete using Discord guild member search, with user mention formatting and explicit allowed-mention IDs.
- Channel topic display, pinned-message viewer, and message pin/unpin action.
- Message reactions, reply, copy, edit/delete own messages, attachments, embed text, link handling, and typing indicator.
- Settings for Thai/English labels, animations, delete confirmation, and chat refresh interval.
- GitHub Release update check and versioned signed APK release workflow.
- Multiple bot profiles with tokens encrypted locally using Android Keystore (AES-GCM).

## Discord API boundaries
- Only Bot Tokens are supported. Do not use a personal/user token.
- The bot can only read or act in servers and channels where it is a member and has the required permissions.
- Member autocomplete uses the Search Guild Members API. The List Guild Members endpoint and some Gateway member features require the privileged `GUILD_MEMBERS` intent; those are not silently assumed.
- Text and announcement channels are supported for chat. Voice and Stage channels are listed but do not claim to support calls. Forum and Media channels are identified but direct posting/thread interaction is not implemented in this preview.
- Message content, embeds, and attachments may require the `MESSAGE_CONTENT` privileged intent to be enabled and approved for the bot application.
- User DMs, voice calls, full moderation, slash-command management, and other user-client-only or not-yet-implemented features are not presented as working.

## Building and updating
- Pushes to development branches build a debug preview APK.
- To produce a stable updateable APK, configure the private keystore secrets described in [SIGNING.md](SIGNING.md). Keep that keystore private and use it for every version.
- Push a version tag such as `v4.0` after signing is configured. The workflow builds the release APK and attaches it to the GitHub Release. The in-app update checker looks for the latest Release APK.
- Android requires the new APK to have a matching signing certificate to update an existing installation. Because earlier CI previews used runner-generated debug keys, the first stable release may require a one-time uninstall/reinstall migration. Back up your bot token securely first; uninstalling clears local app data.

## Token safety
Use only bot tokens you own or are authorized to manage. Never send tokens in chat or commit them to source control. The app encrypts saved tokens locally with Android Keystore, but a compromised device can still expose data. Revoke any token that has been exposed.
