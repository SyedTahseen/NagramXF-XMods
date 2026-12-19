# NagramXF X-Mods

Native patch overlay for **Keeperorowner/NagramXF** integrating **X-Mods** directly inside **N-Settings**:

1. **Add to Folder in All Tabs** — Enables the "Add to Folder" multi-select action across all folder tabs.
2. **Story Counter in Header** — Displays active stories count in the chat list header subtitle.
3. **No Calls Blocker** — Blocks incoming/outgoing private calls and group video chats with optional outgoing allow-list and UI button hiding.
4. **Delay Forward** — Staggers forwarded messages across multiple chats with configurable delay (1–3600s).
5. **Contact Status** — Displays mutual contact status row and detected phone number country on user profiles.
6. **Delete Own Messages by Category** — Searches and deletes own messages filtered by type (All, Media, Voice, Text, Stickers, Video Notes, Files, Videos & GIFs) with optional AyuGram bypass.
7. **User Info Saver** — Persists Telegram user registration month, phone country, and name/photo change dates across cache clears with backup export/import.
8. **Media Transformer** — Long-press Send on videos/audio to send as round video notes (auto-splitting videos >59.95s, optional vignette/plane/watermark overlays & crop framing) or Opus voice notes, including self-destruct mode.

## Auto-Sync Workflow
The `.github/workflows/xmods-release.yml` workflow checks `Keeperorowner/NagramXF` for new official releases every 6 hours, overlays `custom/overlay/` onto the release tag, executes `custom/apply.sh`, builds both `normal` and `plugin` release APKs, and publishes a GitHub Release under `xmods-<tag>`.
