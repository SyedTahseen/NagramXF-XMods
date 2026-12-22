#!/usr/bin/env bash
set -euo pipefail

TARGET_DIR="${1:-.}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OVERLAY_DIR="${SCRIPT_DIR}/overlay"

echo "[xmods] Applying X-Mods overlay to ${TARGET_DIR}..."
cp -rv "${OVERLAY_DIR}/TMessagesProj" "${TARGET_DIR}/"

python3 - "${TARGET_DIR}" "${SCRIPT_DIR}" <<'PYEOF'
import os
import re
import sys
import xml.etree.ElementTree as ET

root = sys.argv[1]
script_dir = sys.argv[2]

# 0. Inject X-Mods strings into strings_naxf.xml (required by TelegramStringsTask,
#    which only includes strings.xml, strings_na.xml, strings_nax.xml, strings_naxf.xml, strings_neko.xml).
old_xmods_xml = os.path.join(root, "TMessagesProj/src/main/res/values/xmods_strings.xml")
if os.path.exists(old_xmods_xml):
    os.remove(old_xmods_xml)
    print("[xmods] Removed standalone xmods_strings.xml")

src_xmods_xml = os.path.join(script_dir, "xmods_strings.xml")
with open(src_xmods_xml, "r", encoding="utf-8") as f:
    xmods_xml_text = f.read()

# Validate source XML
xmods_entries = [line.rstrip() for line in xmods_xml_text.splitlines() if "<string " in line]
if not xmods_entries:
    raise AssertionError("[xmods] No <string> entries found in xmods_strings.xml")

start_marker = "    <!-- X-MODS STRINGS START -->"
end_marker = "    <!-- X-MODS STRINGS END -->"
block = start_marker + "\n" + "\n".join(xmods_entries) + "\n" + end_marker

naxf_path = os.path.join(root, "TMessagesProj/src/main/res/values/strings_naxf.xml")
with open(naxf_path, "r", encoding="utf-8") as f:
    naxf_src = f.read()

pattern = re.compile(
    re.escape(start_marker) + r".*?" + re.escape(end_marker),
    re.DOTALL,
)
if pattern.search(naxf_src):
    naxf_src = pattern.sub(block, naxf_src, count=1)
else:
    if "</resources>" not in naxf_src:
        raise AssertionError("[xmods] Missing </resources> in strings_naxf.xml")
    naxf_src = naxf_src.replace("</resources>", block + "\n</resources>", 1)

with open(naxf_path, "w", encoding="utf-8") as f:
    f.write(naxf_src)

# Validate merged XML and verify no duplicate string names
merged_root = ET.parse(naxf_path).getroot()
seen = set()
dups = []
for el in merged_root.findall("string"):
    nm = el.attrib.get("name", "")
    if nm in seen:
        dups.append(nm)
    seen.add(nm)
if dups:
    raise AssertionError(f"[xmods] Duplicate string names in strings_naxf.xml: {dups}")
print(f"[xmods] Injected {len(xmods_entries)} strings into strings_naxf.xml")


def patch_file(rel_path, operations):
    full_path = os.path.join(root, rel_path)
    with open(full_path, "r", encoding="utf-8") as f:
        src = f.read()

    for desc, mode, anchor, replacement in operations:
        if mode == "once":
            if replacement in src:
                print(f"[xmods] already applied ({rel_path}): {desc}")
                continue
            count = src.count(anchor)
            if count != 1:
                raise AssertionError(
                    f"[xmods] Anchor count={count} (expected 1) in {rel_path} for '{desc}':\n{anchor}"
                )
            src = src.replace(anchor, replacement, 1)
        elif mode == "replace_exact":
            if replacement in src:
                print(f"[xmods] already applied ({rel_path}): {desc}")
                continue
            count = src.count(anchor)
            if count != 1:
                raise AssertionError(
                    f"[xmods] Anchor count={count} (expected 1) in {rel_path} for '{desc}':\n{anchor}"
                )
            src = src.replace(anchor, replacement, 1)
        elif mode == "all":
            if replacement in src and anchor not in src:
                print(f"[xmods] already applied ({rel_path}): {desc}")
                continue
            count = src.count(anchor)
            if count < 1:
                raise AssertionError(
                    f"[xmods] Anchor count={count} (expected >= 1) in {rel_path} for '{desc}':\n{anchor}"
                )
            src = src.replace(anchor, replacement)
        else:
            raise ValueError(f"Unknown mode: {mode}")

    with open(full_path, "w", encoding="utf-8") as f:
        f.write(src)
    print(f"[xmods] Patched {rel_path}")


# 1. NekoSettingsActivity.java — Add X-Mods entry row in N-Settings
patch_file(
    "TMessagesProj/src/main/java/tw/nekomimi/nekogram/settings/NekoSettingsActivity.java",
    [
        (
            "import XModsActivity",
            "once",
            "import tw.nekomimi.nekogram.utils.AlertUtil;",
            "import tw.nekomimi.nekogram.utils.AlertUtil;\nimport tw.nekomimi.nekogram.xmods.XModsActivity;",
        ),
        (
            "add xModsRow field",
            "once",
            "    private int translatorRow;",
            "    private int translatorRow;\n    private int xModsRow;",
        ),
        (
            "register xModsRow in updateRows",
            "once",
            "        translatorRow = addRow();",
            "        translatorRow = addRow();\n        xModsRow = addRow();",
        ),
        (
            "handle xModsRow click",
            "once",
            "        } else if (position == translatorRow) {\n            presentFragment(new NekoTranslatorSettingsActivity());",
            "        } else if (position == translatorRow) {\n            presentFragment(new NekoTranslatorSettingsActivity());\n        } else if (position == xModsRow) {\n            presentFragment(new XModsActivity());",
        ),
        (
            "bind xModsRow view",
            "once",
            "                    } else if (position == translatorRow) {\n                        textCell.setTextAndIcon(getString(R.string.TranslatorSettings), R.drawable.ic_translate, true);",
            "                    } else if (position == translatorRow) {\n                        textCell.setTextAndIcon(getString(R.string.TranslatorSettings), R.drawable.ic_translate, true);\n                    } else if (position == xModsRow) {\n                        textCell.setTextAndIcon(getString(R.string.XMods), R.drawable.baseline_tune_24, true);",
        ),
        (
            "add xModsRow viewType",
            "once",
            "position == translatorRow || position == aboutRow)",
            "position == translatorRow || position == xModsRow || position == aboutRow)",
        ),
    ],
)

# 2. SettingsHelper.java — Register X-Mods deep link + N-Settings global search indexing
patch_file(
    "TMessagesProj/src/main/java/tw/nekomimi/nekogram/helpers/SettingsHelper.java",
    [
        (
            "import X-Mods activities",
            "once",
            "import tw.nekomimi.nekogram.filters.RegexFiltersSettingActivity;",
            "import tw.nekomimi.nekogram.filters.RegexFiltersSettingActivity;\n"
            "import tw.nekomimi.nekogram.xmods.XModsActivity;\n"
            "import tw.nekomimi.nekogram.xmods.XModsDeletedDialogsActivity;\n"
            "import tw.nekomimi.nekogram.xmods.XModsMediaTransformerActivity;\n"
            "import tw.nekomimi.nekogram.xmods.XModsSpyModeActivity;\n"
            "import tw.nekomimi.nekogram.xmods.XModsUserInfoActivity;",
        ),
        (
            "deep links for xmods",
            "once",
            "                case \"translator\":",
            "                case \"xmods\":\n"
            "                case \"x\":\n"
            "                    fragment = nekox_fragment = new XModsActivity();\n"
            "                    break;\n"
            "                case \"xmods_userinfo\":\n"
            "                    fragment = nekox_fragment = new XModsUserInfoActivity();\n"
            "                    break;\n"
            "                case \"xmods_mt\":\n"
            "                    fragment = nekox_fragment = new XModsMediaTransformerActivity();\n"
            "                    break;\n"
            "                case \"xmods_spy\":\n"
            "                    fragment = nekox_fragment = new XModsSpyModeActivity();\n"
            "                    break;\n"
            "                case \"xmods_deleted\":\n"
            "                    fragment = nekox_fragment = new XModsDeletedDialogsActivity();\n"
            "                    break;\n"
            "                case \"translator\":",
        ),
        (
            "add XMods pages to search array",
            "once",
            "                new NekoTranslatorSettingsActivity(),\n"
            "                // 子设置页：入口行已在父页面可搜，这里只补充索引其内部选项。\n"
            "                new GhostModeActivity(),\n"
            "                new MainTabsCustomizeActivity(),\n"
            "                new RegexFiltersSettingActivity(),\n"
            "        };\n"
            "        final int topPageCount = 7;",
            "                new NekoTranslatorSettingsActivity(),\n"
            "                new XModsActivity(),\n"
            "                // 子设置页：入口行已在父页面可搜，这里只补充索引其内部选项。\n"
            "                new GhostModeActivity(),\n"
            "                new MainTabsCustomizeActivity(),\n"
            "                new RegexFiltersSettingActivity(),\n"
            "                new XModsUserInfoActivity(),\n"
            "                new XModsMediaTransformerActivity(),\n"
            "                new XModsSpyModeActivity(),\n"
            "                new XModsDeletedDialogsActivity(),\n"
            "        };\n"
            "        final int topPageCount = 8;",
        ),
    ],
)

# 3. DialogsActivity.java — Feature 1 (Add to Folder All Tabs) & Feature 2 (Story Counter Header)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java",
    [
        (
            "import XModsConfig, XStoryCounterHelper, and XDeletedDialogsHelper",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XDeletedDialogsHelper;\n"
            "import tw.nekomimi.nekogram.xmods.XModsConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XStoryCounterHelper;",
        ),
        (
            "Feature 1: addToFolderItem in all tabs",
            "once",
            "        if (addToFolderItem != null) {\n"
            "            if (folderId == 1 || filterTabsView != null && getFilterTabsVisibilityFactor(false) > 0.5f && filterTabsView.currentTabIsDefault() && !FiltersListBottomSheet.getCanAddDialogFilters(this, selectedDialogs).isEmpty()) {",
            "        if (addToFolderItem != null) {\n"
            "            if (folderId == 1 || filterTabsView != null && getFilterTabsVisibilityFactor(false) > 0.5f && (filterTabsView.currentTabIsDefault() || XModsConfig.addToFolderAllTabs.Bool()) && !FiltersListBottomSheet.getCanAddDialogFilters(this, selectedDialogs).isEmpty()) {",
        ),
        (
            "Feature 2: story counter on createView status init",
            "once",
            "                updateStatus(UserConfig.getInstance(currentAccount).getCurrentUser(), false);",
            "                updateStatus(UserConfig.getInstance(currentAccount).getCurrentUser(), false);\n"
            "                XStoryCounterHelper.updateActionBarSubtitle(actionBar, currentAccount, onlySelect, folderId, communityId);",
        ),
        (
            "Feature 2: story counter at end of updateStatus",
            "once",
            "            SimpleTextView textView = actionBar.getTitleTextView();\n"
            "            ((SelectAnimatedEmojiDialog) selectAnimatedEmojiDialog.getContentView()).setScrimDrawable(textView != null && textView.getRightDrawable() == statusDrawable ? statusDrawable : null, textView);\n"
            "        }\n"
            "    }",
            "            SimpleTextView textView = actionBar.getTitleTextView();\n"
            "            ((SelectAnimatedEmojiDialog) selectAnimatedEmojiDialog.getContentView()).setScrimDrawable(textView != null && textView.getRightDrawable() == statusDrawable ? statusDrawable : null, textView);\n"
            "        }\n"
            "        XStoryCounterHelper.updateActionBarSubtitle(actionBar, currentAccount, onlySelect, folderId, communityId);\n"
            "    }",
        ),
        (
            "Feature 2: story counter onResume",
            "once",
            "    public void onResume() {\n"
            "        super.onResume();\n"
            "        updateHomeDrawerAvailability();",
            "    public void onResume() {\n"
            "        super.onResume();\n"
            "        if (dialogStoriesCell != null) {\n"
            "            dialogStoriesCell.setMenuItemsOffset((isArchive() || useHomeDrawer()) ? dp(68) : dpf2(16.66f));\n"
            "            if (dialogStoriesCellVisible) {\n"
            "                dialogStoriesCell.updateItems(false, true);\n"
            "            }\n"
            "        }\n"
            "        XStoryCounterHelper.updateActionBarSubtitle(actionBar, currentAccount, onlySelect, folderId, communityId);\n"
            "        updateHomeDrawerAvailability();",
        ),
        (
            "Feature 2: offset story avatars when home drawer is enabled",
            "once",
            "        dialogStoriesCell.setMenuItemsOffset(isArchive() ? dp(68) : dpf2(16.66f));",
            "        dialogStoriesCell.setMenuItemsOffset((isArchive() || useHomeDrawer()) ? dp(68) : dpf2(16.66f));",
        ),
        (
            "Feature 2: story counter on storiesUpdated",
            "once",
            "        } else if (id == NotificationCenter.storiesUpdated) {\n"
            "            updateStoriesVisibility(wasDrawn);\n"
            "            updateVisibleRows(0);",
            "        } else if (id == NotificationCenter.storiesUpdated) {\n"
            "            updateStoriesVisibility(wasDrawn);\n"
            "            updateVisibleRows(0);\n"
            "            XStoryCounterHelper.updateActionBarSubtitle(actionBar, currentAccount, onlySelect, folderId, communityId);",
        ),
        (
            "Feature 10: hide deleted dialogs in forward list",
            "once",
            "        } else if (dialogsType == DIALOGS_TYPE_FORWARD) {\n"
            "            return messagesController.dialogsForward;",
            "        } else if (dialogsType == DIALOGS_TYPE_FORWARD) {\n"
            "            return XDeletedDialogsHelper.filterIfNeeded(currentAccount, messagesController.dialogsForward, true);",
        ),
        (
            "Feature 10: hide deleted dialogs in forward folder tabs",
            "once",
            "                if (initialDialogsType == DIALOGS_TYPE_FORWARD) {\n"
            "                    return dialogFilter.dialogsForward;\n"
            "                }",
            "                if (initialDialogsType == DIALOGS_TYPE_FORWARD) {\n"
            "                    return XDeletedDialogsHelper.filterIfNeeded(currentAccount, dialogFilter.dialogsForward, true);\n"
            "                }",
        ),
        (
            "Feature 10: confirm before multi-select forwarding to deleted dialog",
            "once",
            "                if (!selectedDialogs.contains(dialogId) && !checkCanWrite(dialogId)) {\n"
            "                    return;\n"
            "                }\n"
            "                boolean checked = addOrRemoveSelectedDialog(dialogId, view);",
            "                if (!selectedDialogs.contains(dialogId) && !checkCanWrite(dialogId)) {\n"
            "                    return;\n"
            "                }\n"
            "                if (!selectedDialogs.contains(dialogId) && initialDialogsType == DIALOGS_TYPE_FORWARD && XDeletedDialogsHelper.shouldConfirmForward(currentAccount, dialogId)) {\n"
            "                    final long fDialogId = dialogId;\n"
            "                    final View fView = view;\n"
            "                    final RecyclerListView.Adapter fAdapter = adapter;\n"
            "                    XDeletedDialogsHelper.showConfirmForwardDialog(DialogsActivity.this, () -> {\n"
            "                        XDeletedDialogsHelper.markForwardConfirmed(fDialogId);\n"
            "                        boolean checked2 = addOrRemoveSelectedDialog(fDialogId, fView);\n"
            "                        if (searchViewPager != null && fAdapter == searchViewPager.dialogsSearchAdapter) {\n"
            "                            actionBar.closeSearchField();\n"
            "                            findAndUpdateCheckBox(fDialogId, checked2);\n"
            "                        }\n"
            "                        updateSelectedCount();\n"
            "                    });\n"
            "                    return;\n"
            "                }\n"
            "                boolean checked = addOrRemoveSelectedDialog(dialogId, view);",
        ),
        (
            "Feature 10: confirm before single-select forwarding to deleted dialog",
            "once",
            "    public void didSelectResult(final long dialogId, long topicId, boolean useAlert, final boolean param, TopicsFragment topicsFragment) {\n"
            "        if (!checkCanWrite(dialogId)) {\n"
            "            return;\n"
            "        }",
            "    public void didSelectResult(final long dialogId, long topicId, boolean useAlert, final boolean param, TopicsFragment topicsFragment) {\n"
            "        if (!checkCanWrite(dialogId)) {\n"
            "            return;\n"
            "        }\n"
            "        if (initialDialogsType == DIALOGS_TYPE_FORWARD && XDeletedDialogsHelper.shouldConfirmForward(currentAccount, dialogId)) {\n"
            "            XDeletedDialogsHelper.showConfirmForwardDialog(this, () -> {\n"
            "                XDeletedDialogsHelper.markForwardConfirmed(dialogId);\n"
            "                didSelectResult(dialogId, topicId, useAlert, param, topicsFragment);\n"
            "            });\n"
            "            return;\n"
            "        }",
        ),
    ],
)

# 4. VoIPHelper.java — Feature 3 (No Calls UI start blockers)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/Components/voip/VoIPHelper.java",
    [
        (
            "import XNoCallsHelper",
            "once",
            "import org.telegram.ui.LaunchActivity;",
            "import org.telegram.ui.LaunchActivity;\nimport tw.nekomimi.nekogram.xmods.XNoCallsHelper;",
        ),
        (
            "block private startCall",
            "once",
            "    public static void startCall(TLRPC.User user, boolean videoCall, boolean canVideoCall, final Activity activity, TLRPC.UserFull userFull, AccountInstance accountInstance, boolean confirmed) {",
            "    public static void startCall(TLRPC.User user, boolean videoCall, boolean canVideoCall, final Activity activity, TLRPC.UserFull userFull, AccountInstance accountInstance, boolean confirmed) {\n"
            "        if (XNoCallsHelper.shouldBlockOutgoingPrivateCall(activity)) {\n"
            "            return;\n"
            "        }",
        ),
        (
            "block group startCall",
            "once",
            "\tpublic static void startCall(TLRPC.Chat chat, TLRPC.InputPeer peer, String hash, boolean createCall, Boolean checkJoiner, Activity activity, BaseFragment fragment, AccountInstance accountInstance) {\n\t\tif (activity == null) {",
            "\tpublic static void startCall(TLRPC.Chat chat, TLRPC.InputPeer peer, String hash, boolean createCall, Boolean checkJoiner, Activity activity, BaseFragment fragment, AccountInstance accountInstance) {\n"
            "\t\tif (activity == null || XNoCallsHelper.shouldBlockGroupCall(activity)) {",
        ),
        (
            "block showGroupCallAlert",
            "once",
            "    public static void showGroupCallAlert(BaseFragment fragment, TLRPC.Chat currentChat, TLRPC.InputPeer peer, boolean recreate, AccountInstance accountInstance) {\n        if (fragment == null || fragment.getParentActivity() == null) {",
            "    public static void showGroupCallAlert(BaseFragment fragment, TLRPC.Chat currentChat, TLRPC.InputPeer peer, boolean recreate, AccountInstance accountInstance) {\n"
            "        if (fragment == null || fragment.getParentActivity() == null || XNoCallsHelper.shouldBlockGroupCall(fragment.getParentActivity())) {",
        ),
    ],
)

# 5. ConnectionsManager.java — Feature 3 (No Calls RPC cancel & response call-flag strip)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/tgnet/ConnectionsManager.java",
    [
        (
            "import XNoCallsHelper",
            "once",
            "import xyz.nextalone.nagram.NaConfig;",
            "import tw.nekomimi.nekogram.xmods.XNoCallsHelper;\nimport xyz.nextalone.nagram.NaConfig;",
        ),
        (
            "cancel blocked call RPCs",
            "once",
            "        if (hookedRequest == null) {\n"
            "            FileLog.d(\"Plugin system cancelled request \" + requestName);\n"
            "            return;\n"
            "        }\n"
            "        requestObject = hookedRequest;",
            "        if (hookedRequest == null) {\n"
            "            FileLog.d(\"Plugin system cancelled request \" + requestName);\n"
            "            return;\n"
            "        }\n"
            "        requestObject = hookedRequest;\n"
            "        if (XNoCallsHelper.shouldCancelRequest(requestObject)) {\n"
            "            return;\n"
            "        }",
        ),
        (
            "strip call flags from RPC responses",
            "once",
            "                    PluginsHooks.PostRequestResult hookResult = PluginsController.getInstance().executePostRequestHook(requestName, currentAccount, resp, error);",
            "                    if (error == null && resp != null) {\n"
            "                        XNoCallsHelper.sanitizeResponse(resp);\n"
            "                    }\n"
            "                    PluginsHooks.PostRequestResult hookResult = PluginsController.getInstance().executePostRequestHook(requestName, currentAccount, resp, error);",
        ),
    ],
)

# 6. MessagesController.java — Feature 3 (No Calls updates & full info) + Feature 7 (User Info Saver)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java",
    [
        (
            "import XNoCallsHelper and XUserInfoSaver",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XNoCallsHelper;\n"
            "import tw.nekomimi.nekogram.xmods.XUserInfoSaver;",
        ),
        (
            "Feature 7: savePeerSettings",
            "once",
            "    private void savePeerSettings(long dialogId, TLRPC.PeerSettings settings, boolean update) {\n"
            "        if (settings == null) {\n"
            "            return;\n"
            "        }",
            "    private void savePeerSettings(long dialogId, TLRPC.PeerSettings settings, boolean update) {\n"
            "        if (settings == null) {\n"
            "            return;\n"
            "        }\n"
            "        settings = XUserInfoSaver.onSavePeerSettings(dialogId, settings);",
        ),
        (
            "Feature 7: getPeerSettings",
            "once",
            "    public TLRPC.PeerSettings getPeerSettings(long dialogId) {\n"
            "        TLRPC.UserFull userFull = getUserFull(dialogId);\n"
            "        if (userFull != null && userFull.settings != null) {\n"
            "            return userFull.settings;\n"
            "        }\n"
            "        return userPeerSettings.get(dialogId);\n"
            "    }",
            "    public TLRPC.PeerSettings getPeerSettings(long dialogId) {\n"
            "        TLRPC.UserFull userFull = getUserFull(dialogId);\n"
            "        if (userFull != null && userFull.settings != null) {\n"
            "            return XUserInfoSaver.onGetPeerSettings(dialogId, userFull.settings);\n"
            "        }\n"
            "        return XUserInfoSaver.onGetPeerSettings(dialogId, userPeerSettings.get(dialogId));\n"
            "    }",
        ),
        (
            "Feature 3: sanitize loadFullChat response",
            "once",
            "                TLRPC.TL_messages_chatFull res = (TLRPC.TL_messages_chatFull) response;\n"
            "                getMessagesStorage().putUsersAndChats(res.users, res.chats, true, true);",
            "                TLRPC.TL_messages_chatFull res = (TLRPC.TL_messages_chatFull) response;\n"
            "                XNoCallsHelper.sanitizeResponse(res);\n"
            "                getMessagesStorage().putUsersAndChats(res.users, res.chats, true, true);",
        ),
        (
            "Feature 3: sanitize loadFullUser response",
            "once",
            "                TLRPC.TL_users_userFull res = (TLRPC.TL_users_userFull) response;\n"
            "                TLRPC.UserFull userFull = res.full_user;",
            "                TLRPC.TL_users_userFull res = (TLRPC.TL_users_userFull) response;\n"
            "                XNoCallsHelper.sanitizeResponse(res);\n"
            "                TLRPC.UserFull userFull = res.full_user;",
        ),
        (
            "Feature 3: drop TL_updatePhoneCallSignalingData",
            "once",
            "            } else if (baseUpdate instanceof TL_update.TL_updatePhoneCallSignalingData) {",
            "            } else if (baseUpdate instanceof TL_update.TL_updatePhoneCallSignalingData) {\n"
            "                if (XNoCallsHelper.shouldDropUpdate(baseUpdate)) {\n"
            "                    continue;\n"
            "                }",
        ),
        (
            "Feature 3: drop TL_updateGroupCallParticipants",
            "once",
            "                    } else if (baseUpdate instanceof TL_update.TL_updateGroupCallParticipants) {",
            "                    } else if (baseUpdate instanceof TL_update.TL_updateGroupCallParticipants) {\n"
            "                        if (XNoCallsHelper.shouldDropUpdate(baseUpdate)) {\n"
            "                            continue;\n"
            "                        }",
        ),
        (
            "Feature 3: drop TL_updateGroupCall",
            "once",
            "                    } else if (baseUpdate instanceof TL_update.TL_updateGroupCall) {",
            "                    } else if (baseUpdate instanceof TL_update.TL_updateGroupCall) {\n"
            "                        if (XNoCallsHelper.shouldDropUpdate(baseUpdate)) {\n"
            "                            continue;\n"
            "                        }",
        ),
        (
            "Feature 3: drop TL_updatePhoneCall",
            "once",
            "                    } else if (baseUpdate instanceof TL_update.TL_updatePhoneCall) {",
            "                    } else if (baseUpdate instanceof TL_update.TL_updatePhoneCall) {\n"
            "                        if (XNoCallsHelper.shouldDropUpdate(baseUpdate)) {\n"
            "                            continue;\n"
            "                        }",
        ),
    ],
)

# 7. ProfileActivity.java — Feature 3 (hide call buttons) & Feature 5 (Contact Status)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/ProfileActivity.java",
    [
        (
            "import XContactStatusHelper, XModsConfig, XNoCallsHelper",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XContactStatusHelper;\n"
            "import tw.nekomimi.nekogram.xmods.XModsConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XNoCallsHelper;",
        ),
        (
            "add xMutualRow field",
            "once",
            "    private int phoneRow;",
            "    private int phoneRow;\n    private int xMutualRow;",
        ),
        (
            "init xMutualRow in updateRowsIds",
            "once",
            "        phoneRow = -1;",
            "        phoneRow = -1;\n        xMutualRow = -1;",
        ),
        (
            "allocate xMutualRow after phoneRow",
            "once",
            "                if (!isBot && (hasPhone || !hasInfo) && !hideNumber) {\n"
            "                    phoneRow = rowCount++;\n"
            "                }",
            "                if (!isBot && (hasPhone || !hasInfo) && !hideNumber) {\n"
            "                    phoneRow = rowCount++;\n"
            "                }\n"
            "                if (XModsConfig.contactStatusMutual.Bool() && !isBot && !myProfile && user != null && user.mutual_contact) {\n"
            "                    xMutualRow = rowCount++;\n"
            "                }",
        ),
        (
            "hide private call buttons in profile action bar",
            "once",
            "                if (userInfo != null && userInfo.phone_calls_available) {\n"
            "                    callItemVisible = true;\n"
            "                    videoCallItemVisible = userInfo.video_calls_available;\n"
            "                }",
            "                if (userInfo != null && userInfo.phone_calls_available && !XNoCallsHelper.hidePrivateCallIcons()) {\n"
            "                    callItemVisible = true;\n"
            "                    videoCallItemVisible = userInfo.video_calls_available;\n"
            "                }",
        ),
        (
            "hide private call buttons in phoneRow item options",
            "once",
            "            if (position == phoneRow) {\n"
            "                if (userInfo != null && userInfo.phone_calls_available) {",
            "            if (position == phoneRow) {\n"
            "                if (userInfo != null && userInfo.phone_calls_available && !XNoCallsHelper.hidePrivateCallIcons()) {",
        ),
        (
            "hide channel/supergroup voice chat menu items",
            "once",
            "                    if (ChatObject.canManageCalls(chat) && chatInfo.call == null) {\n"
            "                        otherItem.addSubItem(call_item, R.drawable.msg_voicechat, chat.megagroup && !chat.gigagroup ? LocaleController.getString(R.string.StartVoipChat) : LocaleController.getString(R.string.StartVoipChannel));",
            "                    if (ChatObject.canManageCalls(chat) && chatInfo.call == null && !XNoCallsHelper.hideGroupCallIcons()) {\n"
            "                        otherItem.addSubItem(call_item, R.drawable.msg_voicechat, chat.megagroup && !chat.gigagroup ? LocaleController.getString(R.string.StartVoipChat) : LocaleController.getString(R.string.StartVoipChannel));",
        ),
        (
            "hide ongoing channel/group voice chat icon",
            "all",
            "                    ChatObject.Call call = getMessagesController().getGroupCall(chatId, false);\n"
            "                    callItemVisible = call != null;\n"
            "                    voiceChatAction = call != null || voiceChatAction;",
            "                    ChatObject.Call call = getMessagesController().getGroupCall(chatId, false);\n"
            "                    callItemVisible = call != null && !XNoCallsHelper.hideGroupCallIcons();\n"
            "                    voiceChatAction = callItemVisible || voiceChatAction;",
        ),
        (
            "hide basic group voice chat menu items",
            "once",
            "                if (chatInfo != null) {\n"
            "                    if (ChatObject.canManageCalls(chat) && chatInfo.call == null) {\n"
            "                        otherItem.addSubItem(call_item, R.drawable.msg_voicechat, LocaleController.getString(R.string.StartVoipChat));\n"
            "                        hasVoiceChatItem = true;\n"
            "                        voiceChatAction = true;\n"
            "                    }",
            "                if (chatInfo != null) {\n"
            "                    if (ChatObject.canManageCalls(chat) && chatInfo.call == null && !XNoCallsHelper.hideGroupCallIcons()) {\n"
            "                        otherItem.addSubItem(call_item, R.drawable.msg_voicechat, LocaleController.getString(R.string.StartVoipChat));\n"
            "                        hasVoiceChatItem = true;\n"
            "                        voiceChatAction = true;\n"
            "                    }",
        ),
        (
            "Feature 5: phone country label + bind xMutualRow",
            "once",
            "                        isFragmentPhoneNumber = phoneNumber != null && phoneNumber.matches(\"888\\\\d{8}\");\n"
            "                        detailCell.setTextAndValue(text, LocaleController.getString(isFragmentPhoneNumber ? R.string.AnonymousNumber : R.string.PhoneMobile), infoEndRow > phoneRow);",
            "                        isFragmentPhoneNumber = phoneNumber != null && phoneNumber.matches(\"888\\\\d{8}\");\n"
            "                        String phoneSub = LocaleController.getString(isFragmentPhoneNumber ? R.string.AnonymousNumber : R.string.PhoneMobile);\n"
            "                        if (!isFragmentPhoneNumber && XModsConfig.contactStatusCountry.Bool() && phoneNumber != null) {\n"
            "                            String detectedCountry = XContactStatusHelper.getCountryFromPhone(phoneNumber);\n"
            "                            if (detectedCountry != null) {\n"
            "                                phoneSub = detectedCountry;\n"
            "                            }\n"
            "                        }\n"
            "                        detailCell.setTextAndValue(text, phoneSub, infoEndRow > phoneRow);\n"
            "                    } else if (position == xMutualRow) {\n"
            "                        detailCell.setTextAndValue(LocaleController.getString(R.string.XModsMutualValue), LocaleController.getString(R.string.XModsMutualLabel), infoEndRow > xMutualRow);",
        ),
        (
            "include xMutualRow in VIEW_TYPE_TEXT_DETAIL",
            "once",
            "} else if (position == phoneRow || position == locationRow || position == numberRow || position == birthdayRow || position == restrictionReasonRow || position == idDcRow) {",
            "} else if (position == phoneRow || position == xMutualRow || position == locationRow || position == numberRow || position == birthdayRow || position == restrictionReasonRow || position == idDcRow) {",
        ),
        (
            "include xMutualRow in SparseIntArray row tracking",
            "once",
            "            put(++pointer, phoneRow, sparseIntArray);",
            "            put(++pointer, phoneRow, sparseIntArray);\n"
            "            put(++pointer, xMutualRow, sparseIntArray);",
        ),
    ],
)

# 8. ChatActivity.java — Feature 3 (hide call icons), Feature 4 (Delay Forward), Feature 6 (Delete Own Messages)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java",
    [
        (
            "import X-Mods helpers",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XDelayForwardHelper;\n"
            "import tw.nekomimi.nekogram.xmods.XModsConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XMsgsDeleterHelper;\n"
            "import tw.nekomimi.nekogram.xmods.XNoCallsHelper;",
        ),
        (
            "define nkheaderbtn_xmods_deleter",
            "once",
            "    private final static int nkheaderbtn_zibi = 2004;",
            "    private final static int nkheaderbtn_zibi = 2004;\n    private final static int nkheaderbtn_xmods_deleter = 2099;",
        ),
        (
            "Feature 3: hide private call icon and submenu in ChatActivity",
            "all",
            "if (userFull != null && userFull.phone_calls_available) {",
            "if (userFull != null && userFull.phone_calls_available && !XNoCallsHelper.hidePrivateCallIcons()) {",
        ),
        (
            "Feature 5: prefer user name in chat header over phone number",
            "once",
            "                if (!TextUtils.isEmpty(currentUser.phone)) {\n"
            "                    avatarContainer.setTitle(PhoneFormat.getInstance().format(\"+\" + currentUser.phone), currentUser.scam, currentUser.fake, spam, currentUser.verified, premium, emojiStatus, animated);\n"
            "                } else {\n"
            "                    avatarContainer.setTitle(AndroidUtilities.removeRTL(AndroidUtilities.removeDiacritics(UserObject.getUserName(currentUser))), currentUser.scam, currentUser.fake, spam, currentUser.verified, premium, emojiStatus, animated);\n"
            "                }",
            "                if (!TextUtils.isEmpty(currentUser.phone) && (!XModsConfig.alwaysShowNameInChat.Bool() && !UserObject.isContact(currentUser) && TextUtils.isEmpty(UserObject.getUserName(currentUser)))) {\n"
            "                    avatarContainer.setTitle(PhoneFormat.getInstance().format(\"+\" + currentUser.phone), currentUser.scam, currentUser.fake, spam, currentUser.verified, premium, emojiStatus, animated);\n"
            "                } else {\n"
            "                    avatarContainer.setTitle(AndroidUtilities.removeRTL(AndroidUtilities.removeDiacritics(UserObject.getUserName(currentUser))), currentUser.scam, currentUser.fake, spam, currentUser.verified, premium, emojiStatus, animated);\n"
            "                }",
        ),
        (
            "Feature 6: add Delete Own Messages header subitem",
            "once",
            "                if (NaConfig.INSTANCE.getChatMenuItemDeleteOwnMessages().Bool() && (ChatObject.isMegagroup(currentChat) || currentChat != null && !ChatObject.isChannel(currentChat))) {\n"
            "                    headerItem.lazilyAddSubItem(nkheaderbtn_zibi, R.drawable.msg_delete, LocaleController.getString(R.string.DeleteAllFromSelf));\n"
            "                }",
            "                if (NaConfig.INSTANCE.getChatMenuItemDeleteOwnMessages().Bool() && (ChatObject.isMegagroup(currentChat) || currentChat != null && !ChatObject.isChannel(currentChat))) {\n"
            "                    headerItem.lazilyAddSubItem(nkheaderbtn_zibi, R.drawable.msg_delete, LocaleController.getString(R.string.DeleteAllFromSelf));\n"
            "                }\n"
            "                if (XModsConfig.msgsDeleterEnabled.Bool() && (currentUser != null || ChatObject.isMegagroup(currentChat) || (currentChat != null && !ChatObject.isChannel(currentChat)))) {\n"
            "                    headerItem.lazilyAddSubItem(nkheaderbtn_xmods_deleter, R.drawable.msg_delete, LocaleController.getString(R.string.XModsDeleteOwnMsgs));\n"
            "                }",
        ),
        (
            "Feature 6: handle Delete Own Messages click",
            "once",
            "        } else if (id == nkheaderbtn_zibi) {\n"
            "            getMessageHelper().createDeleteHistoryAlert(ChatActivity.this, currentChat, forumTopic, mergeDialogId, themeDelegate);",
            "        } else if (id == nkheaderbtn_zibi) {\n"
            "            getMessageHelper().createDeleteHistoryAlert(ChatActivity.this, currentChat, forumTopic, mergeDialogId, themeDelegate);\n"
            "        } else if (id == nkheaderbtn_xmods_deleter) {\n"
            "            XMsgsDeleterHelper.showCategoryDialog(ChatActivity.this, currentAccount, dialog_id, mergeDialogId, 0);",
        ),
        (
            "Feature 4: add Delay Forward to message context menu",
            "once",
            "                    if (!GroupedIconsView.useGroupedIcons() || allowEdit) {\n"
            "                        items.add(LocaleController.getString(R.string.Forward));\n"
            "                        options.add(OPTION_FORWARD);\n"
            "                        icons.add(NaConfig.INSTANCE.getShowNoQuoteForward().Bool() ? R.drawable.msg_forward : R.drawable.msg_forward_noquote);\n"
            "                    }",
            "                    if (!GroupedIconsView.useGroupedIcons() || allowEdit) {\n"
            "                        items.add(LocaleController.getString(R.string.Forward));\n"
            "                        options.add(OPTION_FORWARD);\n"
            "                        icons.add(NaConfig.INSTANCE.getShowNoQuoteForward().Bool() ? R.drawable.msg_forward : R.drawable.msg_forward_noquote);\n"
            "                    }\n"
            "                    if (XModsConfig.delayForwardEnabled.Bool()) {\n"
            "                        items.add(LocaleController.formatString(R.string.XModsDelayForwardTitle, XModsConfig.getDelayForwardSeconds()));\n"
            "                        options.add(XDelayForwardHelper.OPTION_DELAY_FORWARD);\n"
            "                        icons.add(R.drawable.msg_calendar2);\n"
            "                    }",
        ),
        (
            "Feature 4: handle OPTION_DELAY_FORWARD selection",
            "once",
            "            case OPTION_FORWARD: {",
            "            case XDelayForwardHelper.OPTION_DELAY_FORWARD:\n"
            "            case OPTION_FORWARD: {\n"
            "                if (option == XDelayForwardHelper.OPTION_DELAY_FORWARD) {\n"
            "                    XDelayForwardHelper.markPending(this);\n"
            "                } else {\n"
            "                    XDelayForwardHelper.clearPending(this);\n"
            "                }",
        ),
        (
            "Feature 4: execute staggered delay forward in didSelectDialogs",
            "once",
            "        if (!fragment.isQuote && (dids.size() > 1 || dids.get(0).dialogId == getUserConfig().getClientUserId() || message != null || scheduleDate != 0 || !notify)) {",
            "        if (!fragment.isQuote && XDelayForwardHelper.consumePending(this)) {\n"
            "            if (fragment.resetDelegate) {\n"
            "                fragment.setDelegate(null);\n"
            "            }\n"
            "            if (forwardingMessage != null) {\n"
            "                forwardingMessage = null;\n"
            "                forwardingMessageGroup = null;\n"
            "            } else {\n"
            "                for (int a = 1; a >= 0; a--) {\n"
            "                    selectedMessagesCanCopyIds[a].clear();\n"
            "                    selectedMessagesCanStarIds[a].clear();\n"
            "                    selectedMessagesIds[a].clear();\n"
            "                }\n"
            "                hideActionMode();\n"
            "                updatePinnedMessageView(true);\n"
            "                updateVisibleRows();\n"
            "            }\n"
            "            messagePreviewParams = null;\n"
            "            hideFieldPanel(false);\n"
            "            fragment.finishFragment();\n"
            "            XDelayForwardHelper.scheduleForward(\n"
            "                    this, currentAccount, fmessages, dids, message,\n"
            "                    noForwardQuote, noForwardCaption, notify,\n"
            "                    scheduleDate, scheduleRepeatPeriod, getSendMonoForumPeerId(), getMessageChatSendParams()\n"
            "            );\n"
            "            return true;\n"
            "        }\n\n"
            "        if (!fragment.isQuote && (dids.size() > 1 || dids.get(0).dialogId == getUserConfig().getClientUserId() || message != null || scheduleDate != 0 || !notify)) {",
        ),
    ],
)

# 9. MediaController.java — Feature 8 (expose JNI Opus recording wrappers for audio-to-voice conversion)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/messenger/MediaController.java",
    [
        (
            "expose public xStartRecord/xWriteFrame/xStopRecord wrappers",
            "once",
            "    private native int startRecord(String path, int sampleRate);\n\n"
            "    private native int writeFrame(ByteBuffer frame, int len);\n\n"
            "    private native void stopRecord();",
            "    private native int startRecord(String path, int sampleRate);\n\n"
            "    private native int writeFrame(ByteBuffer frame, int len);\n\n"
            "    private native void stopRecord();\n"
            "    public int xStartRecord(String path, int sampleRate) { return startRecord(path, sampleRate); }\n"
            "    public int xWriteFrame(ByteBuffer frame, int len) { return writeFrame(frame, len); }\n"
            "    public void xStopRecord() { stopRecord(); }",
        ),
    ],
)

# 10. PhotoViewer.java — Feature 8 (Send as round / self-destructing round in video editor)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/PhotoViewer.java",
    [
        (
            "import XMediaTransformer",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\nimport tw.nekomimi.nekogram.xmods.XMediaTransformer;",
        ),
        (
            "add PhotoViewer round video options on hold Send",
            "once",
            "            if (options.getItemsCount() == 0) return false;\n\n"
            "            options.setGravity(Gravity.RIGHT).show();",
            "            XMediaTransformer.addPhotoViewerOptions(options, isCurrentVideo);\n"
            "            if (options.getItemsCount() == 0) return false;\n\n"
            "            options.setGravity(Gravity.RIGHT).show();",
        ),
        (
            "intercept sendPressed and expose xTriggerSend",
            "once",
            "            doneButtonPressed = true;\n"
            "            if (videoEditedInfo != null) {",
            "            if (!replace && XMediaTransformer.handlePhotoViewerSend(this, imagesArrLocals, currentIndex, videoEditedInfo, parentChatActivity, currentAccount, notify, scheduleDate, scheduleRepeatPeriod)) {\n"
            "                doneButtonPressed = false;\n"
            "                if (closePhotoAfterSelect) {\n"
            "                    closePhoto(false, false);\n"
            "                }\n"
            "                return;\n"
            "            }\n"
            "            doneButtonPressed = true;\n"
            "            if (videoEditedInfo != null) {",
        ),
        (
            "add xTriggerSend helper method",
            "once",
            "    private boolean canUseViewerForward(MessageObject messageObject, boolean noforwards) {",
            "    public void xTriggerSend() {\n"
            "        sendPressed(!AyuGhostController.getInstance(UserConfig.selectedAccount).isSendWithoutSound(), 0, 0);\n"
            "    }\n\n"
            "    private boolean canUseViewerForward(MessageObject messageObject, boolean noforwards) {",
        ),
    ],
)

# 11. ChatAttachAlert.java — Feature 8 (Send as round / voice / self-destruct in attachment preview menu)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/Components/ChatAttachAlert.java",
    [
        (
            "import XMediaTransformer",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\nimport tw.nekomimi.nekogram.xmods.XMediaTransformer;",
        ),
        (
            "populate ChatAttachAlert Send hold menu",
            "once",
            "            options.setupSelectors();\n"
            "            messageSendPreview.setItemOptions(options);",
            "            XMediaTransformer.populateAttachAlertOptions(\n"
            "                    this, chatActivity, currentAccount, dialogId, options,\n"
            "                    messageSendPreview, currentAttachLayout, photoLayout, photoPreviewLayout,\n"
            "                    audioLayout, documentLayout, messageObjects, writeButton,\n"
            "                    commentTextView, effectId, isCaptionAbove()\n"
            "            );\n"
            "            options.setupSelectors();\n"
            "            messageSendPreview.setItemOptions(options);",
        ),
    ],
)

# 12. SendMessagesHelper.java — Feature 8 (ensure self-destruct / round flags preserved)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/messenger/SendMessagesHelper.java",
    [
        (
            "import XMediaTransformer",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\nimport tw.nekomimi.nekogram.xmods.XMediaTransformer;",
        ),
        (
            "hook sendMessage(SendMessageParams)",
            "once",
            "        sendMessageParams = PluginsController.getInstance().executeSendMessageHook(currentAccount, sendMessageParams);\n"
            "        if (sendMessageParams == null) {\n"
            "            return;\n"
            "        }",
            "        sendMessageParams = PluginsController.getInstance().executeSendMessageHook(currentAccount, sendMessageParams);\n"
            "        if (sendMessageParams == null || XMediaTransformer.onSendMessage(currentAccount, sendMessageParams)) {\n"
            "            return;\n"
            "        }",
        ),
    ],
)

# 13. DialogStoriesCell.java — Feature 2b (Classic Stories Header: 'N Stories' / 'My Story' instead of app logo)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/Stories/DialogStoriesCell.java",
    [
        (
            "import XModsConfig",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\nimport tw.nekomimi.nekogram.xmods.XModsConfig;",
        ),
        (
            "show classic MyStory title when classicStoriesHeader is enabled",
            "once",
            "                currentTitle = menuItemsOffset < dp(50) ? null :\n"
            "                    LocaleController.getString(R.string.MyStory);",
            "                currentTitle = (menuItemsOffset < dp(50) && !XModsConfig.classicStoriesHeader.Bool()) ? null :\n"
            "                    LocaleController.getString(R.string.MyStory);",
        ),
        (
            "show classic Stories count title when classicStoriesHeader is enabled",
            "once",
            "            currentTitle = menuItemsOffset < dp(50) ? null :\n"
            "                LocaleController.formatPluralString(\"Stories\", totalCount);",
            "            currentTitle = (menuItemsOffset < dp(50) && !XModsConfig.classicStoriesHeader.Bool()) ? null :\n"
            "                LocaleController.formatPluralString(\"Stories\", totalCount);",
        ),
    ],
)

# 14. AyuSpyController.java — Feature 9 (Per-chat-type Spy Mode filtering)
patch_file(
    "TMessagesProj/src/main/java/com/radolyn/ayugram/controllers/AyuSpyController.java",
    [
        (
            "import XSpyModeHelper",
            "once",
            "import xyz.nextalone.nagram.NaConfig;",
            "import tw.nekomimi.nekogram.xmods.XSpyModeHelper;\nimport xyz.nextalone.nagram.NaConfig;",
        ),
        (
            "filter outbox read tracking by chat type",
            "once",
            "    public static void onOutboxRead(int account, long dialogId, List<Integer> messageIds) {\n"
            "        if (!isEnabled() || messageIds == null || messageIds.isEmpty()) {",
            "    public static void onOutboxRead(int account, long dialogId, List<Integer> messageIds) {\n"
            "        if (!isEnabled() || !XSpyModeHelper.shouldTrackDialog(account, dialogId) || messageIds == null || messageIds.isEmpty()) {",
        ),
        (
            "filter contents read tracking by chat type",
            "once",
            "    public static void onContentsRead(int account, long dialogId, List<Integer> messageIds) {\n"
            "        if (!isEnabled() || messageIds == null || messageIds.isEmpty()) {",
            "    public static void onContentsRead(int account, long dialogId, List<Integer> messageIds) {\n"
            "        if (!isEnabled() || !XSpyModeHelper.shouldTrackDialog(account, dialogId) || messageIds == null || messageIds.isEmpty()) {",
        ),
    ],
)

# 15. SpyDao.java — Feature 9 (Read-only category count & distinct dialog queries, no schema migration)
patch_file(
    "TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/SpyDao.java",
    [
        (
            "add read-only dialogId and count queries",
            "once",
            "    @Query(\"DELETE FROM SpyLastSeen\")\n"
            "    void deleteAllLastSeen();\n"
            "}",
            "    @Query(\"DELETE FROM SpyLastSeen\")\n"
            "    void deleteAllLastSeen();\n\n"
            "    @Query(\"SELECT DISTINCT dialogId FROM SpyMessageRead WHERE userId = :userId\")\n"
            "    List<Long> getReadDialogIds(long userId);\n\n"
            "    @Query(\"SELECT DISTINCT dialogId FROM SpyMessageContentsRead WHERE userId = :userId\")\n"
            "    List<Long> getContentsReadDialogIds(long userId);\n\n"
            "    @Query(\"SELECT COUNT(*) FROM SpyMessageRead WHERE userId = :userId AND dialogId = :dialogId\")\n"
            "    int getReadCountForDialog(long userId, long dialogId);\n\n"
            "    @Query(\"SELECT COUNT(*) FROM SpyMessageContentsRead WHERE userId = :userId AND dialogId = :dialogId\")\n"
            "    int getContentsReadCountForDialog(long userId, long dialogId);\n\n"
            "    @Query(\"SELECT userId FROM SpyLastSeen\")\n"
            "    List<Long> getLastSeenUserIds();\n\n"
            "    @Query(\"DELETE FROM SpyLastSeen WHERE userId = :userId\")\n"
            "    void deleteLastSeenForUser(long userId);\n\n"
            "    @Query(\"SELECT DISTINCT userId FROM SpyMessageRead\")\n"
            "    List<Long> getReadUserIds();\n\n"
            "    @Query(\"SELECT DISTINCT userId FROM SpyMessageContentsRead\")\n"
            "    List<Long> getContentsReadUserIds();\n\n"
            "    @Query(\"SELECT COUNT(*) FROM SpyMessageRead WHERE userId = :userId\")\n"
            "    int getReadCountForUser(long userId);\n\n"
            "    @Query(\"SELECT COUNT(*) FROM SpyMessageContentsRead WHERE userId = :userId\")\n"
            "    int getContentsReadCountForUser(long userId);\n"
            "}",
        ),
    ],
)

# 16. DeletedDialogService.java — Feature 10 (Track deleted dialog IDs cleanly in memory)
patch_file(
    "TMessagesProj/src/main/java/com/radolyn/ayugram/messages/DeletedDialogService.java",
    [
        (
            "import XDeletedDialogsHelper and XSpyModeHelper",
            "once",
            "import xyz.nextalone.nagram.NaConfig;",
            "import tw.nekomimi.nekogram.xmods.XDeletedDialogsHelper;\nimport tw.nekomimi.nekogram.xmods.XSpyModeHelper;\nimport xyz.nextalone.nagram.NaConfig;",
        ),
        (
            "mark deleted dialog on putDialog",
            "once",
            "    private void putDialog(int account, DeletedDialog entity) {\n"
            "        MessagesController mc = MessagesController.getInstance(account);\n"
            "        if (mc.getDialog(entity.dialogId) != null) {\n"
            "            return;\n"
            "        }",
            "    private void putDialog(int account, DeletedDialog entity) {\n"
            "        XDeletedDialogsHelper.markDeleted(account, entity.dialogId);\n"
            "        MessagesController mc = MessagesController.getInstance(account);\n"
            "        if (mc.getDialog(entity.dialogId) != null) {\n"
            "            return;\n"
            "        }",
        ),
        (
            "unmark official dialogs restored",
            "once",
            "        ArrayList<Long> ids = new ArrayList<>(dialogIds);\n"
            "        Utilities.globalQueue.postRunnable(() -> {",
            "        ArrayList<Long> ids = new ArrayList<>(dialogIds);\n"
            "        XDeletedDialogsHelper.unmarkDeletedBatch(account, ids);\n"
            "        Utilities.globalQueue.postRunnable(() -> {",
        ),
        (
            "unmark dialogs removed by userId",
            "once",
            "    public void deleteExistingDialogs(long userId, List<Long> dialogIds) {\n"
            "        if (dialogIds == null || dialogIds.isEmpty()) {\n"
            "            return;\n"
            "        }",
            "    public void deleteExistingDialogs(long userId, List<Long> dialogIds) {\n"
            "        if (dialogIds == null || dialogIds.isEmpty()) {\n"
            "            return;\n"
            "        }\n"
            "        XDeletedDialogsHelper.unmarkDeletedByUserId(userId, dialogIds);",
        ),
        (
            "unmark single deleted dialog record",
            "once",
            "    public void deleteDialogRecord(int account, long userId, long dialogId) {\n"
            "        try {",
            "    public void deleteDialogRecord(int account, long userId, long dialogId) {\n"
            "        XDeletedDialogsHelper.unmarkDeleted(account, dialogId);\n"
            "        try {",
        ),
        (
            "Feature 9: filter saving deleted dialogs by Spy Mode chat type",
            "once",
            "    private void saveDeletedDialog(int account, DeletedDialog entity) {\n"
            "        try {",
            "    private void saveDeletedDialog(int account, DeletedDialog entity) {\n"
            "        if (!XSpyModeHelper.shouldTrackDialog(account, entity.dialogId)) {\n"
            "            return;\n"
            "        }\n"
            "        try {",
        ),
    ],
)

# 17. DialogCell.java — Feature 10 (Hide last message preview & optional dim row on deleted dialogs)
patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/Cells/DialogCell.java",
    [
        (
            "import XDeletedDialogsHelper",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\nimport tw.nekomimi.nekogram.xmods.XDeletedDialogsHelper;",
        ),
        (
            "show Deleted chat placeholder on deleted dialogs",
            "once",
            "                } else {\n"
            "                    if (clearingDialog) {\n"
            "                        currentMessagePaint = Theme.dialogs_messagePrintingPaint[paintIndex];\n"
            "                        messageString = getString(R.string.HistoryCleared);",
            "                } else {\n"
            "                    if (XDeletedDialogsHelper.shouldHideLastMessage(currentAccount, currentDialogId)) {\n"
            "                        currentMessagePaint = Theme.dialogs_messagePrintingPaint[paintIndex];\n"
            "                        messageString = XDeletedDialogsHelper.getDeletedLabel();\n"
            "                        showChecks = false;\n"
            "                    } else if (clearingDialog) {\n"
            "                        currentMessagePaint = Theme.dialogs_messagePrintingPaint[paintIndex];\n"
            "                        messageString = getString(R.string.HistoryCleared);",
        ),
        (
            "dim deleted dialog row opacity with clean recycle reset",
            "once",
            "                        clearingDialog = MessagesController.getInstance(currentAccount).isClearingDialog(dialog.id);",
            "                        clearingDialog = MessagesController.getInstance(currentAccount).isClearingDialog(dialog.id);\n"
            "                        setAlpha(XDeletedDialogsHelper.shouldDim(currentAccount, dialog.id) ? 0.6f : 1.0f);",
        ),
    ],
)

# 18. DeletedMessageDao.java — Feature 9 (Read-only dialog list & deleteAll for Spy Mode clearing)
patch_file(
    "TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/DeletedMessageDao.java",
    [
        (
            "add getDialogIds and deleteAll queries",
            "once",
            "    @Query(\"SELECT DISTINCT mediaPath FROM deletedmessage WHERE mediaPath IS NOT NULL AND mediaPath != '' AND mediaPath != '/'\")\n"
            "    List<String> getAllMediaPaths();\n"
            "}",
            "    @Query(\"SELECT DISTINCT mediaPath FROM deletedmessage WHERE mediaPath IS NOT NULL AND mediaPath != '' AND mediaPath != '/'\")\n"
            "    List<String> getAllMediaPaths();\n\n"
            "    @Query(\"SELECT DISTINCT dialogId FROM deletedmessage WHERE userId = :userId\")\n"
            "    List<Long> getDialogIds(long userId);\n\n"
            "    @Query(\"DELETE FROM deletedmessage\")\n"
            "    void deleteAll();\n\n"
            "    @Query(\"SELECT DISTINCT userId FROM deletedmessage\")\n"
            "    List<Long> getDistinctUserIds();\n\n"
            "    @Query(\"SELECT COUNT(*) FROM deletedmessage WHERE userId = :userId\")\n"
            "    int getCountForUser(long userId);\n"
            "}",
        ),
    ],
)

# 19. EditedMessageDao.java — Feature 9 (Read-only dialog list, countByDialog & deleteAll for Spy Mode clearing)
patch_file(
    "TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/EditedMessageDao.java",
    [
        (
            "add getDialogIds, countByDialog, and deleteAll queries",
            "once",
            "    @Query(\"SELECT COUNT(*) FROM editedmessage\")\n"
            "    int getTotalCount();\n"
            "}",
            "    @Query(\"SELECT COUNT(*) FROM editedmessage\")\n"
            "    int getTotalCount();\n\n"
            "    @Query(\"SELECT DISTINCT dialogId FROM editedmessage WHERE userId = :userId\")\n"
            "    List<Long> getDialogIds(long userId);\n\n"
            "    @Query(\"SELECT COUNT(*) FROM editedmessage WHERE userId = :userId AND dialogId = :dialogId\")\n"
            "    int countByDialog(long userId, long dialogId);\n\n"
            "    @Query(\"DELETE FROM editedmessage\")\n"
            "    void deleteAll();\n\n"
            "    @Query(\"SELECT DISTINCT userId FROM editedmessage\")\n"
            "    List<Long> getDistinctUserIds();\n\n"
            "    @Query(\"SELECT COUNT(*) FROM editedmessage WHERE userId = :userId\")\n"
            "    int getCountForUser(long userId);\n"
            "}",
        ),
    ],
)

# 20. LastSeenHelper.java — Feature 9 (Filter saved last seen by chat type & expose cache clear helpers)
patch_file(
    "TMessagesProj/src/main/java/com/radolyn/ayugram/utils/LastSeenHelper.java",
    [
        (
            "import XSpyModeHelper",
            "once",
            "import xyz.nextalone.nagram.NaConfig;",
            "import tw.nekomimi.nekogram.xmods.XSpyModeHelper;\nimport xyz.nextalone.nagram.NaConfig;",
        ),
        (
            "filter saveLastSeen by Spy Mode chat type",
            "once",
            "    public static void saveLastSeen(int currentAccount, long userId, int timestamp) {\n"
            "        if (!NaConfig.INSTANCE.getSaveLocalLastSeen().Bool() || timestamp < MIN_LAST_SEEN_TIMESTAMP) {",
            "    public static void saveLastSeen(int currentAccount, long userId, int timestamp) {\n"
            "        if (!NaConfig.INSTANCE.getSaveLocalLastSeen().Bool() || !XSpyModeHelper.shouldTrackDialog(currentAccount, userId) || timestamp < MIN_LAST_SEEN_TIMESTAMP) {",
        ),
        (
            "add xRemoveUsers and xClearAll cache helpers",
            "once",
            "    public static void saveLastSeen(long userId, int timestamp) {",
            "    public static void xRemoveUsers(java.util.List<Long> userIds) {\n"
            "        if (userIds == null || userIds.isEmpty()) return;\n"
            "        synchronized (cache) {\n"
            "            for (Long id : userIds) {\n"
            "                if (id != null) cache.delete(id);\n"
            "            }\n"
            "        }\n"
            "        synchronized (pending) {\n"
            "            for (Long id : userIds) {\n"
            "                if (id != null) pending.delete(id);\n"
            "            }\n"
            "        }\n"
            "    }\n\n"
            "    public static void xClearAll() {\n"
            "        synchronized (cache) { cache.clear(); }\n"
            "        synchronized (pending) { pending.clear(); }\n"
            "    }\n\n"
            "    public static void saveLastSeen(long userId, int timestamp) {",
        ),
    ],
)

# 21. AyuSavePreferences.java — Feature 9 (Filter deleted messages & edit history by Spy Mode chat type)
patch_file(
    "TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuSavePreferences.java",
    [
        (
            "import XSpyModeHelper",
            "once",
            "import xyz.nextalone.nagram.NaConfig;",
            "import tw.nekomimi.nekogram.xmods.XSpyModeHelper;\nimport xyz.nextalone.nagram.NaConfig;",
        ),
        (
            "filter saveDeletedMessageFor by Spy Mode chat type",
            "once",
            "    public static boolean saveDeletedMessageFor(int accountId, long dialogId, long userId) {\n"
            "        if (!NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool()) {\n"
            "            return false;\n"
            "        }",
            "    public static boolean saveDeletedMessageFor(int accountId, long dialogId, long userId) {\n"
            "        if (!NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool() || !XSpyModeHelper.shouldTrackDialog(accountId, dialogId)) {\n"
            "            return false;\n"
            "        }",
        ),
        (
            "filter saveEditedMessageFor by Spy Mode chat type",
            "once",
            "    public static boolean saveEditedMessageFor(int accountId, long dialogId, long userId) {\n"
            "        if (!NaConfig.INSTANCE.getEnableSaveEditsHistory().Bool()) {\n"
            "            return false;\n"
            "        }",
            "    public static boolean saveEditedMessageFor(int accountId, long dialogId, long userId) {\n"
            "        if (!NaConfig.INSTANCE.getEnableSaveEditsHistory().Bool() || !XSpyModeHelper.shouldTrackDialog(accountId, dialogId)) {\n"
            "            return false;\n"
            "        }",
        ),
    ],
)

# 22. NekoAyuSpySettingsActivity.java — Feature 9 (Link AyuMoments -> Spy Settings to X-Mods Spy Mode Controls & refresh stats on resume)
patch_file(
    "TMessagesProj/src/main/java/tw/nekomimi/nekogram/settings/NekoAyuSpySettingsActivity.java",
    [
        (
            "import XModsSpyModeActivity",
            "once",
            "import tw.nekomimi.nekogram.helpers.AppRestartHelper;",
            "import tw.nekomimi.nekogram.helpers.AppRestartHelper;\nimport tw.nekomimi.nekogram.xmods.XModsSpyModeActivity;",
        ),
        (
            "add xModsSpyControlsRow above clearDataRow",
            "once",
            "    private final AbstractConfigCell clearDataRow = cellGroup.appendCell(new ConfigCellCustom(\"ClearSavedDataRow\", CellGroup.ITEM_TYPE_TEXT_CHECK_ICON, true, R.string.ClearSavedMessageData));",
            "    private final AbstractConfigCell xModsSpyControlsRow = cellGroup.appendCell(new ConfigCellCustom(\"XModsSpyMode\", CellGroup.ITEM_TYPE_TEXT_CHECK_ICON, true, R.string.XModsSpyMode));\n"
            "    private final AbstractConfigCell clearDataRow = cellGroup.appendCell(new ConfigCellCustom(\"ClearSavedDataRow\", CellGroup.ITEM_TYPE_TEXT_CHECK_ICON, true, R.string.ClearSavedMessageData));",
        ),
        (
            "refresh stats on resume",
            "once",
            "    @Override\n"
            "    public boolean onFragmentCreate() {\n"
            "        calculateTotalDeviceSize();\n"
            "        super.onFragmentCreate();\n"
            "        AyuData.loadSizes(this::refreshAyuDataSize);\n"
            "        loadStats();\n"
            "        return true;\n"
            "    }",
            "    @Override\n"
            "    public boolean onFragmentCreate() {\n"
            "        calculateTotalDeviceSize();\n"
            "        super.onFragmentCreate();\n"
            "        AyuData.loadSizes(this::refreshAyuDataSize);\n"
            "        loadStats();\n"
            "        return true;\n"
            "    }\n\n"
            "    @Override\n"
            "    public void onResume() {\n"
            "        super.onResume();\n"
            "        AyuData.loadSizes(this::refreshAyuDataSize);\n"
            "        loadStats();\n"
            "    }",
        ),
        (
            "handle xModsSpyControlsRow click",
            "once",
            "        if (position == cellGroup.rows.indexOf(clearDataRow)) {\n"
            "            showClearSavedDataDialog();\n"
            "            return;\n"
            "        }",
            "        if (position == cellGroup.rows.indexOf(xModsSpyControlsRow)) {\n"
            "            presentFragment(new XModsSpyModeActivity());\n"
            "            return;\n"
            "        }\n"
            "        if (position == cellGroup.rows.indexOf(clearDataRow)) {\n"
            "            showClearSavedDataDialog();\n"
            "            return;\n"
            "        }",
        ),
        (
            "bind xModsSpyControlsRow view",
            "once",
            "            } else if (row == clearDataRow) {",
            "            } else if (row == xModsSpyControlsRow) {\n"
            "                TextCell textCell = (TextCell) holder.itemView;\n"
            "                textCell.setTextAndIcon(getString(R.string.XModsSpyMode), R.drawable.baseline_tune_24, true);\n"
            "                textCell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);\n"
            "            } else if (row == clearDataRow) {",
        ),
    ],
)

# 23. DeletedDialogDao.java — Feature 9 & 10 (Self-account listing, per-account count & clear queries)
patch_file(
    "TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/DeletedDialogDao.java",
    [
        (
            "add getAllAnyUser, getDistinctUserIds, getDeletedCountForUser, and deleteByUser queries",
            "once",
            "    @Query(\"UPDATE DeletedDialog SET folderId = :folderId WHERE userId = :userId AND dialogId IN (:dialogIds)\")\n"
            "    void updateDialogsFolder(long userId, List<Long> dialogIds, int folderId);\n"
            "}",
            "    @Query(\"UPDATE DeletedDialog SET folderId = :folderId WHERE userId = :userId AND dialogId IN (:dialogIds)\")\n"
            "    void updateDialogsFolder(long userId, List<Long> dialogIds, int folderId);\n\n"
            "    @Query(\"SELECT * FROM DeletedDialog ORDER BY entityCreateDate DESC\")\n"
            "    List<DeletedDialog> getAllAnyUser();\n\n"
            "    @Query(\"SELECT DISTINCT userId FROM DeletedDialog\")\n"
            "    List<Long> getDistinctUserIds();\n\n"
            "    @Query(\"SELECT COUNT(*) FROM DeletedDialog WHERE userId = :userId\")\n"
            "    int getDeletedCountForUser(long userId);\n\n"
            "    @Query(\"DELETE FROM DeletedDialog WHERE userId = :userId\")\n"
            "    void deleteByUser(long userId);\n"
            "}",
        ),
    ],
)

print("[xmods] All X-Mods source patches applied cleanly.")
PYEOF
