package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellText;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;
import xyz.nextalone.nagram.NaConfig;

@SuppressLint("NotifyDataSetChanged")
public class XModsSpyModeActivity extends BaseNekoXSettingsActivity {

    private final CellGroup cellGroup = new CellGroup(this);
    private ListAdapter listAdapter;
    private XSpyModeHelper.CategoryStats stats = new XSpyModeHelper.CategoryStats();
    private XSpyModeHelper.AccountBreakdownResult accountBreakdown = new XSpyModeHelper.AccountBreakdownResult();
    private boolean statsLoaded = false;
    private boolean accountsLoaded = false;

    // Master switches synced directly with AyuMoments -> Spy Settings (NaConfig)
    private final AbstractConfigCell headerMaster = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSpyMasterSection)));
    private final AbstractConfigCell saveLastSeenRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getSaveLocalLastSeen()));
    private final AbstractConfigCell saveReadDateRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getSaveReadDate()));
    private final AbstractConfigCell saveDeletedRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getEnableSaveDeletedMessages()));
    private final AbstractConfigCell saveEditsRow = cellGroup.appendCell(new ConfigCellTextCheck(NaConfig.INSTANCE.getEnableSaveEditsHistory()));
    private final AbstractConfigCell dividerMaster = cellGroup.appendCell(new ConfigCellDivider());

    // Granular chat-type filters applied across ALL AyuMoments Spy features above
    private final AbstractConfigCell headerFilters = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSpyTrackSection)));
    private final AbstractConfigCell privateToggleRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.spyPrivateChats, getString(R.string.xmodsSpyPrivateChatsDesc)));
    private final AbstractConfigCell botsToggleRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.spyBots, getString(R.string.xmodsSpyBotsDesc)));
    private final AbstractConfigCell groupsToggleRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.spyGroups, getString(R.string.xmodsSpyGroupsDesc)));
    private final AbstractConfigCell channelsToggleRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.spyChannels, getString(R.string.xmodsSpyChannelsDesc)));
    private final AbstractConfigCell dividerFilters = cellGroup.appendCell(new ConfigCellDivider());

    // Category-wise clear across ALL AyuMoments tables (preserves RegexFilter rules)
    private final AbstractConfigCell headerClear = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSpyClearSection)));
    private final AbstractConfigCell accountsRow = cellGroup.appendCell(new ConfigCellText("XModsSpySelfAccounts", this::showAccountBreakdownDialog) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsSpySelfAccounts);
        }
    });
    private final AbstractConfigCell clearPrivateRow = cellGroup.appendCell(new ConfigCellText("XModsSpyClearPrivate", () -> confirmClearCategory(XSpyModeHelper.CATEGORY_PRIVATE, R.string.XModsSpyClearPrivate)) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsSpyClearPrivate);
        }
    });
    private final AbstractConfigCell clearBotsRow = cellGroup.appendCell(new ConfigCellText("XModsSpyClearBots", () -> confirmClearCategory(XSpyModeHelper.CATEGORY_BOT, R.string.XModsSpyClearBots)) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsSpyClearBots);
        }
    });
    private final AbstractConfigCell clearGroupsRow = cellGroup.appendCell(new ConfigCellText("XModsSpyClearGroups", () -> confirmClearCategory(XSpyModeHelper.CATEGORY_GROUP, R.string.XModsSpyClearGroups)) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsSpyClearGroups);
        }
    });
    private final AbstractConfigCell clearChannelsRow = cellGroup.appendCell(new ConfigCellText("XModsSpyClearChannels", () -> confirmClearCategory(XSpyModeHelper.CATEGORY_CHANNEL, R.string.XModsSpyClearChannels)) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsSpyClearChannels);
        }
    });
    private final AbstractConfigCell clearUnknownRow = cellGroup.appendCell(new ConfigCellText("XModsSpyClearUnknown", () -> confirmClearCategory(XSpyModeHelper.CATEGORY_UNKNOWN, R.string.XModsSpyClearUnknown)) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsSpyClearUnknown);
        }
    });
    private final AbstractConfigCell clearLastSeenRow = cellGroup.appendCell(new ConfigCellText("XModsSpyClearLastSeen", this::confirmClearLastSeen) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsSpyClearLastSeen);
        }
    });
    private final AbstractConfigCell dividerClearAll = cellGroup.appendCell(new ConfigCellDivider());
    private final AbstractConfigCell clearAllRow = cellGroup.appendCell(new ConfigCellText("XModsSpyClearAll", this::confirmClearAll) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsSpyClearAll);
        }
    });

    public XModsSpyModeActivity() {
        XModsConfig.ensureLoaded();
        addRowsToMap(cellGroup);
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    protected CellGroup getCellGroup() {
        return cellGroup;
    }

    @Override
    protected RecyclerListView.SelectionAdapter getListAdapter() {
        return listAdapter;
    }

    @Override
    protected String getSettingsPrefix() {
        return "xmods_spy";
    }

    @Override
    public String getTitle() {
        return getString(R.string.XModsSpyMode);
    }

    @Override
    public int getDrawable() {
        return R.drawable.msg_secret;
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        setupDefaultListeners();
        refreshStats();
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshStats();
    }

    private void refreshStats() {
        XSpyModeHelper.loadStatsAsync(currentAccount, loaded -> {
            stats = loaded;
            statsLoaded = true;
            if (listAdapter != null && !isFinishing()) {
                listAdapter.notifyDataSetChanged();
            }
        });
        XSpyModeHelper.loadAccountBreakdownAsync(result -> {
            accountBreakdown = result;
            accountsLoaded = true;
            if (listAdapter != null && !isFinishing()) {
                listAdapter.notifyDataSetChanged();
            }
        });
    }

    private void showAccountBreakdownDialog() {
        Context context = getParentActivity();
        if (context == null) return;
        StringBuilder sb = new StringBuilder();
        if (accountBreakdown.accounts.isEmpty()) {
            sb.append(getString(R.string.XModsSpyNoAccountData));
        } else {
            for (int i = 0; i < accountBreakdown.accounts.size(); i++) {
                XSpyModeHelper.AccountSpyStats item = accountBreakdown.accounts.get(i);
                if (i > 0) sb.append("\n\n");
                sb.append(item.account.getShortLabel())
                        .append("\n")
                        .append(LocaleController.formatString(
                                R.string.XModsSpyAccountLine,
                                item.account.userId,
                                item.total(),
                                item.readCount,
                                item.deletedMsgsCount,
                                item.editedMsgsCount,
                                item.deletedDialogsCount
                        ));
            }
        }
        sb.append("\n\n").append(LocaleController.formatString(R.string.XModsSpySharedLastSeenNote, accountBreakdown.lastSeenSharedTotal));

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(getString(R.string.XModsSpySelfAccounts));
        builder.setMessage(sb.toString());
        builder.setPositiveButton(getString(R.string.OK), null);
        builder.setNeutralButton(getString(R.string.XModsDeletedViewerTitle), (d, w) -> presentFragment(new XModsDeletedDialogsListActivity()));
        showDialog(builder.create());
    }

    private void confirmClearCategory(int category, int titleRes) {
        Context context = getParentActivity();
        if (context == null) return;
        XSpyModeHelper.CategoryBreakdown b = stats.getForCategory(category);
        String label = getString(titleRes);
        String message = LocaleController.formatString(
                R.string.XModsSpyClearBreakdown,
                label,
                b.total(),
                b.readCount,
                b.deletedMsgsCount,
                b.editedMsgsCount,
                b.deletedDialogsCount,
                b.lastSeenCount
        );
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(label);
        builder.setMessage(message);
        builder.setPositiveButton(getString(R.string.OK), (d, w) -> XSpyModeHelper.clearCategoryAsync(currentAccount, category, cleared -> {
            if (isFinishing()) return;
            BulletinFactory.of(this).createSimpleBulletin(
                    R.raw.info,
                    LocaleController.formatString(R.string.XModsSpyClearedCount, cleared)
            ).show();
            refreshStats();
        }));
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void confirmClearLastSeen() {
        Context context = getParentActivity();
        if (context == null) return;
        String label = getString(R.string.XModsSpyClearLastSeen);
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(label);
        builder.setMessage(LocaleController.formatString(R.string.XModsSpyClearConfirm, label, stats.lastSeenTotal));
        builder.setPositiveButton(getString(R.string.OK), (d, w) -> XSpyModeHelper.clearLastSeenAsync(cleared -> {
            if (isFinishing()) return;
            BulletinFactory.of(this).createSimpleBulletin(
                    R.raw.info,
                    LocaleController.formatString(R.string.XModsSpyClearedCount, cleared)
            ).show();
            refreshStats();
        }));
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void confirmClearAll() {
        Context context = getParentActivity();
        if (context == null) return;
        int total = stats.getTotalAll();
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(getString(R.string.XModsSpyClearAll));
        builder.setMessage(LocaleController.formatString(R.string.XModsSpyClearAllConfirm, total));
        builder.setPositiveButton(getString(R.string.OK), (d, w) -> XSpyModeHelper.clearAllSpyDataAsync(currentAccount, cleared -> {
            if (isFinishing()) return;
            BulletinFactory.of(this).createSimpleBulletin(
                    R.raw.info,
                    LocaleController.formatString(R.string.XModsSpyClearedCount, cleared)
            ).show();
            refreshStats();
        }));
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        View positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (positive instanceof android.widget.TextView tv) {
            tv.setTextColor(Theme.getColor(Theme.key_text_RedRegular, resourceProvider));
        }
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        protected void onBindDefaultViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            AbstractConfigCell cell = cellGroup.rows.get(position);
            if (holder.itemView instanceof TextSettingsCell tsc) {
                if (cell == clearAllRow) {
                    tsc.setTextAndValue(
                            getString(R.string.XModsSpyClearAll),
                            statsLoaded ? String.valueOf(stats.getTotalAll()) : "...",
                            cellGroup.needSetDivider(cell)
                    );
                    tsc.setTextColor(Theme.getColor(Theme.key_text_RedRegular, resourceProvider));
                } else {
                    tsc.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourceProvider));
                    String value = statsLoaded ? null : "...";
                    String title = null;
                    if (cell == accountsRow) {
                        title = getString(R.string.XModsSpySelfAccounts);
                        value = accountsLoaded
                                ? LocaleController.formatString(R.string.XModsSpyAccountsBadge, accountBreakdown.accountsWithDataCount)
                                : "...";
                    } else if (cell == clearPrivateRow) {
                        title = getString(R.string.XModsSpyClearPrivate);
                        if (statsLoaded) value = String.valueOf(stats.priv.total());
                    } else if (cell == clearBotsRow) {
                        title = getString(R.string.XModsSpyClearBots);
                        if (statsLoaded) value = String.valueOf(stats.bots.total());
                    } else if (cell == clearGroupsRow) {
                        title = getString(R.string.XModsSpyClearGroups);
                        if (statsLoaded) value = String.valueOf(stats.groups.total());
                    } else if (cell == clearChannelsRow) {
                        title = getString(R.string.XModsSpyClearChannels);
                        if (statsLoaded) value = String.valueOf(stats.channels.total());
                    } else if (cell == clearUnknownRow) {
                        title = getString(R.string.XModsSpyClearUnknown);
                        if (statsLoaded) value = String.valueOf(stats.unknown.total());
                    } else if (cell == clearLastSeenRow) {
                        title = getString(R.string.XModsSpyClearLastSeen);
                        if (statsLoaded) value = String.valueOf(stats.lastSeenTotal);
                    }
                    if (title != null) {
                        tsc.setTextAndValue(title, value, cellGroup.needSetDivider(cell));
                    }
                }
            }
        }
    }
}
