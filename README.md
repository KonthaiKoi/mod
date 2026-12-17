# BotChat

Android app for basic Discord bot chat: list text channels in a server, read recent messages, send messages, reply, add quick reactions, and attach images.

## Download the APK
GitHub Actions builds a debug APK on every push to `main` and when manually dispatched. Open **Actions → Build BotChat APK → latest successful run → Artifacts → BotChat-debug-apk** and download `app-debug.apk`.

## Setup
1. Invite your bot to the target server.
2. Give it only the permissions it needs: View Channels, Read Message History, Send Messages, Attach Files, and Add Reactions.
3. Enable **Message Content Intent** in Discord Developer Portal if message text should be readable.
4. Install the APK and enter the bot token and server ID.

## Discord API limitations
- Bot tokens cannot use the OAuth2 user endpoint `GET /users/@me/guilds` to enumerate a user's servers. The app asks for a server ID directly and verifies it with `GET /guilds/{guild.id}`.
- Message text may be unavailable unless Message Content Intent is enabled (and approved where Discord requires it).
- The bot sees only channels it has permission to access.

## Security
The token is stored in the app's private local preferences. It is not included in source code or GitHub Actions. Anyone with control of the device/app may be able to access it. Reset the token in Discord Developer Portal if exposed.

This workflow creates an unsigned debug APK for personal testing, not a Play Store release.
