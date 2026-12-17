# BotChat Studio APK signing

The Android application ID is intentionally fixed at `com.example.botchat`. Do not change it if you want Android to recognize future APKs as updates to this app.

## One-time signing setup

Release APKs must always be signed with the same private keystore. Never commit the keystore or passwords to this repository.

Create a private upload keystore on a trusted computer:

```bash
keytool -genkeypair -v -keystore botchat-upload.jks -alias botchat-upload -keyalg RSA -keysize 3072 -validity 10000
```

Convert the keystore to Base64:
- Linux/macOS: `base64 -w 0 botchat-upload.jks`
- PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("botchat-upload.jks"))`

In GitHub repository Settings → Secrets and variables → Actions, create these repository secrets:
- `BOTCHAT_KEYSTORE_BASE64`: the Base64 output
- `BOTCHAT_KEYSTORE_PASSWORD`: keystore password
- `BOTCHAT_KEY_ALIAS`: `botchat-upload` (or the alias you chose)
- `BOTCHAT_KEY_PASSWORD`: key password

After this one-time setup, run the **Build BotChat Studio APK** workflow. Keep a secure offline backup of the keystore. If it is lost, Android updates signed with a replacement key will not install over existing copies.

## Important migration note

The previous CI workflow built debug APKs on fresh GitHub-hosted runners. Those runners may use different automatically generated debug signing keys. A newly configured stable release key cannot be assumed to match an APK already installed on a phone. If Android rejects the first release APK as an update because of a signing-certificate mismatch, back up any needed app data and uninstall the old preview once, then install the first stable release. All later releases signed with this same keystore can update normally.

For production distribution, use a separately managed production signing process and keep the private key secret.
