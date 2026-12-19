package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;

import java.io.InputStream;
import java.io.OutputStream;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellText;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;

@SuppressLint("NotifyDataSetChanged")
public class XModsUserInfoActivity extends BaseNekoXSettingsActivity {

    private static final int REQ_EXPORT_BACKUP = 19911;
    private static final int REQ_IMPORT_BACKUP = 19912;

    private final CellGroup cellGroup = new CellGroup(this);
    private ListAdapter listAdapter;

    private final AbstractConfigCell headerRow = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.XModsUserInfoManage)));
    private final AbstractConfigCell enabledRow = cellGroup.appendCell(new ConfigCellTextCheck(XModsConfig.userInfoSaverEnabled, getString(R.string.xmodsUserInfoSaverEnabledDesc)));
    private final AbstractConfigCell countRow = cellGroup.appendCell(new ConfigCellText("XModsUserInfoSavedCount", () -> {}) {
        @Override
        public boolean isEnabled() {
            return false;
        }

        @Override
        public String getTitle() {
            return getString(R.string.XModsUserInfoSavedCount);
        }
    });
    private final AbstractConfigCell dividerRow = cellGroup.appendCell(new ConfigCellDivider());

    private final AbstractConfigCell exportRow = cellGroup.appendCell(new ConfigCellText("XModsUserInfoBackup", this::startBackupExport) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsUserInfoBackup);
        }
    });
    private final AbstractConfigCell importRow = cellGroup.appendCell(new ConfigCellText("XModsUserInfoRestore", this::startBackupImport) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsUserInfoRestore);
        }
    });
    private final AbstractConfigCell clearRow = cellGroup.appendCell(new ConfigCellText("XModsUserInfoClear", this::confirmClear) {
        @Override
        public String getTitle() {
            return getString(R.string.XModsUserInfoClear);
        }
    });

    public XModsUserInfoActivity() {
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
        return "xmods_userinfo";
    }

    @Override
    public String getTitle() {
        return getString(R.string.XModsUserInfoManage);
    }

    @Override
    public int getDrawable() {
        return R.drawable.msg_contact;
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        setupDefaultListeners();
        return view;
    }

    private void startBackupExport() {
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_TITLE, "xmods_user_info_backup.zlib");
            startActivityForResult(intent, REQ_EXPORT_BACKUP);
        } catch (Exception e) {
            FileLog.e(e);
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.XModsUserInfoBackupFailed)).show();
        }
    }

    private void startBackupImport() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQ_IMPORT_BACKUP);
        } catch (Exception e) {
            FileLog.e(e);
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.XModsUserInfoRestoreFailed)).show();
        }
    }

    private void confirmClear() {
        Context context = getParentActivity();
        if (context == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(getString(R.string.XModsUserInfoClear));
        builder.setMessage(getString(R.string.XModsUserInfoClearConfirm));
        builder.setPositiveButton(getString(R.string.OK), (d, w) -> {
            XUserInfoSaver.clearAll();
            if (listAdapter != null) {
                listAdapter.notifyDataSetChanged();
            }
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.XModsUserInfoCleared)).show();
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        super.onActivityResultFragment(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Context context = getParentActivity();
        if (context == null) return;
        final Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_BACKUP) {
            Utilities.globalQueue.postRunnable(() -> {
                try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new IllegalStateException("Null stream");
                    int count = XUserInfoSaver.exportBackup(out);
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!isFinishing()) {
                            BulletinFactory.of(this).createSimpleBulletin(
                                    R.raw.ic_save_to_gallery,
                                    LocaleController.formatString(R.string.XModsUserInfoBackupSuccess, count)
                            ).show();
                        }
                    });
                } catch (Exception e) {
                    FileLog.e(e);
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!isFinishing()) {
                            BulletinFactory.of(this).createErrorBulletin(getString(R.string.XModsUserInfoBackupFailed)).show();
                        }
                    });
                }
            });
        } else if (requestCode == REQ_IMPORT_BACKUP) {
            Utilities.globalQueue.postRunnable(() -> {
                try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalStateException("Null stream");
                    int[] counts = XUserInfoSaver.importBackup(in);
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!isFinishing()) {
                            if (listAdapter != null) {
                                listAdapter.notifyDataSetChanged();
                            }
                            BulletinFactory.of(this).createSimpleBulletin(
                                    R.raw.info,
                                    LocaleController.formatString(R.string.XModsUserInfoRestoreSuccess, counts[0], counts[1])
                            ).show();
                        }
                    });
                } catch (Exception e) {
                    FileLog.e(e);
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!isFinishing()) {
                            BulletinFactory.of(this).createErrorBulletin(getString(R.string.XModsUserInfoRestoreFailed)).show();
                        }
                    });
                }
            });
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
                if (cell == clearRow) {
                    tsc.setTextColor(Theme.getColor(Theme.key_text_RedRegular, resourcesProvider));
                } else {
                    tsc.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
                    if (cell == countRow) {
                        tsc.setTextAndValue(
                                getString(R.string.XModsUserInfoSavedCount),
                                String.valueOf(XUserInfoSaver.getSavedCount()),
                                cellGroup.needSetDivider(cell)
                        );
                    }
                }
            }
        }
    }
}
