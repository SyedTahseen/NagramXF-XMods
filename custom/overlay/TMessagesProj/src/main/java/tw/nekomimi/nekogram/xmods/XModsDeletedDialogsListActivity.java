package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

@SuppressLint("NotifyDataSetChanged")
public class XModsDeletedDialogsListActivity extends BaseFragment {

    private static final int MENU_SEARCH = 1;
    private static final int MENU_CLEAR = 2;

    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_ACCOUNT_FILTER = 1;
    private static final int VIEW_TYPE_SHADOW = 2;
    private static final int VIEW_TYPE_ENTRY = 3;
    private static final int VIEW_TYPE_INFO = 4;

    private RecyclerListView listView;
    private ListAdapter listAdapter;

    private XDeletedDialogsHelper.DeletedDialogSnapshot snapshot = new XDeletedDialogsHelper.DeletedDialogSnapshot();
    private final ArrayList<XDeletedDialogsHelper.DeletedDialogEntry> filteredEntries = new ArrayList<>();
    private long selectedSelfUserId = 0;
    private String searchQuery = "";
    private boolean loaded = false;

    private final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.XModsDeletedViewerTitle));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_CLEAR) {
                    confirmClearCurrent();
                }
            }
        });

        ActionBarMenu menu = actionBar.createMenu();
        ActionBarMenuItem searchItem = menu.addItem(MENU_SEARCH, R.drawable.ic_ab_search).setIsSearchField(true);
        searchItem.setSearchFieldHint(getString(R.string.XModsDeletedSearchHint));
        searchItem.setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override
            public void onTextChanged(EditText editText) {
                searchQuery = editText.getText() != null ? editText.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
                applySearchFilter();
            }

            @Override
            public void onSearchCollapse() {
                searchQuery = "";
                applySearchFilter();
            }
        });
        menu.addItem(MENU_CLEAR, R.drawable.msg_delete);

        FrameLayout frameLayout = new FrameLayout(context);
        frameLayout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider));
        fragmentView = frameLayout;

        listView = new RecyclerListView(context, resourceProvider);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setVerticalScrollBarEnabled(false);
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        listView.setOnItemClickListener((view, position) -> {
            if (!loaded) return;
            if (position == 1) {
                showAccountPicker();
            } else if (!filteredEntries.isEmpty() && position >= 4 && position < 4 + filteredEntries.size()) {
                showEntryActions(filteredEntries.get(position - 4));
            }
        });
        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        reloadData();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        reloadData();
    }

    private void reloadData() {
        XDeletedDialogsHelper.loadDeletedDialogsSnapshotAsync(currentAccount, selectedSelfUserId, result -> {
            if (isFinishing()) return;
            snapshot = result;
            loaded = true;
            updateSubtitle();
            applySearchFilter();
        });
    }

    private void updateSubtitle() {
        if (!loaded) {
            actionBar.setSubtitle(null);
            return;
        }
        actionBar.setSubtitle(LocaleController.formatString(
                R.string.XModsDeletedViewerSubtitle,
                snapshot.totalCount,
                snapshot.accountsWithDataCount
        ));
    }

    private void applySearchFilter() {
        filteredEntries.clear();
        for (int i = 0; i < snapshot.entries.size(); i++) {
            XDeletedDialogsHelper.DeletedDialogEntry e = snapshot.entries.get(i);
            if (TextUtils.isEmpty(searchQuery)) {
                filteredEntries.add(e);
                continue;
            }
            boolean matchTitle = e.title != null && e.title.toLowerCase(Locale.ROOT).contains(searchQuery);
            boolean matchUser = e.username != null && e.username.toLowerCase(Locale.ROOT).contains(searchQuery);
            boolean matchId = String.valueOf(e.dialogId).contains(searchQuery) || String.valueOf(Math.abs(e.dialogId)).contains(searchQuery);
            boolean matchSelf = e.selfLabel != null && e.selfLabel.toLowerCase(Locale.ROOT).contains(searchQuery);
            if (matchTitle || matchUser || matchId || matchSelf) {
                filteredEntries.add(e);
            }
        }
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private String getSelectedAccountLabel() {
        if (selectedSelfUserId == 0) {
            return getString(R.string.XModsDeletedAllAccounts);
        }
        for (int i = 0; i < snapshot.accounts.size(); i++) {
            XDeletedDialogsHelper.SelfAccountInfo acc = snapshot.accounts.get(i);
            if (acc.userId == selectedSelfUserId) {
                return acc.getShortLabel();
            }
        }
        return "ID: " + selectedSelfUserId;
    }

    private int getSelectedAccountCount() {
        if (selectedSelfUserId == 0) {
            return snapshot.totalCount;
        }
        for (int i = 0; i < snapshot.accounts.size(); i++) {
            XDeletedDialogsHelper.SelfAccountInfo acc = snapshot.accounts.get(i);
            if (acc.userId == selectedSelfUserId) {
                return acc.count;
            }
        }
        return snapshot.entries.size();
    }

    private void showAccountPicker() {
        Context context = getParentActivity();
        if (context == null) return;
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Long> ids = new ArrayList<>();

        labels.add(LocaleController.formatString(
                R.string.XModsDeletedAllAccountsWithCount,
                snapshot.totalCount
        ));
        ids.add(0L);

        for (int i = 0; i < snapshot.accounts.size(); i++) {
            XDeletedDialogsHelper.SelfAccountInfo acc = snapshot.accounts.get(i);
            labels.add(acc.getShortLabel() + " (" + acc.count + ")");
            ids.add(acc.userId);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(getString(R.string.XModsDeletedSelectAccount));
        builder.setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
            if (which >= 0 && which < ids.size()) {
                selectedSelfUserId = ids.get(which);
                reloadData();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void showEntryActions(XDeletedDialogsHelper.DeletedDialogEntry entry) {
        Context context = getParentActivity();
        if (context == null) return;

        ArrayList<String> items = new ArrayList<>();
        ArrayList<Integer> actions = new ArrayList<>();

        boolean canOpenHere = entry.accountSlot == currentAccount;
        if (canOpenHere) {
            items.add(getString(R.string.XModsDeletedOpenChat));
            actions.add(1);
        }
        items.add(getString(R.string.XModsDeletedCopyDialogId));
        actions.add(2);
        items.add(getString(R.string.XModsDeletedCopyAccountId));
        actions.add(3);
        items.add(getString(R.string.XModsDeletedRemoveEntry));
        actions.add(4);

        StringBuilder msg = new StringBuilder();
        msg.append(entry.typeLabel);
        if (!TextUtils.isEmpty(entry.username)) {
            msg.append(" • @").append(entry.username);
        }
        msg.append("\n").append(LocaleController.formatString(R.string.XModsDeletedDialogIdLine, entry.dialogId));
        msg.append("\n").append(LocaleController.formatString(R.string.XModsDeletedOwnerAccountLine, entry.selfLabel, entry.selfUserId));
        if (entry.entityCreateDate > 0) {
            msg.append("\n").append(LocaleController.formatString(R.string.XModsDeletedDateLine, formatTimestamp(entry.entityCreateDate)));
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(entry.title);
        builder.setMessage(msg.toString());
        builder.setItems(items.toArray(new CharSequence[0]), (d, which) -> {
            int action = actions.get(which);
            if (action == 1) {
                openChat(entry);
            } else if (action == 2) {
                AndroidUtilities.addToClipboard(String.valueOf(entry.dialogId));
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
            } else if (action == 3) {
                AndroidUtilities.addToClipboard(String.valueOf(entry.selfUserId));
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
            } else if (action == 4) {
                XDeletedDialogsHelper.removeDeletedDialogEntryAsync(entry, () -> {
                    if (isFinishing()) return;
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.XModsDeletedRemovedEntry)).show();
                    reloadData();
                });
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void openChat(XDeletedDialogsHelper.DeletedDialogEntry entry) {
        Bundle args = new Bundle();
        long dialogId = entry.dialogId;
        if (DialogObject.isUserDialog(dialogId)) {
            args.putLong("user_id", dialogId);
        } else if (DialogObject.isChatDialog(dialogId)) {
            args.putLong("chat_id", -dialogId);
        } else if (DialogObject.isEncryptedDialog(dialogId)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
        } else {
            return;
        }
        if (MessagesController.getInstance(currentAccount).checkCanOpenChat(args, this)) {
            presentFragment(new ChatActivity(args));
        }
    }

    private void confirmClearCurrent() {
        Context context = getParentActivity();
        if (context == null) return;
        int count = getSelectedAccountCount();
        String scopeLabel = getSelectedAccountLabel();
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(getString(R.string.XModsDeletedClearTitle));
        builder.setMessage(LocaleController.formatString(R.string.XModsDeletedClearConfirm, scopeLabel, count));
        builder.setPositiveButton(getString(R.string.OK), (d, w) -> XDeletedDialogsHelper.clearDeletedDialogsForUserAsync(selectedSelfUserId, cleared -> {
            if (isFinishing()) return;
            BulletinFactory.of(this).createSimpleBulletin(
                    R.raw.info,
                    LocaleController.formatString(R.string.XModsDeletedClearedCount, cleared)
            ).show();
            reloadData();
        }));
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        View positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (positive instanceof TextView tv) {
            tv.setTextColor(Theme.getColor(Theme.key_text_RedRegular, resourceProvider));
        }
    }

    private String formatTimestamp(int unixSeconds) {
        if (unixSeconds <= 0) {
            return "";
        }
        synchronized (dateFormat) {
            return dateFormat.format(new Date(unixSeconds * 1000L));
        }
    }

    private String buildEntryDetail(XDeletedDialogsHelper.DeletedDialogEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append(entry.typeLabel);
        if (!TextUtils.isEmpty(entry.username)) {
            sb.append(" • @").append(entry.username);
        }
        sb.append(" • ").append(entry.dialogId);
        if (selectedSelfUserId == 0) {
            sb.append("\n").append(entry.selfLabel);
        }
        if (entry.entityCreateDate > 0) {
            sb.append(selectedSelfUserId == 0 ? " • " : "\n").append(formatTimestamp(entry.entityCreateDate));
        }
        return sb.toString();
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private final Context mContext;

        ListAdapter(Context context) {
            mContext = context;
        }

        @Override
        public int getItemCount() {
            // 0: filter header, 1: account filter row, 2: shadow, 3: list header, 4..: entries or empty/loading info
            return 4 + (filteredEntries.isEmpty() ? 1 : filteredEntries.size());
        }

        @Override
        public int getItemViewType(int position) {
            if (position == 0 || position == 3) return VIEW_TYPE_HEADER;
            if (position == 1) return VIEW_TYPE_ACCOUNT_FILTER;
            if (position == 2) return VIEW_TYPE_SHADOW;
            if (filteredEntries.isEmpty()) return VIEW_TYPE_INFO;
            return VIEW_TYPE_ENTRY;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int type = holder.getItemViewType();
            return type == VIEW_TYPE_ACCOUNT_FILTER || type == VIEW_TYPE_ENTRY;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            if (viewType == VIEW_TYPE_HEADER) {
                view = new HeaderCell(mContext, resourceProvider);
                view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourceProvider));
            } else if (viewType == VIEW_TYPE_ACCOUNT_FILTER) {
                view = new TextSettingsCell(mContext, resourceProvider);
                view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourceProvider));
            } else if (viewType == VIEW_TYPE_SHADOW) {
                view = new ShadowSectionCell(mContext, resourceProvider);
            } else if (viewType == VIEW_TYPE_ENTRY) {
                TextDetailSettingsCell cell = new TextDetailSettingsCell(mContext, resourceProvider);
                cell.setMultilineDetail(true);
                cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourceProvider));
                view = cell;
            } else {
                view = new TextInfoPrivacyCell(mContext, resourceProvider);
            }
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            int type = holder.getItemViewType();
            if (type == VIEW_TYPE_HEADER) {
                HeaderCell header = (HeaderCell) holder.itemView;
                if (position == 0) {
                    header.setText(getString(R.string.XModsDeletedSelfAccountsHeader));
                } else {
                    header.setText(LocaleController.formatString(
                            R.string.XModsDeletedUsersHeader,
                            filteredEntries.size()
                    ));
                }
            } else if (type == VIEW_TYPE_ACCOUNT_FILTER) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                cell.setTextAndValue(
                        getSelectedAccountLabel(),
                        loaded ? String.valueOf(getSelectedAccountCount()) : "...",
                        false
                );
            } else if (type == VIEW_TYPE_ENTRY) {
                TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                int index = position - 4;
                XDeletedDialogsHelper.DeletedDialogEntry entry = filteredEntries.get(index);
                cell.setTextAndValue(entry.title, buildEntryDetail(entry), index < filteredEntries.size() - 1);
            } else if (type == VIEW_TYPE_INFO) {
                TextInfoPrivacyCell info = (TextInfoPrivacyCell) holder.itemView;
                if (!loaded) {
                    info.setText(getString(R.string.Loading));
                } else {
                    info.setText(getString(R.string.XModsDeletedViewerEmpty));
                }
            }
        }
    }
}
