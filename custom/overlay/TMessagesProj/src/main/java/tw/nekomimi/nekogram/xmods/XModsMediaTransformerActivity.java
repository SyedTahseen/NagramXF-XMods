package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.Locale;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextInput;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;
import tw.nekomimi.nekogram.utils.AndroidUtil;

@SuppressLint("NotifyDataSetChanged")
public class XModsMediaTransformerActivity extends BaseNekoXSettingsActivity {

    private final CellGroup cellGroup = new CellGroup(this);
    private ListAdapter listAdapter;

    private final AbstractConfigCell headerOverlays = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsMTRoundOverlays)));
    private final AbstractConfigCell blurEnabledRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.mtBlurEnabled));
    private final AbstractConfigCell vignetteColorRow = cellGroup.appendCell(new ConfigCellTextInput(
            getString(R.string.xmodsMTVignetteColor),
            XModsConfig.mtVignetteColor,
            "#000000",
            null,
            XModsConfig::sanitizeHex
    ));
    private final AbstractConfigCell vignetteAlphaRow = cellGroup.appendCell(new ConfigCellTextInput(
            getString(R.string.xmodsMTVignetteAlpha),
            XModsConfig.mtVignetteAlpha,
            "0 - 100",
            () -> showIntDialog(getString(R.string.xmodsMTVignetteAlpha), XModsConfig.mtVignetteAlpha, 0, 100, this::refreshAlphaRow)
    ));
    private final AbstractConfigCell planeEnabledRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.mtPlaneEnabled));
    private final AbstractConfigCell textEnabledRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.mtTextEnabled));
    private final AbstractConfigCell dividerOverlays = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerCrop = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsMTRoundCrop)));
    private final AbstractConfigCell cropHRow = cellGroup.appendCell(new ConfigCellTextInput(
            getString(R.string.xmodsMTCropH),
            XModsConfig.mtCropH,
            "0 - 100",
            () -> showFloatDialog(getString(R.string.xmodsMTCropH), XModsConfig.mtCropH, 0f, 100f, this::refreshCropHRows)
    ));
    private final AbstractConfigCell cropVRow = cellGroup.appendCell(new ConfigCellTextInput(
            getString(R.string.xmodsMTCropV),
            XModsConfig.mtCropV,
            "0 - 100",
            () -> showFloatDialog(getString(R.string.xmodsMTCropV), XModsConfig.mtCropV, 0f, 100f, this::refreshCropVRows)
    ));
    private final AbstractConfigCell dividerCrop = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerVoice = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsMTVoiceSection)));
    private final AbstractConfigCell waveformEnabledRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.mtVoiceWaveformEnabled));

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

    private void refreshAlphaRow() {
        int idx = cellGroup.rows.indexOf(vignetteAlphaRow);
        if (listAdapter != null && idx >= 0) listAdapter.notifyItemChanged(idx);
    }

    private void refreshCropHRows() {
        int idx = cellGroup.rows.indexOf(cropHRow);
        if (listAdapter != null && idx >= 0) listAdapter.notifyItemChanged(idx);
    }

    private void refreshCropVRows() {
        int idx = cellGroup.rows.indexOf(cropVRow);
        if (listAdapter != null && idx >= 0) listAdapter.notifyItemChanged(idx);
    }

    private void showIntDialog(String title, XModsConfig.XConfigItem item, int min, int max, Runnable onSaved) {
        Context context = getParentActivity();
        if (context == null) return;
        EditTextBoldCursor editText = createNumericEditText(context, String.valueOf(item.Int()), min + " - " + max, false);
        showEditDialog(context, title, editText, () -> {
            int val = Integer.parseInt(editText.getText().toString().trim());
            if (val < min || val > max) throw new IllegalArgumentException();
            item.setConfigInt(val);
            onSaved.run();
        });
    }

    private void showFloatDialog(String title, XModsConfig.XConfigItem item, float min, float max, Runnable onSaved) {
        Context context = getParentActivity();
        if (context == null) return;
        EditTextBoldCursor editText = createNumericEditText(context, String.format(Locale.US, "%.1f", item.Float()), min + " - " + max, true);
        showEditDialog(context, title, editText, () -> {
            float val = Float.parseFloat(editText.getText().toString().trim());
            if (val < min || val > max) throw new IllegalArgumentException();
            item.setConfigFloat(val);
            onSaved.run();
        });
    }

    private EditTextBoldCursor createNumericEditText(Context context, String value, String hint, boolean decimal) {
        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        editText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        editText.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, resourcesProvider));
        editText.setHandlesColor(Theme.getColor(Theme.key_chat_TextSelectionCursor, resourcesProvider));
        editText.setInputType(InputType.TYPE_CLASS_NUMBER | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        editText.setBackground(null);
        editText.setLineColors(
                Theme.getColor(Theme.key_windowBackgroundWhiteInputField, resourcesProvider),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider),
                Theme.getColor(Theme.key_text_RedRegular, resourcesProvider)
        );
        editText.setPadding(0, 0, 0, dp(6));
        editText.setText(value);
        editText.setHint(hint);
        editText.setSelection(editText.length());
        return editText;
    }

    private void showEditDialog(Context context, String title, EditTextBoldCursor editText, Runnable saver) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(title);
        LinearLayout ll = new LinearLayout(context);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, dp(16), 0, dp(16), 0));
        builder.setView(ll);
        builder.setPositiveButton(getString(R.string.OK), null);
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                saver.run();
                dialog.dismiss();
            } catch (Exception e) {
                AndroidUtil.showInputError(editText);
            }
        }));
        showDialog(dialog);
        AndroidUtilities.runOnUIThread(() -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        }, 120);
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        protected void onBindDefaultViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            AbstractConfigCell cell = cellGroup.rows.get(position);
            if (holder.itemView instanceof TextSettingsCell tsc) {
                if (cell == vignetteColorRow) {
                    tsc.setTextAndValue(getString(R.string.xmodsMTVignetteColor), XModsConfig.getVignetteHex(), cellGroup.needSetDivider(cell));
                } else if (cell == vignetteAlphaRow) {
                    tsc.setTextAndValue(getString(R.string.xmodsMTVignetteAlpha), XModsConfig.getVignetteAlpha() + "%", cellGroup.needSetDivider(cell));
                } else if (cell == cropHRow) {
                    tsc.setTextAndValue(getString(R.string.xmodsMTCropH), String.format(Locale.US, "%.0f%%", XModsConfig.getCropH()), cellGroup.needSetDivider(cell));
                } else if (cell == cropVRow) {
                    tsc.setTextAndValue(getString(R.string.xmodsMTCropV), String.format(Locale.US, "%.0f%%", XModsConfig.getCropV()), cellGroup.needSetDivider(cell));
                }
            }
        }
    }
}
