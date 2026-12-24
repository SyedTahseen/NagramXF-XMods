package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.View;

import org.telegram.messenger.R;
import org.telegram.ui.Components.RecyclerListView;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellSelectBox;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;

@SuppressLint("NotifyDataSetChanged")
public class XModsMediaTransformerActivity extends BaseNekoXSettingsActivity {

    private final CellGroup cellGroup = new CellGroup(this);
    private ListAdapter listAdapter;

    private final AbstractConfigCell headerRound = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsMTRoundSection)));
    private final AbstractConfigCell roundSizeRow = cellGroup.appendCell(new ConfigCellSelectBox("XModsMTRoundSize",
            XModsConfig.mtRoundSize, new String[]{"240p", "384p", "480p", "640p"}, null));
    private final AbstractConfigCell dividerRound = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerVoice = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsMTVoiceSection)));
    private final AbstractConfigCell voiceBitrateRow = cellGroup.appendCell(new ConfigCellSelectBox("XModsMTVoiceBitrate",
            XModsConfig.mtVoiceBitrate, new String[]{"32 kbit/s", "64 kbit/s", "96 kbit/s", "128 kbit/s"}, null));

    public XModsMediaTransformerActivity() {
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
        return "xmods_mt";
    }

    @Override
    public String getTitle() {
        return getString(R.string.XModsMediaTransformerSettings);
    }

    @Override
    public int getDrawable() {
        return R.drawable.msg_video;
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        setupDefaultListeners();
        return view;
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }
    }
}
