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
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellText;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextInput;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;
import tw.nekomimi.nekogram.utils.AndroidUtil;

@SuppressLint("NotifyDataSetChanged")
public class XModsActivity extends BaseNekoXSettingsActivity {

    private final CellGroup cellGroup = new CellGroup(this);
    private ListAdapter listAdapter;

    private final AbstractConfigCell headerGeneral = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSectionGeneral)));
    private final AbstractConfigCell addToFolderAllTabsRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.addToFolderAllTabs, getString(R.string.xmodsAddToFolderAllTabsDesc)));
    private final AbstractConfigCell classicStoriesHeaderRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.classicStoriesHeader, getString(R.string.xmodsClassicStoriesHeaderDesc)));
    private final AbstractConfigCell msgsDeleterEnabledRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.msgsDeleterEnabled, getString(R.string.xmodsMsgsDeleterEnabledDesc)));
    private final AbstractConfigCell dividerGeneral = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerContacts = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSectionContacts)));
    private final AbstractConfigCell alwaysShowNameInChatRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.alwaysShowNameInChat, getString(R.string.xmodsAlwaysShowNameInChatDesc)));
    private final AbstractConfigCell contactStatusMutualRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.contactStatusMutual, getString(R.string.xmodsContactStatusMutualDesc)));
    private final AbstractConfigCell contactStatusCountryRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.contactStatusCountry, getString(R.string.xmodsContactStatusCountryDesc)));
    private final AbstractConfigCell dividerContacts = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerForwarding = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSectionForwarding)));
    private final AbstractConfigCell delayForwardEnabledRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.delayForwardEnabled, getString(R.string.xmodsDelayForwardEnabledDesc)));
    private final AbstractConfigCell delayForwardSecondsRow = cellGroup.appendCell(new ConfigCellTextInput(
            getString(R.string.xmodsDelayForwardSeconds),
            XModsConfig.delayForwardSeconds,
            "1 - 3600",
            this::showDelaySecondsDialog
    ));
    private final AbstractConfigCell dividerForwarding = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerNoCalls = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSectionNoCalls)));
    private final AbstractConfigCell noCallsBlockPrivateRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.noCallsBlockPrivate, getString(R.string.xmodsNoCallsBlockPrivateDesc)));
    private final AbstractConfigCell noCallsBlockGroupRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.noCallsBlockGroup, getString(R.string.xmodsNoCallsBlockGroupDesc)));
    private final AbstractConfigCell noCallsHideIconsRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.noCallsHideIcons, getString(R.string.xmodsNoCallsHideIconsDesc)));
    private final AbstractConfigCell noCallsAllowOutgoingRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.noCallsAllowOutgoing, getString(R.string.xmodsNoCallsAllowOutgoingDesc)));
    private final AbstractConfigCell noCallsShowBulletinRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.noCallsShowBulletin));
    private final AbstractConfigCell dividerNoCalls = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerUserInfo = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSectionUserInfo)));
    private final AbstractConfigCell userInfoSaverEnabledRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.userInfoSaverEnabled, getString(R.string.xmodsUserInfoSaverEnabledDesc)));
    private final AbstractConfigCell userInfoManageRow = cellGroup.appendCell(new ConfigCellText("XModsUserInfoManage", () -> presentFragment(new XModsUserInfoActivity())) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsUserInfoManage);
        }
    });
    private final AbstractConfigCell dividerUserInfo = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerMediaTransformer = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSectionMediaTransformer)));
    private final AbstractConfigCell mediaTransformerEnabledRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.mediaTransformerEnabled, getString(R.string.xmodsMediaTransformerEnabledDesc)));
    private final AbstractConfigCell mediaTransformerSettingsRow = cellGroup.appendCell(new ConfigCellText("XModsMediaTransformerSettings", () -> presentFragment(new XModsMediaTransformerActivity())) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsMediaTransformerSettings);
        }
    });
    private final AbstractConfigCell dividerMediaTransformer = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell displaySizeRow = cellGroup.appendCell(new ConfigCellText("XModsDisplaySize", () -> XDisplayScale.showPicker(this)) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsDisplaySize) + ": " + XDisplayScale.current() + "%";
        }
    });
    private final AbstractConfigCell transcribeRow = cellGroup.appendCell(new ConfigCellText("XModsTrTitle", () -> XTranscribeHelper.showSettings(this)) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsTrTitle);
        }
    });
    private final AbstractConfigCell dividerTranscribe = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell headerAyuTools = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsSectionSpyAndDeleted)));
    private final AbstractConfigCell spyModeRow = cellGroup.appendCell(new ConfigCellText("XModsSpyMode", () -> presentFragment(new XModsSpyModeActivity())) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsSpyMode);
        }
    });
    private final AbstractConfigCell deletedDialogsRow = cellGroup.appendCell(new ConfigCellText("XModsDeletedDialogs", () -> presentFragment(new XModsDeletedDialogsActivity())) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsDeletedDialogs);
        }
    });
    private final AbstractConfigCell dividerAyuTools = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell resetRow = cellGroup.appendCell(new ConfigCellText("XModsReset", this::confirmReset) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsReset);
        }
    });

    public XModsActivity() {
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
        return "xmods";
    }

    @Override
    public String getTitle() {
        return getString(R.string.XMods);
    }

    @Override
    public int getDrawable() {
        return R.drawable.baseline_tune_24;
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        setupDefaultListeners();
        return view;
    }

    private void showDelaySecondsDialog() {
        Context context = getParentActivity();
        if (context == null) return;

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(getString(R.string.xmodsDelayForwardSeconds));

        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(LinearLayout.VERTICAL);

        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        editText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourceProvider));
        editText.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, resourceProvider));
        editText.setHandlesColor(Theme.getColor(Theme.key_chat_TextSelectionCursor, resourceProvider));
        editText.setInputType(InputType.TYPE_CLASS_NUMBER);
        editText.setBackground(null);
        editText.setLineColors(
                Theme.getColor(Theme.key_windowBackgroundWhiteInputField, resourceProvider),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourceProvider),
                Theme.getColor(Theme.key_text_RedRegular, resourceProvider)
        );
        editText.setPadding(0, 0, 0, dp(6));
        editText.setText(String.valueOf(XModsConfig.getDelayForwardSeconds()));
        editText.setHint("1 - 3600");
        editText.setSelection(editText.length());
        linearLayout.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, dp(16), 0, dp(16), 0));

        builder.setView(linearLayout);
        builder.setPositiveButton(getString(R.string.OK), null);
        builder.setNegativeButton(getString(R.string.Cancel), null);

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                int seconds = Integer.parseInt(editText.getText().toString().trim());
                if (seconds < 1 || seconds > 3600) {
                    AndroidUtil.showInputError(editText);
                    return;
                }
                XModsConfig.delayForwardSeconds.setConfigInt(seconds);
                int idx = cellGroup.rows.indexOf(delayForwardSecondsRow);
                if (listAdapter != null && idx >= 0) {
                    listAdapter.notifyItemChanged(idx);
                }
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

    private void confirmReset() {
        Context context = getParentActivity();
        if (context == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(getString(R.string.XModsReset));
        builder.setMessage(getString(R.string.XModsResetConfirm));
        builder.setPositiveButton(getString(R.string.OK), (d, w) -> {
            XModsConfig.resetDefaults();
            if (listAdapter != null) {
                listAdapter.notifyDataSetChanged();
            }
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.XModsResetDone)).show();
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        protected void onBindDefaultViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            AbstractConfigCell cell = cellGroup.rows.get(position);
            if (holder.itemView instanceof TextSettingsCell tsc) {
                if (cell == resetRow) {
                    tsc.setTextColor(Theme.getColor(Theme.key_text_RedRegular, resourceProvider));
                } else {
                    tsc.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourceProvider));
                    if (cell == delayForwardSecondsRow) {
                        tsc.setTextAndValue(
                                getString(R.string.xmodsDelayForwardSeconds),
                                XModsConfig.getDelayForwardSeconds() + "s",
                                cellGroup.needSetDivider(cell)
                        );
                    }
                }
            }
        }
    }
}
