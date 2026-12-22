package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.RecyclerListView;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellText;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;

@SuppressLint("NotifyDataSetChanged")
public class XModsDeletedDialogsActivity extends BaseNekoXSettingsActivity {

    private final CellGroup cellGroup = new CellGroup(this);
    private ListAdapter listAdapter;
    private boolean statsLoaded = false;
    private int totalDeletedCount = 0;
    private int accountsWithDataCount = 0;

    private final AbstractConfigCell headerViewer = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsDeletedViewerSection)));
    private final AbstractConfigCell viewListRow = cellGroup.appendCell(new ConfigCellText("XModsDeletedViewerTitle", () -> presentFragment(new XModsDeletedDialogsListActivity())) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsDeletedViewerTitle);
        }
    });
    private final AbstractConfigCell dividerViewer = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerAppearance = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsDeletedAppearanceSection)));
    private final AbstractConfigCell hideLastMsgRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.deletedDialogsHideLastMsg, getString(R.string.xmodsDeletedDialogsHideLastMsgDesc)));
    private final AbstractConfigCell dimRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.deletedDialogsDimRow, getString(R.string.xmodsDeletedDialogsDimRowDesc)));
    private final AbstractConfigCell dividerAppearance = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerForwardSafety = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsDeletedSafetySection)));
    private final AbstractConfigCell hideInForwardRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.deletedDialogsHideInForward, getString(R.string.xmodsDeletedDialogsHideInForwardDesc)));
    private final AbstractConfigCell confirmForwardRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.deletedDialogsConfirmForward, getString(R.string.xmodsDeletedDialogsConfirmForwardDesc)));

    public XModsDeletedDialogsActivity() {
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
        return "xmods_deleted";
    }

    @Override
    public String getTitle() {
        return getString(R.string.XModsDeletedDialogs);
    }

    @Override
    public int getDrawable() {
        return R.drawable.msg_delete;
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        setupDefaultListeners();
        refreshSummary();
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshSummary();
    }

    private void refreshSummary() {
        XDeletedDialogsHelper.loadDeletedDialogsSnapshotAsync(currentAccount, 0, snapshot -> {
            totalDeletedCount = snapshot.totalCount;
            accountsWithDataCount = snapshot.accountsWithDataCount;
            statsLoaded = true;
            if (listAdapter != null && !isFinishing()) {
                listAdapter.notifyDataSetChanged();
            }
        });
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.dialogsNeedReload);
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        protected void onBindDefaultViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            AbstractConfigCell cell = cellGroup.rows.get(position);
            if (cell == viewListRow && holder.itemView instanceof TextSettingsCell tsc) {
                String value = statsLoaded
                        ? LocaleController.formatString(R.string.XModsDeletedSummaryBadge, totalDeletedCount, accountsWithDataCount)
                        : "...";
                tsc.setTextAndValue(getString(R.string.XModsDeletedViewerTitle), value, cellGroup.needSetDivider(cell));
            }
        }
    }
}
