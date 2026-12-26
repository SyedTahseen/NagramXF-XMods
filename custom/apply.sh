#!/usr/bin/env bash
set -euo pipefail

TARGET_DIR="${1:-.}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OVERLAY_DIR="${SCRIPT_DIR}/overlay"

echo "[NXF-Extended] Applying NXF-Extended overlay to ${TARGET_DIR}..."
cp -rv "${OVERLAY_DIR}/TMessagesProj" "${TARGET_DIR}/"

python3 - "${TARGET_DIR}" "${SCRIPT_DIR}" <<'PYEOF'
import os
import re
import sys
import xml.etree.ElementTree as ET

root = sys.argv[1]
script_dir = sys.argv[2]

old_xmods_xml = os.path.join(root, "TMessagesProj/src/main/res/values/xmods_strings.xml")
if os.path.exists(old_xmods_xml):
    os.remove(old_xmods_xml)
    print("[NXF-Extended] Removed standalone xmods_strings.xml")

src_xmods_xml = os.path.join(script_dir, "xmods_strings.xml")
with open(src_xmods_xml, "r", encoding="utf-8") as f:
    xmods_xml_text = f.read()

xmods_entries = [line.rstrip() for line in xmods_xml_text.splitlines() if "<string " in line]
if not xmods_entries:
    raise AssertionError("[NXF-Extended] No <string> entries found in xmods_strings.xml")

block = "\n".join(xmods_entries)

naxf_path = os.path.join(root, "TMessagesProj/src/main/res/values/strings_naxf.xml")
with open(naxf_path, "r", encoding="utf-8") as f:
    naxf_src = f.read()

for entry in xmods_entries:
    name = re.search(r'name="([^"]+)"', entry).group(1)
    naxf_src = re.sub(r'^[ \t]*<string name="%s">.*?</string>\n' % re.escape(name), "", naxf_src, flags=re.M)
if "</resources>" not in naxf_src:
    raise AssertionError("[NXF-Extended] Missing </resources> in strings_naxf.xml")
naxf_src = naxf_src.replace("</resources>", block + "\n</resources>", 1)

with open(naxf_path, "w", encoding="utf-8") as f:
    f.write(naxf_src)

merged_root = ET.parse(naxf_path).getroot()
seen = set()
dups = []
for el in merged_root.findall("string"):
    nm = el.attrib.get("name", "")
    if nm in seen:
        dups.append(nm)
    seen.add(nm)
if dups:
    raise AssertionError(f"[NXF-Extended] Duplicate string names in strings_naxf.xml: {dups}")
print(f"[NXF-Extended] Injected {len(xmods_entries)} strings into strings_naxf.xml")


def patch_file(rel_path, operations):
    full_path = os.path.join(root, rel_path)
    with open(full_path, "r", encoding="utf-8") as f:
        src = f.read()

    for desc, mode, anchor, replacement in operations:
        if mode == "once":
            if replacement in src:
                print(f"[NXF-Extended] already applied ({rel_path}): {desc}")
                continue
            count = src.count(anchor)
            if count != 1:
                raise AssertionError(
                    f"[NXF-Extended] Anchor count={count} (expected 1) in {rel_path} for '{desc}':\n{anchor}"
                )
            src = src.replace(anchor, replacement, 1)
        elif mode == "replace_exact":
            if replacement in src:
                print(f"[NXF-Extended] already applied ({rel_path}): {desc}")
                continue
            count = src.count(anchor)
            if count != 1:
                raise AssertionError(
                    f"[NXF-Extended] Anchor count={count} (expected 1) in {rel_path} for '{desc}':\n{anchor}"
                )
            src = src.replace(anchor, replacement, 1)
        elif mode == "all":
            if replacement in src and anchor not in src:
                print(f"[NXF-Extended] already applied ({rel_path}): {desc}")
                continue
            count = src.count(anchor)
            if count < 1:
                raise AssertionError(
                    f"[NXF-Extended] Anchor count={count} (expected >= 1) in {rel_path} for '{desc}':\n{anchor}"
                )
            src = src.replace(anchor, replacement)
        else:
            raise ValueError(f"Unknown mode: {mode}")

    with open(full_path, "w", encoding="utf-8") as f:
        f.write(src)
    print(f"[NXF-Extended] Patched {rel_path}")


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

patch_file(
    "TMessagesProj/src/main/java/tw/nekomimi/nekogram/helpers/SettingsHelper.java",
    [
        (
            "import NXF-Extended activities",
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
            "add Extended pages to search array",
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

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java",
    [
        (
            "import XModsConfig and XDeletedDialogsHelper",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XDeletedDialogsHelper;\n"
            "import tw.nekomimi.nekogram.xmods.XModsConfig;",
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
            "Feature 2: offset story avatars when home drawer is enabled",
            "once",
            "        dialogStoriesCell.setMenuItemsOffset(isArchive() ? dp(68) : dpf2(16.66f));",
            "        dialogStoriesCell.setMenuItemsOffset((isArchive() || (useHomeDrawer() && XModsConfig.classicStoriesHeader.Bool())) ? dp(68) : dpf2(16.66f));",
        ),
        (
            "Feature 2: refresh classic stories header onResume",
            "once",
            "    public void onResume() {\n"
            "        super.onResume();\n"
            "        updateHomeDrawerAvailability();",
            "    public void onResume() {\n"
            "        super.onResume();\n"
            "        if (dialogStoriesCell != null) {\n"
            "            dialogStoriesCell.setMenuItemsOffset((isArchive() || (useHomeDrawer() && XModsConfig.classicStoriesHeader.Bool())) ? dp(68) : dpf2(16.66f));\n"
            "            if (dialogStoriesCellVisible) {\n"
            "                dialogStoriesCell.updateItems(false, true);\n"
            "            }\n"
            "        }\n"
            "        updateHomeDrawerAvailability();",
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

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java",
    [
        (
            "import NXF-Extended helpers",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;",
            "import tw.nekomimi.nekogram.NekoConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XDelayForwardHelper;\n"
            "import tw.nekomimi.nekogram.xmods.XModsConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XNoCallsHelper;",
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
            "                if (!TextUtils.isEmpty(currentUser.phone) && (!XModsConfig.alwaysShowNameInChat.Bool() || TextUtils.isEmpty(UserObject.getUserName(currentUser)))) {\n"
            "                    avatarContainer.setTitle(PhoneFormat.getInstance().format(\"+\" + currentUser.phone), currentUser.scam, currentUser.fake, spam, currentUser.verified, premium, emojiStatus, animated);\n"
            "                } else {\n"
            "                    avatarContainer.setTitle(AndroidUtilities.removeRTL(AndroidUtilities.removeDiacritics(UserObject.getUserName(currentUser))), currentUser.scam, currentUser.fake, spam, currentUser.verified, premium, emojiStatus, animated);\n"
            "                }",
        ),
        (
            "Delete Own Messages: show the stock item in private chats too",
            "once",
            "                if (NaConfig.INSTANCE.getChatMenuItemDeleteOwnMessages().Bool() && (ChatObject.isMegagroup(currentChat) || currentChat != null && !ChatObject.isChannel(currentChat))) {\n",
            "                boolean xDeleteOwn = XModsConfig.msgsDeleterEnabled.Bool() && chatMode == MODE_DEFAULT && currentUser != null && !currentUser.self && !DialogObject.isEncryptedDialog(dialog_id);\n"
            "                boolean xDeleteOwnGroup = XModsConfig.msgsDeleterEnabled.Bool() && chatMode == MODE_DEFAULT && (ChatObject.isMegagroup(currentChat) || currentChat != null && !ChatObject.isChannel(currentChat));\n"
            "                if (xDeleteOwn || xDeleteOwnGroup || NaConfig.INSTANCE.getChatMenuItemDeleteOwnMessages().Bool() && (ChatObject.isMegagroup(currentChat) || currentChat != null && !ChatObject.isChannel(currentChat))) {\n",
        ),
        (
            "Delete Own Messages: pass private peer and open thread",
            "once",
            "            getMessageHelper().createDeleteHistoryAlert(ChatActivity.this, currentChat, forumTopic, mergeDialogId, themeDelegate);\n",
            "            int xThreadId = isThreadChat() && forumTopic == null ? (int) threadMessageId : 0;\n"
            "            getMessageHelper().createDeleteHistoryAlert(ChatActivity.this, currentChat, currentUser, forumTopic, xThreadId != 0 ? 0 : mergeDialogId, xThreadId, themeDelegate);\n",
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
            "            case OPTION_FORWARD: {",
        ),
        (
            "Feature 4: mark the forward picker opened by Delay Forward",
            "once",
            "                args.putBoolean(\"canSelectTopics\", true);\n"
            "                DialogsActivity fragment = new DialogsActivity(args);\n"
            "                fragment.setDelegate(this);\n",
            "                args.putBoolean(\"canSelectTopics\", true);\n"
            "                DialogsActivity fragment = new DialogsActivity(args);\n"
            "                fragment.setDelegate(this);\n"
            "                if (option == XDelayForwardHelper.OPTION_DELAY_FORWARD) {\n"
            "                    XDelayForwardHelper.markPending(fragment);\n"
            "                }\n",
        ),
        (
            "Feature 4: execute staggered delay forward in didSelectDialogs",
            "once",
            "        if (!fragment.isQuote && (dids.size() > 1 || dids.get(0).dialogId == getUserConfig().getClientUserId() || message != null || scheduleDate != 0 || !notify)) {",
            "        if (!fragment.isQuote && XDelayForwardHelper.consumePending(fragment)) {\n"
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
            "    public void xStopRecord() { stopRecord(); }\n"
            "    private native void xSetRecordBitrate(int value);\n"
            "    public void xEncodeOnRecordQueue(int bitrate, Runnable task) {\n"
            "        recordQueue.postRunnable(() -> {\n"
            "            xSetRecordBitrate(bitrate);\n"
            "            try {\n"
            "                task.run();\n"
            "            } finally {\n"
            "                xSetRecordBitrate(30 * 1024);\n"
            "            }\n"
            "        });\n"
            "    }",
        ),
    ],
)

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
            "            XMediaTransformer.addPhotoViewerOptions(options, isCurrentVideo, parentChatActivity);\n"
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
            "                return;\n"
            "            }\n"
            "            doneButtonPressed = true;\n"
            "            if (videoEditedInfo != null) {",
        ),
        (
            "add xTriggerSend helper method",
            "once",
            "    private boolean canUseViewerForward(MessageObject messageObject, boolean noforwards) {",
            "    public void xPause() {\n"
            "        pauseVideoOrWeb();\n"
            "    }\n\n"
            "    public void xTriggerSend() {\n"
            "        sendPressed(!AyuGhostController.getInstance(UserConfig.selectedAccount).isSendWithoutSound(), 0, 0);\n"
            "    }\n\n"
            "    private boolean canUseViewerForward(MessageObject messageObject, boolean noforwards) {",
        ),
    ],
)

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
            "        MessagesController mc = MessagesController.getInstance(account);\n"
            "        if (mc.getDialog(entity.dialogId) != null) {\n"
            "            return;\n"
            "        }\n"
            "        XDeletedDialogsHelper.markDeleted(account, entity.dialogId);",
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
    ],
)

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

patch_file(
    "TMessagesProj/src/main/java/tw/nekomimi/nekogram/helpers/MessageHelper.java",
    [
        (
            "imports",
            "once",
            "import tw.nekomimi.nekogram.NekoConfig;\n",
            "import tw.nekomimi.nekogram.NekoConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XModsConfig;\n"
            "import tw.nekomimi.nekogram.xmods.XMsgsDeleterHelper;\n",
        ),
        (
            "new entry point with private peer",
            "once",
            "        createDeleteHistoryAlert(fragment, chat, forumTopic, mergeDialogId, -1, resourcesProvider);\n"
            "    }\n",
            "        createDeleteHistoryAlert(fragment, chat, null, forumTopic, mergeDialogId, 0, resourcesProvider);\n"
            "    }\n"
            "\n"
            "    public void createDeleteHistoryAlert(BaseFragment fragment, TLRPC.Chat chat, TLRPC.User user, TLRPC.TL_forumTopic forumTopic, long mergeDialogId, int threadId, Theme.ResourcesProvider resourcesProvider) {\n"
            "        createDeleteHistoryAlert(fragment, chat, forumTopic, mergeDialogId, -1, resourcesProvider, chat == null ? user : null, threadId, new int[2]);\n"
            "    }\n",
        ),
        (
            "dialog signature",
            "once",
            "int before, Theme.ResourcesProvider resourcesProvider) {\n"
            "        if (fragment == null || fragment.getParentActivity() == null || chat == null) {\n",
            "int before, Theme.ResourcesProvider resourcesProvider, TLRPC.User user, int threadId, int[] xOpts) {\n"
            "        if (fragment == null || fragment.getParentActivity() == null || chat == null && user == null) {\n",
        ),
        (
            "no whole-history wipe inside a thread",
            "once",
            "CheckBoxCell cell = before == -1 && forumTopic == null && ",
            "CheckBoxCell cell = before == -1 && forumTopic == null && threadId == 0 && ",
        ),
        (
            "type row and keep-copy checkbox",
            "once",
            "        builder.setView(frameLayout);\n",
            "        if (XModsConfig.msgsDeleterEnabled.Bool()) {\n"
            "            android.widget.LinearLayout xLayout = new android.widget.LinearLayout(context);\n"
            "            xLayout.setOrientation(android.widget.LinearLayout.VERTICAL);\n"
            "            xLayout.addView(frameLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));\n"
            "            org.telegram.ui.Cells.TextSettingsCell xType = new org.telegram.ui.Cells.TextSettingsCell(context, resourcesProvider);\n"
            "            CheckBoxCell xKeep = new CheckBoxCell(context, 1, resourcesProvider);\n"
            "            Runnable xRefresh = () -> {\n"
            "                xType.setTextAndValue(getString(R.string.XModsDelTypeRow), XMsgsDeleterHelper.getTitle(xOpts[0]), false);\n"
            "                if (cell != null) {\n"
            "                    cell.setVisibility(xOpts[0] == 0 && xOpts[1] == 0 ? View.VISIBLE : View.INVISIBLE);\n"
            "                }\n"
            "            };\n"
            "            xType.setBackground(Theme.getSelectorDrawable(false));\n"
            "            xType.setOnClickListener(v -> XMsgsDeleterHelper.pickCategory(context, resourcesProvider, which -> {\n"
            "                xOpts[0] = which;\n"
            "                xRefresh.run();\n"
            "            }));\n"
            "            xKeep.setBackground(Theme.getSelectorDrawable(false));\n"
            "            xKeep.setText(getString(R.string.XModsDelKeepCopy), \"\", xOpts[1] == 1, false);\n"
            "            xKeep.setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8), 0);\n"
            "            xKeep.setOnClickListener(v -> {\n"
            "                xOpts[1] ^= 1;\n"
            "                xKeep.setChecked(xOpts[1] == 1, true);\n"
            "                xRefresh.run();\n"
            "            });\n"
            "            xRefresh.run();\n"
            "            xLayout.addView(xType, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50));\n"
            "            xLayout.addView(xKeep, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));\n"
            "            builder.setView(xLayout);\n"
            "        } else {\n"
            "            builder.setView(frameLayout);\n"
            "        }\n",
        ),
        (
            "avatar info",
            "once",
            "        avatarDrawable.setInfo(chat);\n",
            "        if (user != null) {\n"
            "            avatarDrawable.setInfo(user);\n"
            "        } else {\n"
            "            avatarDrawable.setInfo(chat);\n"
            "        }\n",
        ),
        (
            "avatar image",
            "once",
            "            imageView.setForUserOrChat(chat, avatarDrawable);\n",
            "            imageView.setForUserOrChat(user != null ? user : chat, avatarDrawable);\n",
        ),
        (
            "private chat wording",
            "once",
            "            messageTextView.setText(AndroidUtilities.replaceTags(getString(R.string.DeleteAllFromSelfAlert)));\n",
            "            messageTextView.setText(AndroidUtilities.replaceTags(getString(user != null ? R.string.XModsDelPrivateAlert : R.string.DeleteAllFromSelfAlert)));\n",
        ),
        (
            "keep options across date picker",
            "once",
            "createDeleteHistoryAlert(fragment, chat, forumTopic, mergeDialogId, before1, resourcesProvider)));\n",
            "createDeleteHistoryAlert(fragment, chat, forumTopic, mergeDialogId, before1, resourcesProvider, user, threadId, xOpts)));\n",
        ),
        (
            "whole-history wipe only without options",
            "once",
            "            if (cell != null && cell.isChecked()) {\n"
            "                showDeleteHistoryBulletin",
            "            if (cell != null && cell.isChecked() && xOpts[0] == 0 && xOpts[1] == 0) {\n"
            "                showDeleteHistoryBulletin",
        ),
        (
            "start search",
            "once",
            "deleteUserHistoryWithSearch(fragment, -chat.id, forumTopic != null ? forumTopic.id : 0, ",
            "deleteUserHistoryWithSearch(fragment, user != null ? user.id : -chat.id, forumTopic != null ? forumTopic.id : threadId, ",
        ),
        (
            "pass options to search",
            "once",
            "showDeleteHistoryBulletin(fragment, count, true, deleteAction, resourcesProvider));\n",
            "showDeleteHistoryBulletin(fragment, count, true, deleteAction, resourcesProvider), xOpts);\n",
        ),
        (
            "search signature",
            "once",
            "int before, SearchMessagesResultCallback callback) {\n",
            "int before, SearchMessagesResultCallback callback, int[] xOpts) {\n",
        ),
        (
            "first page",
            "once",
            "before, Integer.MAX_VALUE, errored);\n",
            "before, Integer.MAX_VALUE, errored, xOpts);\n",
        ),
        (
            "keep copy",
            "once",
            "                            AyuState.permitDeleteMessage(dialogId, msgId);\n",
            "                            if (xOpts[1] == 0) {\n"
            "                                AyuState.permitDeleteMessage(dialogId, msgId);\n"
            "                            }\n",
        ),
        (
            "migrated group pass",
            "once",
            "deleteUserHistoryWithSearch(fragment, mergeDialogId, 0, 0, before, null);\n",
            "deleteUserHistoryWithSearch(fragment, mergeDialogId, 0, 0, before, null, xOpts);\n",
        ),
        (
            "page signature",
            "once",
            "int offsetId, AtomicBoolean errored) {\n",
            "int offsetId, AtomicBoolean errored, int[] xOpts) {\n",
        ),
        (
            "no from_id in private chats",
            "once",
            "        if (!isMonoForum) {\n"
            "            req.from_id = fromId;\n",
            "        if (!isMonoForum && dialogId < 0) {\n"
            "            req.from_id = fromId;\n",
        ),
        (
            "type filter",
            "once",
            "message.date >= before) {\n",
            "message.date >= before || !XMsgsDeleterHelper.matches(message, xOpts[0])) {\n",
        ),
        (
            "next page",
            "once",
            "before, newOffsetId, errored);\n",
            "before, newOffsetId, errored, xOpts);\n",
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/messenger/VideoEditedInfo.java",
    [
        ('video note mask flag', "once",
         r"""    public boolean roundVideo;
""",
         r"""    public boolean roundVideo;
    public boolean xRoundMask;
"""),
        ('persist mask flag', "once",
         r"""            filters = Utilities.bytesToHex(serializedData.toByteArray());
""",
         r"""            if (xRoundMask) {
                serializedData.writeInt32(0x584D534B);
            }
            filters = Utilities.bytesToHex(serializedData.toByteArray());
"""),
        ('no source autoplay while the mask is applied', "once",
         r"""    public boolean canAutoPlaySourceVideo() {
        return roundVideo;
""",
         r"""    public boolean canAutoPlaySourceVideo() {
        return roundVideo && !xRoundMask;
"""),
        ('restore mask flag', "once",
         r"""                        serializedData.cleanup();
""",
         r"""                        if (serializedData.remaining() >= 4 && serializedData.readInt32(false) == 0x584D534B) {
                            xRoundMask = true;
                        }
                        serializedData.cleanup();
"""),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/messenger/video/MediaCodecVideoConvertor.java",
    [
        ('mask param field', "once",
         r"""        boolean isRound;
""",
         r"""        boolean isRound;
        boolean xRoundMask;
"""),
        ('mask param copy', "once",
         r"""            params.isRound = info.roundVideo;
""",
         r"""            params.isRound = info.roundVideo;
            params.xRoundMask = info.xRoundMask;
"""),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/messenger/video/OutputSurface.java",
    [
        ('mask field', "once",
         r"""    private TextureRenderer mTextureRender;
""",
         r"""    private TextureRenderer mTextureRender;
    private org.telegram.utils.recorder.round.XRoundMask xRoundMask;
"""),
        ('create mask', "once",
         r"""        mTextureRender.surfaceCreated();
""",
         r"""        mTextureRender.surfaceCreated();
        if (params.xRoundMask) {
            xRoundMask = new org.telegram.utils.recorder.round.XRoundMask(w);
        }
"""),
        ('draw mask', "once",
         r"""        mTextureRender.drawFrame(mSurfaceTexture, time);
""",
         r"""        mTextureRender.drawFrame(mSurfaceTexture, time);
        if (xRoundMask != null) {
            xRoundMask.draw(time);
        }
"""),
        ('release mask', "once",
         r"""        if (mTextureRender != null) {
            mTextureRender.release();
""",
         r"""        if (xRoundMask != null) {
            xRoundMask.release();
            xRoundMask = null;
        }
        if (mTextureRender != null) {
            mTextureRender.release();
"""),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/utils/recorder/round/RoundVideoOverlayRenderer.java",
    [
        ('2D input switch', "once",
         r"""    private static final int LOGO_FRAME_COUNT = 27;
""",
         r"""    private static final int LOGO_FRAME_COUNT = 27;
    static final ThreadLocal<Boolean> X_SAMPLER_2D = new ThreadLocal<>();
    private final boolean xSampler2d = Boolean.TRUE.equals(X_SAMPLER_2D.get());
"""),
        ('2D shaders', "once",
         r"""    private static int createShader(int type, @NonNull String source) {
""",
         r"""    private static int createShader(int type, @NonNull String source) {
        if (Boolean.TRUE.equals(X_SAMPLER_2D.get())) {
            source = source.replace("#extension GL_OES_EGL_image_external : require\n", "")
                    .replace("samplerExternalOES", "sampler2D");
        }
"""),
        ('bind 2D input', "once",
         r"""    private static void bindExternalTexture(int unit, int texture) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
""",
         r"""    private void bindExternalTexture(int unit, int texture) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(xSampler2d ? GLES20.GL_TEXTURE_2D : GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
"""),
    ],
)

patch_file(
    "TMessagesProj/jni/audio.c",
    [
        ('mutable opus bitrate', "once",
         r"""
const opus_int32 bitrate = 30 * 1024;
""",
         r"""
opus_int32 bitrate = 30 * 1024;
"""),
        ('opus bitrate setter', "once",
         r"""JNIEXPORT jint Java_org_telegram_messenger_MediaController_isOpusFile(""",
         r"""JNIEXPORT void Java_org_telegram_messenger_MediaController_xSetRecordBitrate(JNIEnv *env, jobject obj, jint value) {
    bitrate = value;
}

JNIEXPORT jint Java_org_telegram_messenger_MediaController_isOpusFile("""),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/messenger/SendMessagesHelper.java",
    [
        ('cropped thumbnail for edited video notes', "all",
         r"""                    if (videoEditedInfo != null && videoEditedInfo.notReadyYet) {
                        thumb = videoEditedInfo.thumb;
""",
         r"""                    if (videoEditedInfo != null && (videoEditedInfo.notReadyYet || videoEditedInfo.xRoundMask)) {
                        thumb = videoEditedInfo.thumb;
"""),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/Components/ChatAttachAlertPhotoLayout.java",
    [
        (
            'import XMediaTransformer',
            "once",
            'import android.widget.TextView;',
            'import android.widget.TextView;\nimport tw.nekomimi.nekogram.xmods.XMediaTransformer;',
        ),
        (
            'header menu: add round items',
            "once",
            '        parentAlert.selectedMenuItem.setFitSubItems(true);\n',
            '        XMediaTransformer.addHeaderItems(parentAlert.selectedMenuItem);\n        parentAlert.selectedMenuItem.setFitSubItems(true);\n',
        ),
        (
            'header menu: show for videos',
            "once",
            '    public void onSelectedItemsCountChanged(int count) {\n',
            '    public void onSelectedItemsCountChanged(int count) {\n        XMediaTransformer.updateHeaderItems(parentAlert.selectedMenuItem, parentAlert.editingMessageObject == null ? selectedPhotos : new HashMap<>(), parentAlert.getBaseFragment());\n',
        ),
        (
            'header menu: hide with layout',
            "once",
            '    public void onHide() {\n        isHidden = true;\n',
            '    public void onHide() {\n        isHidden = true;\n        XMediaTransformer.hideHeaderItems(parentAlert.selectedMenuItem);\n',
        ),
        (
            'header menu: handle click',
            "once",
            '    public void onMenuItemClick(int id) {\n',
            '    public void onMenuItemClick(int id) {\n        if (XMediaTransformer.onHeaderItem(id, parentAlert, this)) {\n            parentAlert.closeHeaderMenu();\n            return;\n        }\n',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/Adapters/DrawerLayoutAdapter.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package org.telegram.ui.Adapters;\n',
            'package org.telegram.ui.Adapters;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: account list',
            "once",
            'if (PasscodeHelper.isAccountHidden(a)) continue;',
            'if (PasscodeHelper.isAccountHidden(a) || XHideAccounts.isHidden(a)) continue;',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/MainTabsActivity.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package org.telegram.ui;\n',
            'package org.telegram.ui;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: account list',
            "once",
            'if (PasscodeHelper.isAccountHidden(a)) continue;',
            'if (PasscodeHelper.isAccountHidden(a) || XHideAccounts.isHidden(a)) continue;',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/SettingsActivity.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package org.telegram.ui;\n',
            'package org.telegram.ui;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: account list',
            "once",
            'if (PasscodeHelper.isAccountHidden(a)) continue;',
            'if (PasscodeHelper.isAccountHidden(a) || XHideAccounts.isHidden(a)) continue;',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/UserInfoActivity.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package org.telegram.ui;\n',
            'package org.telegram.ui;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: account list',
            "once",
            'if (PasscodeHelper.isAccountHidden(a)) continue;',
            'if (PasscodeHelper.isAccountHidden(a) || XHideAccounts.isHidden(a)) continue;',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/Components/AlertsCreator.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package org.telegram.ui.Components;\n',
            'package org.telegram.ui.Components;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: account list',
            "once",
            'if (PasscodeHelper.isAccountHidden(a)) continue;',
            'if (PasscodeHelper.isAccountHidden(a) || XHideAccounts.isHidden(a)) continue;',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package org.telegram.ui;\n',
            'package org.telegram.ui;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: account picker',
            "once",
            '            if (UserConfig.getInstance(a).isClientActivated()) {\n                accountNumbers.add(a);',
            '            if (XHideAccounts.isHidden(a)) continue;\n            if (UserConfig.getInstance(a).isClientActivated()) {\n                accountNumbers.add(a);',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/OAuthSheet.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package org.telegram.ui;\n',
            'package org.telegram.ui;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: account picker',
            "once",
            '            if (UserConfig.getInstance(a).isClientActivated() && ConnectionsManager.getInstance(a).isTestBackend() == testBackend) {\n',
            '            if (XHideAccounts.isHidden(a)) continue;\n            if (UserConfig.getInstance(a).isClientActivated() && ConnectionsManager.getInstance(a).isTestBackend() == testBackend) {\n',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/WearAuthSheet.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package org.telegram.ui;\n',
            'package org.telegram.ui;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: account picker',
            "once",
            '            if (UserConfig.getInstance(a).isClientActivated()) {\n',
            '            if (XHideAccounts.isHidden(a)) continue;\n            if (UserConfig.getInstance(a).isClientActivated()) {\n',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/tw/nekomimi/nekogram/ChatHistoryActivity.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package tw.nekomimi.nekogram;\n',
            'package tw.nekomimi.nekogram;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: history account list',
            "all",
            '!PasscodeHelper.isAccountHidden(i)) {',
            '!PasscodeHelper.isAccountHidden(i) && !XHideAccounts.isHidden(i)) {',
        ),
    ],
)

patch_file(
    "TMessagesProj/src/main/java/org/telegram/ui/Cells/DrawerProfileCell.java",
    [
        (
            'import XHideAccounts',
            "once",
            'package org.telegram.ui.Cells;\n',
            'package org.telegram.ui.Cells;\n\nimport tw.nekomimi.nekogram.xmods.XHideAccounts;\n',
        ),
        (
            'hide accounts: theme button long press',
            "once",
            '        darkThemeBackgroundView.setOnLongClickListener(e -> {\n',
            '        darkThemeBackgroundView.setOnLongClickListener(e -> {\n            if (XHideAccounts.onThemeButtonLongPress(e)) {\n                return true;\n            }\n',
        ),
    ],
)

print("[NXF-Extended] All NXF-Extended source patches applied cleanly.")
PYEOF
