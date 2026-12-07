/*
 * iOneUi - Xposed module for One UI animations
 * Copyright (C) 2026 Orvex
 * Copyright (C) 2026 Orvex Studio
 *
 * Portions of this file are derived from CherryPick Icons
 * (CPI-Kostubet-Edition) by Kostubet and its contributors,
 * https://github.com/Kostubet/CPI-Kostubet-Edition
 * licensed under the GNU General Public License v3.0.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package io.orvex.oneui.settings;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import de.robv.android.xposed.XSharedPreferences;
import io.orvex.oneui.xposed.XLog;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Shared preferences bridge between the iOneUi settings UI and hooked processes
 * (via both ContentProvider live updates and LSPosed {@code xposedsharedprefs}).
 */
public final class ModulePrefs {
    public static final String MODULE_PACKAGE = "io.orvex.oneui";
    public static final String PREFS_NAME = "settings";

    // Master switch
    public static final String KEY_ENABLED = "module_enabled";
    public static final boolean DEF_ENABLED = true;

    // Home screen unlock fly-in animation settings (tuned to match reference video)
    public static final String KEY_UNLOCK_ENABLED = "unlock_enabled";
    public static final boolean DEF_UNLOCK_ENABLED = true;

    // 0 = Radial Center-Out (Video / iOS 3D), 1 = Bottom-Up Wave, 2 = Top-Down Wave
    public static final String KEY_UNLOCK_DIRECTION = "unlock_direction";
    public static final int DEF_UNLOCK_DIRECTION = 0;

    // Settling duration in ms
    public static final String KEY_UNLOCK_DURATION = "unlock_duration";
    public static final int DEF_UNLOCK_DURATION = 380;

    // Starting scale in percent (205% = 2.05x, matching reference video zoom-in)
    public static final String KEY_UNLOCK_SCALE = "unlock_scale";
    public static final int DEF_UNLOCK_SCALE = 205;

    // Radial 3D outward spread in percent (110% = 1.10x radial displacement from focal point)
    public static final String KEY_UNLOCK_SPREAD = "unlock_spread";
    public static final int DEF_UNLOCK_SPREAD = 110;

    // Wave stagger delay between rings in ms
    public static final String KEY_UNLOCK_STAGGER = "unlock_stagger";
    public static final int DEF_UNLOCK_STAGGER = 42;

    // Extra delay for large widgets in ms so top 2x2 widgets fly in after center icons
    public static final String KEY_UNLOCK_WIDGET_DELAY = "unlock_widget_delay";
    public static final int DEF_UNLOCK_WIDGET_DELAY = 55;

    // Spring bounce (0 = critically damped, 12 = smooth iOS spring like video, 100 = very bouncy)
    public static final String KEY_UNLOCK_BOUNCE = "unlock_bounce";
    public static final int DEF_UNLOCK_BOUNCE = 12;

    // Opacity fade-in speed multiplier in percent (180% = 1.8x)
    public static final String KEY_UNLOCK_FADE = "unlock_fade";
    public static final int DEF_UNLOCK_FADE = 180;

    // Focal center X/Y in percent of screen width/height (50%, 52% = center of icon grid)
    public static final String KEY_UNLOCK_ANCHOR_X = "unlock_anchor_x";
    public static final int DEF_UNLOCK_ANCHOR_X = 50;

    public static final String KEY_UNLOCK_ANCHOR_Y = "unlock_anchor_y";
    public static final int DEF_UNLOCK_ANCHOR_Y = 52;

    // Whether to animate Dock (Hotseat) & Search Bar along with workspace icons
    public static final String KEY_UNLOCK_INCLUDE_DOCK = "unlock_include_dock";
    public static final boolean DEF_UNLOCK_INCLUDE_DOCK = true;

    // Unlock into open app zoom settings (System UI)
    public static final String KEY_APP_UNLOCK_ENABLED = "app_unlock_enabled";
    public static final boolean DEF_APP_UNLOCK_ENABLED = true;

    public static final String KEY_APP_ZOOM_SCALE = "app_zoom_scale";
    public static final int DEF_APP_ZOOM_SCALE = 125;

    public static final String KEY_APP_ZOOM_DURATION = "app_zoom_duration";
    public static final int DEF_APP_ZOOM_DURATION = 440;

    // App open / drag / close hooks (One UI Home)
    public static final String KEY_APP_NO_TRANSPARENCY = "app_no_transparency";
    public static final boolean DEF_APP_NO_TRANSPARENCY = true;

    public static final String KEY_APP_SINGLE_PIECE = "app_single_piece";
    public static final boolean DEF_APP_SINGLE_PIECE = true;

    // App transition icon placement / fit mode: 0 = Default (One UI), 1 = Center, 2 = Top
    public static final int APP_ICON_FIT_DEFAULT = 0;
    public static final int APP_ICON_FIT_CENTER = 1;
    public static final int APP_ICON_FIT_TOP = 2;

    public static final String KEY_APP_ICON_FIT_MODE = "app_icon_fit_mode";
    public static final int DEF_APP_ICON_FIT_MODE = APP_ICON_FIT_DEFAULT;

    // No-target app exit (app not on Home screen -> shrink to center + smooth fade)
    public static final int NO_TARGET_ASPECT_SCREEN = 0;
    public static final int NO_TARGET_ASPECT_SQUARE = 1;

    public static final String KEY_NO_TARGET_ENABLED = "no_target_close_enabled";
    public static final boolean DEF_NO_TARGET_ENABLED = true;

    public static final String KEY_NO_TARGET_ASPECT_MODE = "no_target_close_aspect";
    public static final int DEF_NO_TARGET_ASPECT_MODE = NO_TARGET_ASPECT_SCREEN;

    public static final String KEY_NO_TARGET_END_SCALE = "no_target_close_end_scale";
    public static final int DEF_NO_TARGET_END_SCALE = 36;

    public static final String KEY_NO_TARGET_CENTER_Y = "no_target_close_center_y";
    public static final int DEF_NO_TARGET_CENTER_Y = 50;

    public static final String KEY_NO_TARGET_DURATION_MS = "no_target_close_duration_ms";
    public static final int DEF_NO_TARGET_DURATION_MS = 360;

    public static final String KEY_NO_TARGET_FADE_START = "no_target_close_fade_start";
    public static final int DEF_NO_TARGET_FADE_START = 18;

    public static final String KEY_NO_TARGET_FADE_END = "no_target_close_fade_end";
    public static final int DEF_NO_TARGET_FADE_END = 92;

    public static final String KEY_NO_TARGET_CORNER_DP = "no_target_close_corner_dp";
    public static final int DEF_NO_TARGET_CORNER_DP = 36;

    // Animation stability (One UI Home transition interruption handling)
    public static final String KEY_ANIM_RETARGET = "anim_retarget";
    public static final boolean DEF_ANIM_RETARGET = true;

    public static final String KEY_ANIM_WATCHDOG = "anim_watchdog";
    public static final boolean DEF_ANIM_WATCHDOG = true;

    public static final String KEY_ANIM_PLAYER_CAP = "anim_player_cap";
    public static final boolean DEF_ANIM_PLAYER_CAP = true;

    public static final String KEY_ANIM_BLUR_OPT = "anim_blur_opt";
    public static final boolean DEF_ANIM_BLUR_OPT = true;

    public static final String KEY_ANIM_TIME_DILATE = "anim_time_dilate";
    public static final boolean DEF_ANIM_TIME_DILATE = true;

    public static final String KEY_ANIM_SPRING_COALESCE = "anim_spring_coalesce";
    public static final boolean DEF_ANIM_SPRING_COALESCE = true;

    // CPI-style Frame Pacing & Display Refresh Synchronization
    public static final String KEY_FRAME_PACING_ENABLED = "frame_pacing_enabled";
    public static final boolean DEF_FRAME_PACING_ENABLED = true;

    public static final String KEY_HIGH_REFRESH_PACING = "performance_high_refresh_pacing";
    public static final boolean DEF_HIGH_REFRESH_PACING = false;

    public static final String KEY_THERMAL_PACING = "frame_pacing_thermal_throttle";
    public static final boolean DEF_THERMAL_PACING = true;

    // Reserved for the System UI pass (disabled by default)
    public static final String KEY_ANIM_RECENTS_FIX = "anim_recents_fix";
    public static final boolean DEF_ANIM_RECENTS_FIX = false;

    public static final String KEY_ANIM_SHELL_FIX = "anim_shell_fix";
    public static final boolean DEF_ANIM_SHELL_FIX = false;

    public static final String KEY_ANIM_TIMEOUT_TRIM = "anim_timeout_trim";
    public static final boolean DEF_ANIM_TIMEOUT_TRIM = false;

    // CherryPick Icons 0.3.20-dev (CPI) App Genie Transition Engine
    public static final String KEY_GENIE_ENABLED = "app_tilt_enabled";
    public static final boolean DEF_GENIE_ENABLED = true;

    public static final String KEY_GENIE_OPEN = "app_tilt_open";
    public static final boolean DEF_GENIE_OPEN = true;

    public static final String KEY_GENIE_CLOSE = "app_tilt_close";
    public static final boolean DEF_GENIE_CLOSE = true;

    public static final String KEY_GENIE_STRENGTH = "app_tilt_reference_strength";
    public static final int DEF_GENIE_STRENGTH = 100;

    public static final String KEY_GENIE_DROPLET = "app_genie_droplet";
    public static final boolean DEF_GENIE_DROPLET = true;

    public static final String KEY_GENIE_TRAJECTORY = "app_genie_trajectory";
    public static final boolean DEF_GENIE_TRAJECTORY = false;

    public static final String KEY_GENIE_OPEN_SPEED = "app_genie_open_speed";
    public static final int DEF_GENIE_OPEN_SPEED = 100;

    public static final String KEY_GENIE_CLOSE_SPEED = "app_genie_close_speed";
    public static final int DEF_GENIE_CLOSE_SPEED = 100;

    // ba31k iOS 27 v1.5.2 Genie Engine
    public static final String KEY_BA31K_ENABLED = "ba31k_enabled";
    public static final boolean DEF_BA31K_ENABLED = false;

    public static final String KEY_BA31K_OPEN = "ba31k_open";
    public static final boolean DEF_BA31K_OPEN = true;

    public static final String KEY_BA31K_CLOSE = "ba31k_close";
    public static final boolean DEF_BA31K_CLOSE = true;

    public static final String KEY_BA31K_GENIE = "ba31k_genie";
    public static final boolean DEF_BA31K_GENIE = true;

    public static final String KEY_BA31K_DROPLET = "ba31k_droplet";
    public static final boolean DEF_BA31K_DROPLET = true;

    public static final String KEY_BA31K_APP_BLUR = "ba31k_app_blur";
    public static final boolean DEF_BA31K_APP_BLUR = true;

    public static final String KEY_BA31K_OPEN_SPEED = "ba31k_open_speed";
    public static final int DEF_BA31K_OPEN_SPEED = 100;

    public static final String KEY_BA31K_CLOSE_SPEED = "ba31k_close_speed";
    public static final int DEF_BA31K_CLOSE_SPEED = 100;

    public static final String KEY_BA31K_GENIE_STRENGTH = "ba31k_genie_strength";
    public static final int DEF_BA31K_GENIE_STRENGTH = 100;

    public static final String KEY_BA31K_DROPLET_STRENGTH = "ba31k_droplet_strength";
    public static final int DEF_BA31K_DROPLET_STRENGTH = 100;

    public static final String KEY_BA31K_BOUNCE = "ba31k_bounce";
    public static final int DEF_BA31K_BOUNCE = 100;

    public static final String KEY_BA31K_SPEED = "ba31k_speed";
    public static final int DEF_BA31K_SPEED = 100;

    public static final String KEY_BA31K_STIFFNESS = "ba31k_stiffness";
    public static final int DEF_BA31K_STIFFNESS = 100;

    public static final String KEY_BA31K_DAMPING = "ba31k_damping";
    public static final int DEF_BA31K_DAMPING = 88;

    public static final String KEY_BA31K_INITIAL_VELOCITY = "ba31k_initial_velocity";
    public static final int DEF_BA31K_INITIAL_VELOCITY = 100;

    public static final String KEY_BA31K_DURATION = "ba31k_duration";
    public static final int DEF_BA31K_DURATION = 100;

    // Home Screen Icons & Wallpaper animation synced with App Open & Close
    public static final int HOME_WP_CURVE_SPRING = 0;
    public static final int HOME_WP_CURVE_SMOOTH = 1;
    public static final int HOME_WP_CURVE_SNAPPY = 2;

    public static final String KEY_HOME_WP_SYNC_ENABLED = "home_wp_sync_enabled";
    public static final boolean DEF_HOME_WP_SYNC_ENABLED = true;

    public static final String KEY_HOME_WP_SYNC_SPRING = "home_wp_sync_spring";
    public static final boolean DEF_HOME_WP_SYNC_SPRING = true;

    public static final String KEY_HOME_WP_CURVE_MODE = "home_wp_curve_mode";
    public static final int DEF_HOME_WP_CURVE_MODE = HOME_WP_CURVE_SPRING;

    public static final String KEY_HOME_ICON_ANIM_ENABLED = "home_icon_anim_enabled";
    public static final boolean DEF_HOME_ICON_ANIM_ENABLED = true;

    public static final String KEY_HOME_ICON_ANIM_OPEN = "home_icon_anim_open";
    public static final boolean DEF_HOME_ICON_ANIM_OPEN = true;

    public static final String KEY_HOME_ICON_ANIM_CLOSE = "home_icon_anim_close";
    public static final boolean DEF_HOME_ICON_ANIM_CLOSE = true;

    // Home icons target scale in percent (70%..125%; <100% zooms out into depth, >100% expands)
    public static final String KEY_HOME_ICON_SCALE = "home_icon_scale";
    public static final int DEF_HOME_ICON_SCALE = 88;

    // Home icons vertical parallax shift in px (-100..100)
    public static final String KEY_HOME_ICON_TRANSLATION = "home_icon_translation";
    public static final int DEF_HOME_ICON_TRANSLATION = 0;

    public static final String KEY_HOME_ICON_OPEN_DURATION = "home_icon_open_duration";
    public static final int DEF_HOME_ICON_OPEN_DURATION = 420;

    public static final String KEY_HOME_ICON_CLOSE_DURATION = "home_icon_close_duration";
    public static final int DEF_HOME_ICON_CLOSE_DURATION = 480;

    public static final String KEY_WALLPAPER_ANIM_ENABLED = "wallpaper_anim_enabled";
    public static final boolean DEF_WALLPAPER_ANIM_ENABLED = true;

    public static final String KEY_WALLPAPER_ANIM_OPEN = "wallpaper_anim_open";
    public static final boolean DEF_WALLPAPER_ANIM_OPEN = true;

    public static final String KEY_WALLPAPER_ANIM_CLOSE = "wallpaper_anim_close";
    public static final boolean DEF_WALLPAPER_ANIM_CLOSE = true;

    // Wallpaper zoom scale in percent (100%..145%)
    public static final String KEY_WALLPAPER_ZOOM_SCALE = "wallpaper_zoom_scale";
    public static final int DEF_WALLPAPER_ZOOM_SCALE = 112;

    public static final String KEY_WALLPAPER_OPEN_DURATION = "wallpaper_open_duration";
    public static final int DEF_WALLPAPER_OPEN_DURATION = 460;

    public static final String KEY_WALLPAPER_CLOSE_DURATION = "wallpaper_close_duration";
    public static final int DEF_WALLPAPER_CLOSE_DURATION = 520;

    private static final long XPREFS_RECHECK_INTERVAL_MS = 1000L;

    private static XSharedPreferences remotePrefs;
    private static Handler observerHandler;
    private static volatile Map<String, Object> snapshot = Collections.emptyMap();
    private static volatile boolean providerLoaded;
    private static volatile long prefsVersion = 1L;
    private static volatile long lastXPrefsCheckMs = 0L;

    private ModulePrefs() {
    }

    /**
     * Opens world-readable preferences when LSPosed {@code xposedsharedprefs} is active,
     * falling back to private mode otherwise.
     */
    @SuppressWarnings("deprecation")
    public static SharedPreferences openStore(Context context) {
        try {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException ignored) {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }
    }

    /** Returns true when LSPosed has enabled world-readable shared prefs for this module. */
    @SuppressWarnings("deprecation")
    public static boolean isWorldReadableAvailable(Context context) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
            return true;
        } catch (SecurityException ignored) {
            return false;
        }
    }

    /** Starts watching {@link SettingsProvider} from inside a hooked target process. */
    public static synchronized void watchRemote() {
        if (observerHandler != null) {
            return;
        }
        try {
            Context ctx = (Context) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication")
                    .invoke(null);
            if (ctx == null) {
                return;
            }
            HandlerThread thread = new HandlerThread("iOneUiSettingsWatcher");
            thread.setDaemon(true);
            thread.start();
            observerHandler = new Handler(thread.getLooper());
            final ContentResolver resolver = ctx.getContentResolver();
            final Runnable fetch = () -> fetchFromProvider(resolver);
            resolver.registerContentObserver(
                    SettingsProvider.URI,
                    false,
                    new ContentObserver(observerHandler) {
                        @Override
                        public void onChange(boolean selfChange) {
                            fetch.run();
                        }
                    });
            fetchFromProvider(resolver);
        } catch (Throwable t) {
            XLog.d("watchRemote fallback to XSharedPreferences: " + t.getMessage());
        }
    }

    @SuppressWarnings("deprecation")
    private static void fetchFromProvider(ContentResolver resolver) {
        try {
            Bundle b = resolver.call(SettingsProvider.URI, SettingsProvider.METHOD_GET, null, null);
            if (b != null) {
                Map<String, Object> next = new HashMap<>(Math.max(16, b.size() * 2));
                for (String key : b.keySet()) {
                    Object val = b.get(key);
                    if (val != null) {
                        next.put(key, val);
                    }
                }
                snapshot = next;
                providerLoaded = true;
                prefsVersion++;
            }
        } catch (Throwable ignored) {
        }
    }

    private static Map<String, Object> getSnapshot() {
        if (!providerLoaded) {
            long now = SystemClock.uptimeMillis();
            if (lastXPrefsCheckMs == 0L || (now - lastXPrefsCheckMs) >= XPREFS_RECHECK_INTERVAL_MS) {
                refreshFromXSharedPrefs(now);
            }
        }
        return snapshot;
    }

    private static synchronized void refreshFromXSharedPrefs(long now) {
        if (providerLoaded) {
            return;
        }
        if (lastXPrefsCheckMs != 0L && (now - lastXPrefsCheckMs) < XPREFS_RECHECK_INTERVAL_MS) {
            return;
        }
        boolean firstLoad = (lastXPrefsCheckMs == 0L);
        lastXPrefsCheckMs = now;
        XSharedPreferences prefs = getRemotePrefs();
        if (prefs == null) {
            return;
        }
        boolean changed = firstLoad || prefs.hasFileChanged();
        if (changed) {
            if (!firstLoad) {
                prefs.reload();
            }
            Map<String, ?> all = prefs.getAll();
            if (all != null) {
                snapshot = new HashMap<>(all);
                prefsVersion++;
            }
        }
    }

    /**
     * Monotonic preference snapshot version counter. Hot animation hooks can compare this
     * single volatile value to reuse parsed config objects with zero per-frame allocations.
     */
    public static long getVersion() {
        if (!providerLoaded) {
            long now = SystemClock.uptimeMillis();
            if (lastXPrefsCheckMs == 0L || (now - lastXPrefsCheckMs) >= XPREFS_RECHECK_INTERVAL_MS) {
                refreshFromXSharedPrefs(now);
            }
        }
        return prefsVersion;
    }

    /** Reads a boolean preference inside a hooked process from the lock-free in-memory snapshot. */
    public static boolean getBoolean(String key, boolean defValue) {
        Object val = getSnapshot().get(key);
        return (val instanceof Boolean b) ? b.booleanValue() : defValue;
    }

    /** Reads an integer preference inside a hooked process from the lock-free in-memory snapshot. */
    public static int getInt(String key, int defValue) {
        Object val = getSnapshot().get(key);
        return (val instanceof Number n) ? n.intValue() : defValue;
    }

    /** Checks whether module hooks are enabled from inside a hooked target process. */
    public static boolean isModuleEnabled() {
        return getBoolean(KEY_ENABLED, DEF_ENABLED);
    }

    /** True when interruptions should retarget/merge instead of restarting the animation. */
    public static boolean isAnimRetargetEnabled() {
        return isModuleEnabled() && getBoolean(KEY_ANIM_RETARGET, DEF_ANIM_RETARGET);
    }

    /** True when the stale transition watchdog is allowed to clear a stuck running flag. */
    public static boolean isAnimWatchdogEnabled() {
        return isModuleEnabled() && getBoolean(KEY_ANIM_WATCHDOG, DEF_ANIM_WATCHDOG);
    }

    /** True when stale floating players may be finished to cap the live player stack. */
    public static boolean isAnimPlayerCapEnabled() {
        return isModuleEnabled() && getBoolean(KEY_ANIM_PLAYER_CAP, DEF_ANIM_PLAYER_CAP);
    }

    /** True when blur start/find work may be deduplicated across rapid transitions. */
    public static boolean isAnimBlurOptEnabled() {
        return isModuleEnabled() && getBoolean(KEY_ANIM_BLUR_OPT, DEF_ANIM_BLUR_OPT);
    }

    /** True when transition animators may slow down instead of jumping after dropped frames. */
    public static boolean isAnimTimeDilationEnabled() {
        return isModuleEnabled() && getBoolean(KEY_ANIM_TIME_DILATE, DEF_ANIM_TIME_DILATE);
    }

    /** True when the floating player springs may be merged into one apply per frame. */
    public static boolean isAnimSpringCoalesceEnabled() {
        return isModuleEnabled()
                && getBoolean(KEY_ANIM_SPRING_COALESCE, DEF_ANIM_SPRING_COALESCE);
    }

    /** True when CPI-style VSync display-timestamp frame pacing is active. */
    public static boolean isFramePacingEnabled() {
        return isModuleEnabled()
                && getBoolean(KEY_FRAME_PACING_ENABLED, DEF_FRAME_PACING_ENABLED);
    }

    /** True when 150-240 Hz even-interval display cadence pacing (CPI 165 Hz mode) is active. */
    public static boolean isHighRefreshPacingEnabled() {
        return isModuleEnabled()
                && getBoolean(KEY_HIGH_REFRESH_PACING, DEF_HIGH_REFRESH_PACING);
    }

    /** True when heavy transition captures throttle under Power Saver and severe thermal load. */
    public static boolean isThermalPacingEnabled() {
        return isModuleEnabled()
                && getBoolean(KEY_THERMAL_PACING, DEF_THERMAL_PACING);
    }

    /** Returns the active floating transition icon placement mode (0 = Default, 1 = Center, 2 = Top). */
    public static int getAppIconFitMode() {
        if (!isModuleEnabled()) {
            return APP_ICON_FIT_DEFAULT;
        }
        int mode = getInt(KEY_APP_ICON_FIT_MODE, DEF_APP_ICON_FIT_MODE);
        if (mode < APP_ICON_FIT_DEFAULT || mode > APP_ICON_FIT_TOP) {
            return APP_ICON_FIT_DEFAULT;
        }
        return mode;
    }

    /** Converts a 0..100 bounce percentage into a spring damping ratio (zeta). */
    public static float dampingRatio(int bouncePercent) {
        int clamped = Math.max(0, Math.min(100, bouncePercent));
        return 1.0f - ((clamped * 0.65f) / 100.0f);
    }

    /** Converts settling duration (ms) and damping ratio into natural angular frequency omega_0. */
    public static float angularFrequency(int durationMs, float dampingRatio) {
        float safeDurationSec = Math.max(80, durationMs) / 1000.0f;
        float safeZeta = Math.max(0.25f, dampingRatio);
        return 4.6f / (safeDurationSec * safeZeta);
    }

    private static synchronized XSharedPreferences getRemotePrefs() {
        if (remotePrefs == null) {
            try {
                XSharedPreferences prefs = new XSharedPreferences(MODULE_PACKAGE, PREFS_NAME);
                prefs.makeWorldReadable();
                remotePrefs = prefs;
            } catch (Throwable ignored) {
                return null;
            }
        }
        return remotePrefs;
    }
}
