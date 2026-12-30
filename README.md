# Message Plus Voicenotes

Voice note companion for Verizon Message+ on feature phones.

Hold a hardware button while in a Message+ chat to record a voice note. Release to attach it to the conversation — works with both 1:1 and group chats (up to 20 people).

Built and tested on the **Kyocera E4610 DuraXV LTE** (Android 7.1.1). May work on other devices with Verizon Message+ but is not tested elsewhere.

## How it works

Message Plus Voicenotes runs alongside the stock Message+ app without modifying it. It uses an Android AccessibilityService to detect when you're in a chat and intercept a hardware button press. When you hold the button it records audio; when you release it reads the recipient info from the screen and attaches the recording to the correct conversation.

## Features

- **Hold-to-record**: hold the trigger button to record, release to attach
- **1:1 and group chats**: correctly targets the conversation on screen
- **Multi-number contacts**: reads the actual phone number from the recipient panel
- **Configurable trigger button**: choose any hardware button in the app settings
- **Minimum duration**: 500ms threshold prevents accidental recordings
- **AMR format**: small file size, compatible with all phones

## Requirements

- Android 6.0+ (API 23)
- Verizon Message+ installed
- A hardware button to use as trigger (PTT button by default)

## Installation

1. Download the latest APK from [Releases](../../releases/latest)
2. Install it on your phone
3. Open Message Plus Voicenotes and grant all permissions
4. Enable the accessibility service
5. (Optional) Set your preferred trigger button

## Permissions

| Permission | Why |
|---|---|
| Microphone | Record voice notes |
| Read SMS | Find the correct conversation thread |
| Read Contacts | Look up contact phone numbers |
| Storage | Save recordings to /sdcard/VoiceNotes/ |
| Accessibility | Detect active chat and intercept button press |
| Internet | Check for updates |

## Building

No Gradle needed. The APK is built with raw Android SDK tools:

```
aapt2 → javac → d8 → zip → zipalign → apksigner
```

Tagged releases are built automatically via GitHub Actions.

## License

[CC BY-NC-SA 4.0](LICENSE) — free to use and modify, no commercial use.
