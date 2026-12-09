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
package io.orvex.oneui.xposed.hooks;

import android.animation.ValueAnimator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import de.robv.android.xposed.XC_MethodHook;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.Refl;
import io.orvex.oneui.xposed.SafeHook;
import io.orvex.oneui.xposed.XLog;
import io.orvex.oneui.xposed.genie.CpiSpringInterpolator;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

/**
 * Synchronizes One UI 9 Home's workspace icons ({@code ContentsAnimator}) and wallpaper
 * zoom ({@code WallpaperAnimator}) with App Open &amp; Close transitions (including CPI
 * Genie and ba31k spring curves), with live user-configurable scale, parallax, timing,
 * and per-direction controls.
 *
 * <p>Zero per-frame reflection or allocation: all configuration values, interpolators,
 * and {@code ContentsAnimation$TuningData} instances are cached by {@link ModulePrefs#getVersion()}.
 */
public final class HomeWallpaperTransitionHooks {
    private static final String CONTENTS_ANIMATOR_CLASS =
            "com.honeyspace.transition.anim.ContentsAnimator";
    private static final String TUNING_DATA_CLASS =
            "com.honeyspace.sdk.transition.ContentsAnimation$TuningData";
    private static final String WALLPAPER_ANIMATOR_CLASS =
            "com.honeyspace.transition.anim.WallpaperAnimator";
    private static final String TRANSITION_PARAMS_CLASS =
            "com.honeyspace.transition.data.AppTransitionParams$TransitionParams";

    private static final String[] OPEN_PARAMS_CLASSES = {
        "com.honeyspace.transition.data.open.HighEndOpenParams",
        "com.honeyspace.transition.data.open.LowEndOpenParams",
        "com.honeyspace.transition.data.open.LowestEndOpenParams",
        "com.honeyspace.transition.data.open.HomeUpOpenParams"
    };

    private static final String[] CLOSE_PARAMS_CLASSES = {
        "com.honeyspace.transition.data.close.HighEndCloseParams",
        "com.honeyspace.transition.data.close.LowEndCloseParams",
        "com.honeyspace.transition.data.close.LowestEndCloseParams",
        "com.honeyspace.transition.data.close.HomeUpCloseParams"
    };

    private static final Interpolator CURVE_SMOOTH =
            new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f);
    private static final Interpolator CURVE_SNAPPY =
            new PathInterpolator(0.16f, 1.0f, 0.30f, 1.0f);
    private static final Interpolator CURVE_MANUAL_SPRING =
            CpiSpringInterpolator.forCpiGenie(0.28);

    private static final ThreadLocal<Boolean> IN_LOCK_WALLPAPER = new ThreadLocal<>();

    private static Constructor<?> tuningDataCtor;
    private static Object neutralTuningData;
    private static Field fieldWallpaperIsOpen;
    private static Field fieldWallpaperMaxScale;
    private static Field fieldWallpaperTunedCloseDuration;
    private static Field fieldWallpaperOpenDuration;
    private static Field fieldWallpaperCloseDuration;

    private static volatile long cachedVersion = Long.MIN_VALUE;
    private static volatile Config cachedConfig;

    private static final class Config {
        final boolean syncEnabled;
        final boolean syncSpring;

        final boolean iconsEnabled;
        final boolean iconsOpen;
        final boolean iconsClose;
        final float iconScale;
        final int iconTranslation;
        final Object iconsTuningData;
        final long iconsOpenDurationMs;
        final long iconsCloseDurationMs;
        final Interpolator iconsOpenInterp;
        final Interpolator iconsCloseInterp;

        final boolean wallpaperEnabled;
        final boolean wallpaperOpen;
        final boolean wallpaperClose;
        final float wallpaperScale;
        final long wallpaperOpenDurationMs;
        final long wallpaperCloseDurationMs;
        final Interpolator wallpaperOpenInterp;
        final Interpolator wallpaperCloseInterp;

        Config(
                boolean syncEnabled,
                boolean syncSpring,
                boolean iconsEnabled,
                boolean iconsOpen,
                boolean iconsClose,
                float iconScale,
                int iconTranslation,
                Object iconsTuningData,
                long iconsOpenDurationMs,
                long iconsCloseDurationMs,
                Interpolator iconsOpenInterp,
                Interpolator iconsCloseInterp,
                boolean wallpaperEnabled,
                boolean wallpaperOpen,
                boolean wallpaperClose,
                float wallpaperScale,
                long wallpaperOpenDurationMs,
                long wallpaperCloseDurationMs,
                Interpolator wallpaperOpenInterp,
                Interpolator wallpaperCloseInterp) {
            this.syncEnabled = syncEnabled;
            this.syncSpring = syncSpring;
            this.iconsEnabled = iconsEnabled;
            this.iconsOpen = iconsOpen;
            this.iconsClose = iconsClose;
            this.iconScale = iconScale;
            this.iconTranslation = iconTranslation;
            this.iconsTuningData = iconsTuningData;
            this.iconsOpenDurationMs = iconsOpenDurationMs;
            this.iconsCloseDurationMs = iconsCloseDurationMs;
            this.iconsOpenInterp = iconsOpenInterp;
            this.iconsCloseInterp = iconsCloseInterp;
            this.wallpaperEnabled = wallpaperEnabled;
            this.wallpaperOpen = wallpaperOpen;
            this.wallpaperClose = wallpaperClose;
            this.wallpaperScale = wallpaperScale;
            this.wallpaperOpenDurationMs = wallpaperOpenDurationMs;
            this.wallpaperCloseDurationMs = wallpaperCloseDurationMs;
            this.wallpaperOpenInterp = wallpaperOpenInterp;
            this.wallpaperCloseInterp = wallpaperCloseInterp;
        }
    }

    private HomeWallpaperTransitionHooks() {}

    public static void install(ClassLoader classLoader) {
        Class<?> contentsClass = Refl.findClass(CONTENTS_ANIMATOR_CLASS, classLoader);
        Class<?> tuningClass = Refl.findClassQuiet(TUNING_DATA_CLASS, classLoader);
        Class<?> wallpaperClass = Refl.findClass(WALLPAPER_ANIMATOR_CLASS, classLoader);

        resolveHandles(tuningClass, wallpaperClass);

        int count = 0;

        // 1. ContentsAnimator: supply TuningData on both open & close (all nav modes)
        count += Refl.hookAllQuiet(
                contentsClass,
                "getTuningData",
                SafeHook.before("ContentsAnimator.getTuningData", param -> {
                    if (!ModulePrefs.isModuleEnabled()) {
                        return;
                    }
                    Config cfg = loadConfig();
                    if (!cfg.syncEnabled) {
                        return;
                    }
                    if (param.args == null || param.args.length < 1) {
                        return;
                    }
                    boolean opening = isAppLaunchType(param.args[0]);
                    boolean dirEnabled = cfg.iconsEnabled && (opening ? cfg.iconsOpen : cfg.iconsClose);
                    Object tuning = dirEnabled ? cfg.iconsTuningData : neutralTuningData;
                    if (tuning != null) {
                        param.setResult(tuning);
                    }
                }));

        // 2. ContentsAnimator.create: synchronize duration & spring interpolator on returned ValueAnimator
        count += Refl.hookAll(
                contentsClass,
                "create",
                new SafeHook("ContentsAnimator.create") {
                    @Override
                    protected void before(XC_MethodHook.MethodHookParam param) {
                        if (!ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        Config cfg = loadConfig();
                        if (!cfg.syncEnabled || param.args == null || param.args.length < 3) {
                            return;
                        }
                        boolean opening = isAppLaunchType(param.args[1]);
                        boolean dirEnabled =
                                cfg.iconsEnabled && (opening ? cfg.iconsOpen : cfg.iconsClose);
                        if (!dirEnabled) {
                            if (tuningDataCtor == null) {
                                ValueAnimator dummy = ValueAnimator.ofFloat(0.0f, 1.0f);
                                dummy.setDuration(1L);
                                param.setResult(dummy);
                                return;
                            }
                            param.args[2] = 1L;
                            return;
                        }
                        long targetDuration =
                                opening ? cfg.iconsOpenDurationMs : cfg.iconsCloseDurationMs;
                        param.args[2] = Math.max(1L, targetDuration);
                    }

                    @Override
                    protected void after(XC_MethodHook.MethodHookParam param) {
                        if (!ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        Config cfg = loadConfig();
                        if (!cfg.syncEnabled) {
                            return;
                        }
                        Object res = param.getResult();
                        if (!(res instanceof ValueAnimator)) {
                            return;
                        }
                        if (param.args == null || param.args.length < 2) {
                            return;
                        }
                        ValueAnimator anim = (ValueAnimator) res;
                        boolean opening = isAppLaunchType(param.args[1]);
                        boolean dirEnabled =
                                cfg.iconsEnabled && (opening ? cfg.iconsOpen : cfg.iconsClose);
                        if (!dirEnabled) {
                            // Neutral tuning data (scale = 1.0, translation = 0); complete cleanly without jump.
                            anim.setDuration(1L);
                            return;
                        }
                        long targetDuration =
                                opening ? cfg.iconsOpenDurationMs : cfg.iconsCloseDurationMs;
                        Interpolator targetInterp =
                                opening ? cfg.iconsOpenInterp : cfg.iconsCloseInterp;
                        anim.setDuration(Math.max(1L, targetDuration));
                        if (targetInterp != null) {
                            anim.setInterpolator(targetInterp);
                        }
                    }
                });

        // 3. WallpaperAnimator.closeStart: guard lock-screen unlock wallpaper animation (startFromLock == true)
        count += Refl.hookAll(
                wallpaperClass,
                "closeStart",
                new SafeHook("WallpaperAnimator.closeStart") {
                    @Override
                    protected void before(XC_MethodHook.MethodHookParam param) {
                        boolean startFromLock = param.args != null
                                && param.args.length > 5
                                && Boolean.TRUE.equals(param.args[5]);
                        IN_LOCK_WALLPAPER.set(startFromLock);
                    }

                    @Override
                    protected void after(XC_MethodHook.MethodHookParam param) {
                        IN_LOCK_WALLPAPER.remove();
                    }
                });

        // 4. WallpaperAnimator.setWallpaperAnimationProperties: apply scale, duration, and synced spring
        count += Refl.hookAll(
                wallpaperClass,
                "setWallpaperAnimationProperties",
                SafeHook.before("WallpaperAnimator.setWallpaperAnimationProperties", param -> {
                    if (Boolean.TRUE.equals(IN_LOCK_WALLPAPER.get())) {
                        return;
                    }
                    if (!ModulePrefs.isModuleEnabled()) {
                        return;
                    }
                    Config cfg = loadConfig();
                    if (!cfg.syncEnabled) {
                        return;
                    }
                    if (param.thisObject == null || param.args == null || param.args.length < 2) {
                        return;
                    }
                    boolean isOpen = getBoolField(param.thisObject, fieldWallpaperIsOpen, false);
                    boolean dirEnabled =
                            cfg.wallpaperEnabled && (isOpen ? cfg.wallpaperOpen : cfg.wallpaperClose);
                    if (!dirEnabled) {
                        // Setting maxScale = 1.0f lets startWallpaperAnimation cleanly skip & release surface
                        // when idle, or smoothly return currentValue -> 1.0f if reversing mid-flight.
                        setFloatField(param.thisObject, fieldWallpaperMaxScale, 1.0f);
                        return;
                    }
                    setFloatField(param.thisObject, fieldWallpaperMaxScale, cfg.wallpaperScale);
                    long targetDuration = Math.max(
                            1L, isOpen ? cfg.wallpaperOpenDurationMs : cfg.wallpaperCloseDurationMs);
                    Interpolator targetInterp =
                            isOpen ? cfg.wallpaperOpenInterp : cfg.wallpaperCloseInterp;
                    // Ensure WallpaperAnimator.startWallpaperAnimation's tunedCloseDuration == 0 guard never aborts.
                    setLongField(param.thisObject, fieldWallpaperTunedCloseDuration, targetDuration);
                    if (isOpen) {
                        setLongField(param.thisObject, fieldWallpaperOpenDuration, targetDuration);
                    } else {
                        setLongField(param.thisObject, fieldWallpaperCloseDuration, targetDuration);
                    }
                    param.args[0] = targetDuration;
                    if (targetInterp != null) {
                        param.args[1] = targetInterp;
                    }
                }));

        // 5. WallpaperAnimator.getOpenDuration: never return 0 when wallpaper sync is enabled
        count += Refl.hookAllQuiet(
                wallpaperClass,
                "getOpenDuration",
                SafeHook.after("WallpaperAnimator.getOpenDuration", param -> {
                    if (!ModulePrefs.isModuleEnabled()) {
                        return;
                    }
                    Config cfg = loadConfig();
                    if (!cfg.syncEnabled || !cfg.wallpaperEnabled) {
                        return;
                    }
                    Object res = param.getResult();
                    if (!(res instanceof Number) || ((Number) res).longValue() <= 0L) {
                        param.setResult(Math.max(1L, cfg.wallpaperOpenDurationMs));
                    }
                }));

        // 6. Ensure OpenTransitionParams wallpaper scale enabled matches user setting
        for (String clsName : OPEN_PARAMS_CLASSES) {
            Class<?> cls = Refl.findClassQuiet(clsName, classLoader);
            count += Refl.hookAllQuiet(
                    cls,
                    "getWallpaperScaleEnabled",
                    SafeHook.after(clsName + ".getWallpaperScaleEnabled", param -> {
                        if (!ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        Config cfg = loadConfig();
                        if (!cfg.syncEnabled) {
                            return;
                        }
                        param.setResult(cfg.wallpaperEnabled && cfg.wallpaperOpen);
                    }));
        }

        // 7. Ensure CloseTransitionParams enables wallpaper scale on mid/low-end tiers when user turns it on
        //    (Never force false here so lock-screen unlock wallpaper animation is preserved.)
        for (String clsName : CLOSE_PARAMS_CLASSES) {
            Class<?> cls = Refl.findClassQuiet(clsName, classLoader);
            count += Refl.hookAllQuiet(
                    cls,
                    "getWallpaperScaleEnabled",
                    SafeHook.after(clsName + ".getWallpaperScaleEnabled", param -> {
                        if (!ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        Config cfg = loadConfig();
                        if (!cfg.syncEnabled) {
                            return;
                        }
                        if (cfg.wallpaperEnabled && cfg.wallpaperClose) {
                            param.setResult(Boolean.TRUE);
                        }
                    }));
        }

        // 8. One UI 7 AppTransitionParams$TransitionParams hooks
        Class<?> transitionParamsClass = Refl.findClass(TRANSITION_PARAMS_CLASS, classLoader);
        if (transitionParamsClass != null) {
            count += Refl.hookAll(
                    transitionParamsClass,
                    "getWallpaperScaleAnimEnabled",
                    SafeHook.after("TransitionParams.getWallpaperScaleAnimEnabled", param -> {
                        if (!ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        Config cfg = loadConfig();
                        if (!cfg.syncEnabled) {
                            return;
                        }
                        param.setResult(cfg.wallpaperEnabled && (cfg.wallpaperOpen || cfg.wallpaperClose));
                    }));
            count += Refl.hookAll(
                    transitionParamsClass,
                    "getWALLPAPER_OPEN_DURATION_MS",
                    SafeHook.after("TransitionParams.getWALLPAPER_OPEN_DURATION_MS", param -> {
                        if (!ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        Config cfg = loadConfig();
                        if (cfg.syncEnabled && cfg.wallpaperEnabled && cfg.wallpaperOpen) {
                            param.setResult(Math.max(1L, cfg.wallpaperOpenDurationMs));
                        }
                    }));
            count += Refl.hookAll(
                    transitionParamsClass,
                    "getWALLPAPER_CLOSE_DURATION_MS",
                    SafeHook.after("TransitionParams.getWALLPAPER_CLOSE_DURATION_MS", param -> {
                        if (!ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        Config cfg = loadConfig();
                        if (cfg.syncEnabled && cfg.wallpaperEnabled && cfg.wallpaperClose) {
                            param.setResult(Math.max(1L, cfg.wallpaperCloseDurationMs));
                        }
                    }));
            count += Refl.hookAll(
                    transitionParamsClass,
                    "getCONTENT_OPEN_DURATION_MS",
                    SafeHook.after("TransitionParams.getCONTENT_OPEN_DURATION_MS", param -> {
                        if (!ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        Config cfg = loadConfig();
                        if (cfg.syncEnabled && cfg.iconsEnabled && cfg.iconsOpen) {
                            param.setResult(Math.max(1L, cfg.iconsOpenDurationMs));
                        }
                    }));
            count += Refl.hookAll(
                    transitionParamsClass,
                    "getCONTENT_CLOSE_DURATION_MS",
                    SafeHook.after("TransitionParams.getCONTENT_CLOSE_DURATION_MS", param -> {
                        if (!ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        Config cfg = loadConfig();
                        if (cfg.syncEnabled && cfg.iconsEnabled && cfg.iconsClose) {
                            param.setResult(Math.max(1L, cfg.iconsCloseDurationMs));
                        }
                    }));
        }

        XLog.i("HomeWallpaperTransitionHooks installed: hooks="
                + count
                + " tuningCtor="
                + (tuningDataCtor != null)
                + " wpFields="
                + (fieldWallpaperIsOpen != null && fieldWallpaperMaxScale != null));
    }

    private static void resolveHandles(Class<?> tuningClass, Class<?> wallpaperClass) {
        if (tuningClass != null) {
            try {
                Constructor<?> ctor =
                        tuningClass.getDeclaredConstructor(int.class, float.class, int.class);
                ctor.setAccessible(true);
                tuningDataCtor = ctor;
                neutralTuningData = ctor.newInstance(0, 1.0f, 0);
            } catch (Throwable t) {
                XLog.e("Failed to resolve ContentsAnimation$TuningData(int,float,int)", t);
            }
        }
        if (wallpaperClass != null) {
            fieldWallpaperIsOpen = findField(wallpaperClass, "isOpen");
            fieldWallpaperMaxScale = findField(wallpaperClass, "maxScale");
            fieldWallpaperTunedCloseDuration = findField(wallpaperClass, "tunedCloseDuration");
            fieldWallpaperOpenDuration = findField(wallpaperClass, "wallpaperOpenDuration");
            fieldWallpaperCloseDuration = findField(wallpaperClass, "wallpaperCloseDuration");
        }
    }

    private static Config loadConfig() {
        long ver = ModulePrefs.getVersion();
        Config cached = cachedConfig;
        if (cached != null && cachedVersion == ver) {
            return cached;
        }

        boolean syncEnabled = ModulePrefs.getBoolean(
                ModulePrefs.KEY_HOME_WP_SYNC_ENABLED, ModulePrefs.DEF_HOME_WP_SYNC_ENABLED);
        boolean syncSpring = ModulePrefs.getBoolean(
                ModulePrefs.KEY_HOME_WP_SYNC_SPRING, ModulePrefs.DEF_HOME_WP_SYNC_SPRING);
        int curveMode = ModulePrefs.getInt(
                ModulePrefs.KEY_HOME_WP_CURVE_MODE, ModulePrefs.DEF_HOME_WP_CURVE_MODE);

        boolean iconsEnabled = ModulePrefs.getBoolean(
                ModulePrefs.KEY_HOME_ICON_ANIM_ENABLED, ModulePrefs.DEF_HOME_ICON_ANIM_ENABLED);
        boolean iconsOpen = ModulePrefs.getBoolean(
                ModulePrefs.KEY_HOME_ICON_ANIM_OPEN, ModulePrefs.DEF_HOME_ICON_ANIM_OPEN);
        boolean iconsClose = ModulePrefs.getBoolean(
                ModulePrefs.KEY_HOME_ICON_ANIM_CLOSE, ModulePrefs.DEF_HOME_ICON_ANIM_CLOSE);
        float iconScale = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_HOME_ICON_SCALE, ModulePrefs.DEF_HOME_ICON_SCALE),
                70,
                125) / 100.0f;
        int iconTranslation = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_HOME_ICON_TRANSLATION,
                        ModulePrefs.DEF_HOME_ICON_TRANSLATION),
                -100,
                100);
        long manualIconOpenMs = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_HOME_ICON_OPEN_DURATION,
                        ModulePrefs.DEF_HOME_ICON_OPEN_DURATION),
                150,
                900);
        long manualIconCloseMs = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_HOME_ICON_CLOSE_DURATION,
                        ModulePrefs.DEF_HOME_ICON_CLOSE_DURATION),
                150,
                900);

        boolean wallpaperEnabled = ModulePrefs.getBoolean(
                ModulePrefs.KEY_WALLPAPER_ANIM_ENABLED, ModulePrefs.DEF_WALLPAPER_ANIM_ENABLED);
        boolean wallpaperOpen = ModulePrefs.getBoolean(
                ModulePrefs.KEY_WALLPAPER_ANIM_OPEN, ModulePrefs.DEF_WALLPAPER_ANIM_OPEN);
        boolean wallpaperClose = ModulePrefs.getBoolean(
                ModulePrefs.KEY_WALLPAPER_ANIM_CLOSE, ModulePrefs.DEF_WALLPAPER_ANIM_CLOSE);
        float wallpaperScale = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_WALLPAPER_ZOOM_SCALE,
                        ModulePrefs.DEF_WALLPAPER_ZOOM_SCALE),
                100,
                145) / 100.0f;
        long manualWpOpenMs = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_WALLPAPER_OPEN_DURATION,
                        ModulePrefs.DEF_WALLPAPER_OPEN_DURATION),
                150,
                1000);
        long manualWpCloseMs = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_WALLPAPER_CLOSE_DURATION,
                        ModulePrefs.DEF_WALLPAPER_CLOSE_DURATION),
                150,
                1000);

        long iconsOpenMs;
        long iconsCloseMs;
        Interpolator iconsOpenInterp;
        Interpolator iconsCloseInterp;

        long wpOpenMs;
        long wpCloseMs;
        Interpolator wpOpenInterp;
        Interpolator wpCloseInterp;

        if (syncSpring) {
            CpiSpringInterpolator syncedOpen = buildSyncedSpring(true);
            CpiSpringInterpolator syncedClose = buildSyncedSpring(false);
            iconsOpenInterp = syncedOpen;
            iconsCloseInterp = syncedClose;
            iconsOpenMs = syncedOpen.getDurationMs();
            iconsCloseMs = syncedClose.getDurationMs();

            wpOpenInterp = syncedOpen;
            wpCloseInterp = syncedClose;
            wpOpenMs = syncedOpen.getDurationMs();
            wpCloseMs = syncedClose.getDurationMs();
        } else {
            Interpolator manualCurve = resolveManualCurve(curveMode);
            iconsOpenInterp = manualCurve;
            iconsCloseInterp = manualCurve;
            iconsOpenMs = manualIconOpenMs;
            iconsCloseMs = manualIconCloseMs;

            wpOpenInterp = manualCurve;
            wpCloseInterp = manualCurve;
            wpOpenMs = manualWpOpenMs;
            wpCloseMs = manualWpCloseMs;
        }

        Object tuningData = createTuningData(0, iconScale, iconTranslation);

        Config next = new Config(
                syncEnabled,
                syncSpring,
                iconsEnabled,
                iconsOpen,
                iconsClose,
                iconScale,
                iconTranslation,
                tuningData,
                iconsOpenMs,
                iconsCloseMs,
                iconsOpenInterp,
                iconsCloseInterp,
                wallpaperEnabled,
                wallpaperOpen,
                wallpaperClose,
                wallpaperScale,
                wpOpenMs,
                wpCloseMs,
                wpOpenInterp,
                wpCloseInterp);
        cachedConfig = next;
        cachedVersion = ver;
        return next;
    }

    /**
     * Builds the exact same {@link CpiSpringInterpolator} used by
     * {@link OneUiGenieTransitionHooks} for the active transition engine (ba31k or CPI Genie),
     * so Home screen icons and wallpaper move in physical lock-step with the opening/closing app.
     */
    private static CpiSpringInterpolator buildSyncedSpring(boolean opening) {
        boolean ba31kEnabled = ModulePrefs.getBoolean(
                ModulePrefs.KEY_BA31K_ENABLED, ModulePrefs.DEF_BA31K_ENABLED);
        if (ba31kEnabled) {
            boolean dirActive = opening
                    ? ModulePrefs.getBoolean(ModulePrefs.KEY_BA31K_OPEN, ModulePrefs.DEF_BA31K_OPEN)
                    : ModulePrefs.getBoolean(ModulePrefs.KEY_BA31K_CLOSE, ModulePrefs.DEF_BA31K_CLOSE);
            if (dirActive) {
                double dirSpeedRatio = clampInt(
                        ModulePrefs.getInt(
                                opening
                                        ? ModulePrefs.KEY_BA31K_OPEN_SPEED
                                        : ModulePrefs.KEY_BA31K_CLOSE_SPEED,
                                opening
                                        ? ModulePrefs.DEF_BA31K_OPEN_SPEED
                                        : ModulePrefs.DEF_BA31K_CLOSE_SPEED),
                        50,
                        200) / 100.0;
                double speedRatio = clampInt(
                        ModulePrefs.getInt(ModulePrefs.KEY_BA31K_SPEED, ModulePrefs.DEF_BA31K_SPEED),
                        25,
                        100) / 100.0;
                double durationRatio = clampInt(
                        ModulePrefs.getInt(
                                ModulePrefs.KEY_BA31K_DURATION, ModulePrefs.DEF_BA31K_DURATION),
                        50,
                        200) / 100.0;
                double speed = clampDouble(dirSpeedRatio * speedRatio / durationRatio, 0.35, 2.0);
                double stiffness = clampInt(
                        ModulePrefs.getInt(
                                ModulePrefs.KEY_BA31K_STIFFNESS, ModulePrefs.DEF_BA31K_STIFFNESS),
                        50,
                        200) / 100.0;
                double damping = clampInt(
                        ModulePrefs.getInt(
                                ModulePrefs.KEY_BA31K_DAMPING, ModulePrefs.DEF_BA31K_DAMPING),
                        65,
                        100) / 100.0;
                double initialVelocity = clampInt(
                        ModulePrefs.getInt(
                                ModulePrefs.KEY_BA31K_INITIAL_VELOCITY,
                                ModulePrefs.DEF_BA31K_INITIAL_VELOCITY),
                        0,
                        200) / 100.0;
                double response = (opening ? 0.340 : 0.360) / Math.sqrt(stiffness) / speed;
                return CpiSpringInterpolator.forCpiGenie(response);
            }
        }

        boolean genieEnabled = ModulePrefs.getBoolean(
                ModulePrefs.KEY_GENIE_ENABLED, ModulePrefs.DEF_GENIE_ENABLED);
        if (genieEnabled) {
            double dirSpeed = clampInt(
                    ModulePrefs.getInt(
                            opening
                                    ? ModulePrefs.KEY_GENIE_OPEN_SPEED
                                    : ModulePrefs.KEY_GENIE_CLOSE_SPEED,
                            opening
                                    ? ModulePrefs.DEF_GENIE_OPEN_SPEED
                                    : ModulePrefs.DEF_GENIE_CLOSE_SPEED),
                    50,
                    160) * 0.01;
            double response = opening
                    ? ((0.240 / dirSpeed) * (0.340 / 0.240))
                    : ((0.336 / dirSpeed) * (0.360 / 0.336));
            return CpiSpringInterpolator.forCpiGenie(response);
        }

        return CpiSpringInterpolator.forCpiGenie(opening ? 0.340 : 0.360);
    }

    private static Interpolator resolveManualCurve(int mode) {
        if (mode == ModulePrefs.HOME_WP_CURVE_SMOOTH) {
            return CURVE_SMOOTH;
        }
        if (mode == ModulePrefs.HOME_WP_CURVE_SNAPPY) {
            return CURVE_SNAPPY;
        }
        return CURVE_MANUAL_SPRING;
    }

    private static Object createTuningData(int type, float scale, int translation) {
        Constructor<?> ctor = tuningDataCtor;
        if (ctor == null) {
            return null;
        }
        try {
            return ctor.newInstance(type, scale, translation);
        } catch (Throwable t) {
            XLog.d("createTuningData failed: " + t.getMessage());
            return null;
        }
    }

    private static boolean isAppLaunchType(Object type) {
        if (type == null) {
            return false;
        }
        if (type instanceof Enum<?>) {
            return "AppLaunch".equals(((Enum<?>) type).name());
        }
        return "AppLaunch".equals(String.valueOf(type));
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static boolean getBoolField(Object target, Field field, boolean fallback) {
        if (target == null || field == null) {
            return fallback;
        }
        try {
            return field.getBoolean(target);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static void setFloatField(Object target, Field field, float value) {
        if (target == null || field == null) {
            return;
        }
        try {
            field.setFloat(target, value);
        } catch (Throwable ignored) {
        }
    }

    private static void setLongField(Object target, Field field, long value) {
        if (target == null || field == null) {
            return;
        }
        try {
            field.setLong(target, value);
        } catch (Throwable ignored) {
        }
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clampDouble(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
