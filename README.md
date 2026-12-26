<p align="center">
  <img src="assets/cover.svg" alt="NXF-Extended" width="100%">
</p>

<p align="center">
  <a href="../../releases/latest"><img src="https://img.shields.io/badge/Download-Latest%20APK-2ea44f?style=for-the-badge&logo=android&logoColor=white" alt="Download the latest APK"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android-3ddc84" alt="Platform: Android">
  <a href="https://github.com/Keeperorowner/NagramXF"><img src="https://img.shields.io/badge/Based%20on-NagramXF-5b5bd6" alt="Based on NagramXF"></a>
  <img src="https://img.shields.io/badge/Type-Unofficial%20client-lightgrey" alt="Unofficial client">
</p>

**NXF-Extended** is NagramXF, an unofficial Telegram app, with a few extra features. Find them in **N-Settings → Extended**.

## ✨ Features

| | Feature | What it does |
|---|---|---|
| 🙈 | **Hide accounts** | Hold the theme button in the side menu for 2 seconds to hide or show your other accounts |
| 🎥 | **Media Transformer** | Hold Send on a video or audio file to send it as a video or voice message, with view once |
| 📵 | **Block calls** | Turn off private and group calls |
| ⏱️ | **Delay Forward** | Forward messages with a pause between them |
| 🧹 | **Delete my messages** | Delete your own messages by type, in private chats too |
| 👤 | **Profile info** | See mutual contacts and phone country, and back up saved profile details |
| 🕵️ | **Spy mode controls** | Choose what gets saved, per chat type, and clear it |
| 🗑️ | **Deleted chats** | Marks deleted chats and warns before you forward to one |
| 🗂️ | **Small extras** | Add to Folder from any tab, classic stories header, names instead of phone numbers |

## 📥 Install

1. Open the [latest release](../../releases/latest).
2. Download an APK. Most phones need **arm64-v8a**. Pick a **plugin** file if you use plugins.
3. Open the file and allow installation when Android asks.

> If Android refuses to update an older copy, it was signed with a different key. Uninstalling it fixes this, but logs you out, so make sure you can receive a login code first.

## ❓ Good to know

- **Hide accounts is not a lock.** Anyone holding your phone can show them again, and hidden accounts still send notifications.
- This app is **not made or endorsed by Telegram**.

## 🙏 Credits

- [NagramXF](https://github.com/Keeperorowner/NagramXF), the app this is built on

<details>
<summary><b>For developers</b></summary>

<br>

This repository holds patches that are applied to NagramXF at build time.

| Workflow | Use |
|---|---|
| `build.yml` | Builds and publishes a release |
| `instant.yml` | Quick test build |

Add these under **Settings → Secrets and variables → Actions**: `TELEGRAM_APP_ID`, `TELEGRAM_APP_HASH`, `KEYSTORE_BASE64`, `KEYSTORE_PASS`, `ALIAS_NAME`, `ALIAS_PASS`.

</details>
