package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.DisplayMetrics;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LaunchActivity;

import tw.nekomimi.nekogram.helpers.AppRestartHelper;

public final class XDisplayScale {

    // Limited range, so the settings screen always stays usable
    private static final int[] CHOICES = {70, 80, 85, 90, 95, 100, 105, 110, 115, 120, 130};

    private XDisplayScale() {
    }

    // Read directly from preferences: this runs during AndroidUtilities start-up,
    // before it is safe to load XModsConfig
    private static int percent(Context context) {
        try {
            int value = context.getSharedPreferences("xmods_config", Context.MODE_PRIVATE).getInt("xmodsDisplayScale", 100);
            return Math.max(70, Math.min(130, value));
        } catch (Exception e) {
            return 100;
        }
    }

    public static void apply(Context context) {
        if (context == null) return;
        int percent = percent(context);
        if (percent == 100) return;
        apply(context.getResources(), percent);
        Context app = ApplicationLoader.applicationContext;
        if (app != null && app != context) {
            apply(app.getResources(), percent);
        }
    }

    @SuppressWarnings("deprecation")
    private static void apply(Resources resources, int percent) {
        try {
            // Resources.getSystem() keeps the phone's own density, so repeated calls never compound
            int target = Math.round(Resources.getSystem().getDisplayMetrics().densityDpi * percent / 100f);
            Configuration current = resources.getConfiguration();
            if (current.densityDpi == target && resources.getDisplayMetrics().densityDpi == target) {
                return;
            }
            Configuration config = new Configuration(current);
            if (config.densityDpi > 0 && config.densityDpi != target) {
                float ratio = config.densityDpi / (float) target;
                config.screenWidthDp = Math.round(config.screenWidthDp * ratio);
                config.screenHeightDp = Math.round(config.screenHeightDp * ratio);
                // smallestScreenWidthDp is left alone so phones do not switch to the tablet layout
            }
            config.densityDpi = target;
            DisplayMetrics metrics = resources.getDisplayMetrics();
            float fontScale = config.fontScale;
            metrics.densityDpi = target;
            metrics.density = target / 160f;
            metrics.scaledDensity = metrics.density * fontScale;
            resources.updateConfiguration(config, metrics);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // Converts a dp size to pixels using the density that belongs to that configuration
    public static float toPx(Configuration configuration, int dp, float fallbackDensity) {
        float density = configuration.densityDpi > 0 ? configuration.densityDpi / 160f : fallbackDensity;
        return dp * density;
    }

    public static int current() {
        XModsConfig.ensureLoaded();
        return XModsConfig.displayScale.Int();
    }

    public static void showPicker(BaseFragment fragment) {
        Context context = fragment.getParentActivity();
        if (context == null) return;
        CharSequence[] labels = new CharSequence[CHOICES.length];
        for (int i = 0; i < CHOICES.length; i++) {
            labels[i] = CHOICES[i] + "%" + (CHOICES[i] == current() ? "  ✓" : "");
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(getString(R.string.XModsDisplaySize));
        builder.setItems(labels, (dialog, which) -> {
            if (CHOICES[which] == current()) return;
            XModsConfig.displayScale.setConfigInt(CHOICES[which]);
            // commit, not apply: the value must be on disk before the process restarts
            XModsConfig.getPreferences().edit().putInt("xmodsDisplayScale", CHOICES[which]).commit();
            askRestart(fragment);
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    private static void askRestart(BaseFragment fragment) {
        Context context = fragment.getParentActivity();
        if (context == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(getString(R.string.XModsDisplaySize));
        builder.setMessage(getString(R.string.XModsDisplaySizeRestart));
        builder.setPositiveButton(getString(R.string.OK), (dialog, which) ->
                AppRestartHelper.triggerRebirth(context, new Intent(context, LaunchActivity.class)));
        builder.setNegativeButton(getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }
}
