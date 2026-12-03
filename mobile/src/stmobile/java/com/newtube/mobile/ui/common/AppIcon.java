package com.newtube.mobile.ui.common;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * MEETUBE(app icon): the launcher icon & home screen label picked in Settings > Customization.
 * Each (icon, label) pair is an {@code activity-alias} of SplashActivity and exactly one is enabled.
 */
public final class AppIcon {
    public static final String DEFAULT = "Default";
    public static final String CLASSIC = "Classic";
    public static final String FANTASY = "Fantasy";
    public static final String GLASS_HEART = "GlassHeart";
    public static final String RUBY = "Ruby";
    public static final String PLAY = "Play";
    public static final String PLAY_DARK = "PlayDark";
    public static final String BLAZE = "Blaze";
    public static final String CHROME = "Chrome";
    public static final String RED_CRT = "RedCrt";
    public static final String PIXEL_PLAY = "PixelPlay";
    public static final String STARRY_NIGHT = "StarryNight";
    public static final String VICE_CITY = "ViceCity";
    public static final String YT_MUSIC = "YtMusic";
    private static final String[] ICONS = {DEFAULT, CLASSIC, FANTASY, GLASS_HEART, RUBY, PLAY, PLAY_DARK, BLAZE,
            RED_CRT, CHROME, PIXEL_PLAY, STARRY_NIGHT, VICE_CITY, YT_MUSIC};

    public static final String LABEL_MEETUBE = "";
    public static final String LABEL_MEETUNE = "_MeeTune";
    public static final String LABEL_YOUTUBE = "_YouTube";
    public static final String LABEL_MUSIC = "_Music";
    public static final String LABEL_YT_MUSIC = "_YTMusic";
    public static final String LABEL_PREMIUM = "_Premium";
    public static final String LABEL_YT_PRO = "_YTPro";
    private static final String[] LABELS = {LABEL_MEETUBE, LABEL_MEETUNE, LABEL_YOUTUBE, LABEL_MUSIC,
            LABEL_YT_MUSIC, LABEL_PREMIUM, LABEL_YT_PRO};

    private static final int[] LAUNCHERS = {R.mipmap.app_icon, R.mipmap.app_icon_classic, R.mipmap.app_icon_fantasy,
            R.mipmap.app_icon_glass_heart, R.mipmap.app_icon_ruby, R.mipmap.app_icon_play,
            R.mipmap.app_icon_play_dark, R.mipmap.app_icon_blaze, R.mipmap.app_icon_red_crt,
            R.mipmap.app_icon_chrome, R.mipmap.app_icon_pixel_play, R.mipmap.app_icon_starry_night,
            R.mipmap.app_icon_gta_vi, R.mipmap.app_icon_yt_music};
    private static final int[] MARKS = {R.drawable.ic_meetube_mark_default, R.drawable.ic_meetube_mark_classic,
            R.drawable.ic_meetube_mark_art, R.drawable.ic_meetube_mark_glass_heart, R.drawable.ic_meetube_mark_ruby,
            R.drawable.ic_meetube_mark_play, R.drawable.ic_meetube_mark_play_dark, R.drawable.ic_meetube_mark_blaze,
            R.mipmap.app_icon_red_crt, R.mipmap.app_icon_chrome, R.mipmap.app_icon_pixel_play,
            R.mipmap.app_icon_starry_night, R.mipmap.app_icon_gta_vi, R.mipmap.app_icon_yt_music};
    private static final String PREFIX = "com.newtube.mobile.icon.";
    private static final String PREFS = "meetube_app_icon";
    private static final String KEY_PENDING = "pending";
    private static final String KEY_PENDING_LABEL = "pending_label";
    private static final long DISABLE_DELAY_MS = 1_000;

    private AppIcon() {
    }

    /** The icon Settings shows: a pick waiting to be applied, else the enabled alias. */
    public static String current(Context context) {
        String pending = prefs(context).getString(KEY_PENDING, null);
        return pending != null ? pending : enabledPair(context)[0];
    }

    /** The home screen app name key Settings shows: pending or currently enabled. */
    public static String currentLabel(Context context) {
        String pending = prefs(context).getString(KEY_PENDING_LABEL, null);
        return pending != null ? pending : enabledPair(context)[1];
    }

    @DrawableRes
    public static int launcherIcon(Context context) {
        return launcherIcon(current(context));
    }

    @DrawableRes
    public static int launcherIcon(String icon) {
        return LAUNCHERS[index(icon)];
    }

    public static void show(ImageView view, boolean mark) {
        int i = index(current(view.getContext()));
        view.setImageResource(mark ? MARKS[i] : LAUNCHERS[i]);
    }

    public static void set(Context context, String icon) {
        if (icon.equals(current(context))) {
            return;
        }
        String label = currentLabel(context);
        String[] active = enabledPair(context);
        boolean same = icon.equals(active[0]) && label.equals(active[1]);
        prefs(context).edit()
                .putString(KEY_PENDING, same ? null : icon)
                .putString(KEY_PENDING_LABEL, same ? null : label)
                .apply();
        if (context instanceof Activity) {
            syncTask((Activity) context);
        }
        if (!same && context instanceof Activity) {
            MobileSnackbar.show(context, context.getString(R.string.mobile_app_icon_pending),
                    context.getString(R.string.mobile_settings_restart), () -> restart((Activity) context));
        }
    }

    public static void setLabel(Context context, String label) {
        if (label.equals(currentLabel(context))) {
            return;
        }
        String icon = current(context);
        String[] active = enabledPair(context);
        boolean same = icon.equals(active[0]) && label.equals(active[1]);
        prefs(context).edit()
                .putString(KEY_PENDING, same ? null : icon)
                .putString(KEY_PENDING_LABEL, same ? null : label)
                .apply();
        if (!same && context instanceof Activity) {
            MobileSnackbar.show(context, context.getString(R.string.mobile_app_icon_pending),
                    context.getString(R.string.mobile_settings_restart), () -> restart((Activity) context));
        }
    }

    public static void restart(Activity context) {
        String icon = prefs(context).getString(KEY_PENDING, null);
        String label = prefs(context).getString(KEY_PENDING_LABEL, null);
        if (icon == null && label == null) {
            return;
        }
        String targetIcon = icon != null ? icon : enabledPair(context)[0];
        String targetLabel = label != null ? label : enabledPair(context)[1];
        prefs(context).edit().remove(KEY_PENDING).remove(KEY_PENDING_LABEL).apply();
        PackageManager pm = context.getPackageManager();
        ComponentName target = component(context, targetIcon, targetLabel);
        pm.setComponentEnabledSetting(target,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        context.startActivity(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(target)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        context.finishAndRemoveTask();
        Context app = context.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(
                () -> disableOthers(app, targetIcon, targetLabel), DISABLE_DELAY_MS);
    }

    public static void applyPending(Context context) {
        String icon = prefs(context).getString(KEY_PENDING, null);
        String label = prefs(context).getString(KEY_PENDING_LABEL, null);
        if (icon == null && label == null) {
            return;
        }
        String targetIcon = icon != null ? icon : enabledPair(context)[0];
        String targetLabel = label != null ? label : enabledPair(context)[1];
        prefs(context).edit().remove(KEY_PENDING).remove(KEY_PENDING_LABEL).apply();
        context.getPackageManager().setComponentEnabledSetting(component(context, targetIcon, targetLabel),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        disableOthers(context, targetIcon, targetLabel);
    }

    private static void disableOthers(Context context, String keepIcon, String keepLabel) {
        PackageManager pm = context.getPackageManager();
        for (String ic : ICONS) {
            for (String lb : LABELS) {
                if (!(ic.equals(keepIcon) && lb.equals(keepLabel))) {
                    pm.setComponentEnabledSetting(component(context, ic, lb),
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    public static void syncTask(Activity activity) {
        if (Build.VERSION.SDK_INT >= 28) {
            activity.setTaskDescription(new ActivityManager.TaskDescription(null, launcherIcon(activity)));
        }
    }

    public static boolean exists(String icon) {
        return java.util.Arrays.asList(ICONS).contains(icon);
    }

    private static int index(String icon) {
        for (int i = 0; i < ICONS.length; i++) {
            if (ICONS[i].equals(icon)) {
                return i;
            }
        }
        return 0;
    }

    private static String[] enabledPair(Context context) {
        PackageManager pm = context.getPackageManager();
        for (String ic : ICONS) {
            for (String lb : LABELS) {
                int state = pm.getComponentEnabledSetting(component(context, ic, lb));
                boolean isDefault = DEFAULT.equals(ic) && LABEL_MEETUBE.equals(lb);
                if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ? isDefault
                        : state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                    return new String[] {ic, lb};
                }
            }
        }
        return new String[] {DEFAULT, LABEL_MEETUBE};
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static ComponentName component(Context context, String icon, String label) {
        return new ComponentName(context.getPackageName(), PREFIX + icon + label);
    }
}
