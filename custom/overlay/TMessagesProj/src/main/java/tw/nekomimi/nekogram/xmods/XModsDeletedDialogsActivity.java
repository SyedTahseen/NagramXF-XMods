package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.View;

import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.Components.RecyclerListView;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;

@SuppressLint("NotifyDataSetChanged")
public class XModsDeletedDialogsActivity extends BaseNekoXSettingsActivity {

    private final CellGroup cellGroup = new CellGroup(this);
    private ListAdapter listAdapter;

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
        return view;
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
    }
}
