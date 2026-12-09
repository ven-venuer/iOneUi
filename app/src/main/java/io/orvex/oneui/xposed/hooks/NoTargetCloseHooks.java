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

import android.content.Context;
import android.graphics.Rect;
import android.view.animation.PathInterpolator;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.Refl;
import io.orvex.oneui.xposed.SafeHook;
import io.orvex.oneui.xposed.XLog;

/**
 * Replaces One UI Home's fallback fade when closing an app without a matching Home icon
 * with a customizable shrink-to-screen-center + smooth fade transition across both
 * button/back and swipe-up gesture closes.
 */
public final class NoTargetCloseHooks {

    private static final String UTILS_KT_CLASS =
            "com.honeyspace.transition.anim.floating.UtilsKt";
    private static final String PLAYER_IMPL_CLASS =
            "com.honeyspace.transition.anim.floating.FloatingAnimator$Player";
    private static final String VALUE_BASE_CALCULATOR_CLASS =
            "com.honeyspace.transition.anim.floating.ValueBaseCalculator";
    private static final String ICON_VALUE_CALCULATOR_CLASS =
            "com.honeyspace.transition.anim.floating.IconValueCalculator";
    private static final String TASK_VALUE_CALCULATOR_CLASS =
            "com.honeyspace.transition.anim.floating.TaskValueCalculator";
    private static final String SPRING_CALCULATOR_CLASS =
            "com.honeyspace.transition.anim.floating.SpringCalculator";
    private static final String SPRING_ANIM_PLAYER_CLASS =
            "com.honeyspace.transition.anim.floating.SpringAnimPlayer";
    private static final String RECT_F_SPRING_ANIM_CLASS =
            "com.honeyspace.transition.anim.RectFSpringAnim";

    private static final String[] CLOSE_PARAMS_CLASSES = {
        "com.honeyspace.transition.data.close.HighEndCloseParams",
        "com.honeyspace.transition.data.close.LowEndCloseParams",
        "com.honeyspace.transition.data.close.LowestEndCloseParams",
        "com.honeyspace.transition.data.close.HomeUpCloseParams",
    };

    private static final ThreadLocal<Boolean> PENDING_NO_TARGET_SPRING = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> IN_NO_TARGET_WINDOW_ALPHA = new ThreadLocal<>();

    private NoTargetCloseHooks() {}

    public static void install(ClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        int hooks = 0;
        hooks += installRectHook(classLoader);
        hooks += installValueHooks(classLoader);
        hooks += installSpringHooks(classLoader);
        hooks += installPlayerApplyHook(classLoader);
        XLog.i("NoTargetCloseHooks installed: hooks=" + hooks);
    }

    private static int installRectHook(ClassLoader classLoader) {
        return Refl.hookAll(classLoader, UTILS_KT_CLASS, "getNoTargetEndRect",
                SafeHook.after("UtilsKt.getNoTargetEndRect", param -> {
                    if (!isActive() || param.args == null || param.args.length < 2) {
                        return;
                    }
                    if (!(param.args[0] instanceof Rect deviceRect)) {
                        return;
                    }
                    boolean isInternalDex = (param.args.length >= 4)
                            && Boolean.TRUE.equals(param.args[2]);
                    boolean startFromExtraDisplay =
                            (param.args.length >= 4) && Boolean.TRUE.equals(param.args[3]);
                    if (isInternalDex
                            || startFromExtraDisplay
                            || deviceRect.width() <= 0
                            || deviceRect.height() <= 0) {
                        return;
                    }
                    param.setResult(computeCenteredEndRect(deviceRect));
                }));
    }

    private static int installValueHooks(ClassLoader classLoader) {
        int count = 0;
        String[] valueCalcs = {ICON_VALUE_CALCULATOR_CLASS, TASK_VALUE_CALCULATOR_CLASS};
        for (String clsName : valueCalcs) {
            count += Refl.hookAll(classLoader, clsName, "calculate",
                    SafeHook.before(clsName + ".calculate.noTarget", param -> {
                        if (!isActive() || param.thisObject == null) {
                            return;
                        }
                        Object input = Refl.call(param.thisObject, "getInput");
                        if (!isEligibleNoTarget(input)) {
                            return;
                        }
                        Refl.set(param.thisObject, "positionDuration", (long) getDurationMs());
                        Refl.set(param.thisObject, "positionInterpolator",
                                new PathInterpolator(0.22f, 0.88f, 0.30f, 1.0f));
                    }));
        }

        count += Refl.hookAll(classLoader, VALUE_BASE_CALCULATOR_CLASS, "calculateWindowAlpha",
                SafeHook.before("ValueBaseCalculator.calculateWindowAlpha.enter", param -> {
                    IN_NO_TARGET_WINDOW_ALPHA.remove();
                    if (!isActive() || param.thisObject == null) {
                        return;
                    }
                    Object input = Refl.call(param.thisObject, "getInput");
                    if (isEligibleNoTarget(input)) {
                        IN_NO_TARGET_WINDOW_ALPHA.set(Boolean.TRUE);
                        Refl.set(param.thisObject, "windowAlphaDuration", (long) getDurationMs());
                        Refl.set(param.thisObject, "windowAlphaInterpolator",
                                new SmoothFadePathInterpolator(getFadeStart(), getFadeEnd()));
                    }
                }));

        count += Refl.hookAll(classLoader, VALUE_BASE_CALCULATOR_CLASS, "calculateWindowAlpha",
                SafeHook.after("ValueBaseCalculator.calculateWindowAlpha.exit",
                        param -> IN_NO_TARGET_WINDOW_ALPHA.remove()));

        for (String clsName : CLOSE_PARAMS_CLASSES) {
            Class<?> cls = Refl.findClassQuiet(clsName, classLoader);
            if (cls == null) {
                continue;
            }
            count += Refl.hookAll(cls, "getNoTargetWindowAlphaDurationMs",
                    SafeHook.after(cls.getSimpleName() + ".getNoTargetWindowAlphaDurationMs", param -> {
                        if (Boolean.TRUE.equals(IN_NO_TARGET_WINDOW_ALPHA.get())) {
                            param.setResult((long) getDurationMs());
                        }
                    }));
            count += Refl.hookAll(cls, "getNoTargetWindowAlphaInterpolator",
                    SafeHook.after(cls.getSimpleName() + ".getNoTargetWindowAlphaInterpolator", param -> {
                        if (Boolean.TRUE.equals(IN_NO_TARGET_WINDOW_ALPHA.get())) {
                            param.setResult(new SmoothFadePathInterpolator(getFadeStart(), getFadeEnd()));
                        }
                    }));
        }
        return count;
    }

    private static int installSpringHooks(ClassLoader classLoader) {
        int count = 0;
        count += Refl.hookAll(classLoader, SPRING_ANIM_PLAYER_CLASS, "play",
                SafeHook.before("SpringAnimPlayer.play.noTarget", param -> {
                    PENDING_NO_TARGET_SPRING.remove();
                    if (!isActive() || param.thisObject == null) {
                        return;
                    }
                    Object input = Refl.get(param.thisObject, "input");
                    if (isEligibleNoTarget(input)) {
                        PENDING_NO_TARGET_SPRING.set(Boolean.TRUE);
                    }
                }));

        count += Refl.hookAll(classLoader, SPRING_ANIM_PLAYER_CLASS, "play",
                SafeHook.after("SpringAnimPlayer.play.noTargetCleanup",
                        param -> PENDING_NO_TARGET_SPRING.remove()));

        count += Refl.hookConstructors(classLoader, RECT_F_SPRING_ANIM_CLASS,
                SafeHook.before("RectFSpringAnim.<init>.noTarget", param -> {
                    if (!Boolean.TRUE.equals(PENDING_NO_TARGET_SPRING.get())) {
                        return;
                    }
                    PENDING_NO_TARGET_SPRING.remove();
                    if (param.args == null || param.args.length == 0 || param.args[0] == null) {
                        return;
                    }
                    configureCenteredSpring(param.args[0]);
                }));

        count += Refl.hookAll(classLoader, SPRING_CALCULATOR_CLASS, "calculate",
                SafeHook.after("SpringCalculator.calculate.noTarget", param -> {
                    if (!isActive() || param.thisObject == null) {
                        return;
                    }
                    Object input = Refl.call(param.thisObject, "getInput");
                    if (!isEligibleNoTarget(input)) {
                        return;
                    }
                    Object output = Refl.call(param.thisObject, "getOutput");
                    if (output == null) {
                        return;
                    }
                    float progress = (param.args != null && param.args.length > 1
                            && param.args[1] instanceof Float)
                            ? (Float) param.args[1]
                            : getFloat(output, "getProgress", 0f);
                    if (param.args != null && param.args.length > 1 && param.args[1] instanceof Float) {
                        Refl.call(output, "setProgress", progress);
                    }
                    float p = clamp(progress, 0f, 1f);
                    // Compensate spring deceleration (fast early move) to match time-based fade curve.
                    float fadeProgress = (float) Math.pow(p, 2.6);
                    applyFadeAlpha(input, output, fadeProgress);
                    applyScaledCornerRadius(Refl.get(param.thisObject, "context"), input, output, p);
                }));
        return count;
    }

    private static int installPlayerApplyHook(ClassLoader classLoader) {
        return Refl.hookAll(classLoader, PLAYER_IMPL_CLASS, "apply",
                SafeHook.before("PlayerImpl.apply.noTarget", param -> {
                    if (!isActive() || param.thisObject == null) {
                        return;
                    }
                    if (Boolean.TRUE.equals(Refl.get(param.thisObject, "isWidget"))
                            || Boolean.TRUE.equals(Refl.get(param.thisObject, "isMultiTargets"))) {
                        return;
                    }
                    Object input = Refl.get(param.thisObject, "inputData");
                    Object output = Refl.get(param.thisObject, "outputData");
                    if (!isEligibleNoTarget(input) || output == null) {
                        return;
                    }
                    float rawProgress;
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                        rawProgress = (Float) param.args[0];
                    } else {
                        rawProgress = getFloat(output, "getProgress", 0f);
                    }
                    // Respect explicit cancellation/reset (apply$default passes -1f with alpha 0).
                    if (rawProgress < 0f) {
                        return;
                    }
                    Refl.call(output, "setFgAlpha", 0f);
                    Refl.call(output, "setBgAlpha", 0f);
                    applyScaledCornerRadius(
                            resolveContext(param.thisObject),
                            input,
                            output,
                            clamp(rawProgress, 0f, 1f));
                }));
    }

    private static Rect computeCenteredEndRect(Rect deviceRect) {
        float scale = getEndScaleFraction();
        float centerYFrac = getCenterYFraction();
        int aspect = ModulePrefs.getInt(
                ModulePrefs.KEY_NO_TARGET_ASPECT_MODE, ModulePrefs.DEF_NO_TARGET_ASPECT_MODE);

        int cx = deviceRect.centerX();
        int cy = Math.round(deviceRect.top + (deviceRect.height() * centerYFrac));

        int halfW;
        int halfH;
        if (aspect == ModulePrefs.NO_TARGET_ASPECT_SQUARE) {
            int side = Math.max(4, Math.round(Math.min(deviceRect.width(), deviceRect.height()) * scale));
            halfW = side / 2;
            halfH = side / 2;
        } else {
            halfW = Math.max(2, Math.round(deviceRect.width() * scale * 0.5f));
            halfH = Math.max(2, Math.round(deviceRect.height() * scale * 0.5f));
        }

        return new Rect(cx - halfW, cy - halfH, cx + halfW, cy + halfH);
    }

    private static void configureCenteredSpring(Object config) {
        int durationMs = getDurationMs();
        float ratio = 360f / Math.max(150f, (float) durationMs);
        float stiffness = clamp(220f * ratio * ratio, 70f, 900f);

        Refl.call(config, "setTracking", 1);
        Refl.call(config, "setDampingX", 0.96f);
        Refl.call(config, "setDampingY", 0.96f);
        Refl.call(config, "setRectDamping", 0.96f);
        Refl.call(config, "setStiffnessX", stiffness);
        Refl.call(config, "setStiffnessY", stiffness);
        Refl.call(config, "setRectStiffness", stiffness);
        Refl.call(config, "setFrictionXY", 1.6f);
        Refl.call(config, "setScaleInterpolatorX1", 0f);
        Refl.call(config, "setScaleInterpolatorY1", 0f);
        Refl.call(config, "setScaleInterpolatorX2", 1f);
        Refl.call(config, "setScaleInterpolatorY2", 1f);
    }

    private static void applyFadeAlpha(Object input, Object output, float fadeProgress) {
        Refl.call(output, "setFgAlpha", 0f);
        Refl.call(output, "setBgAlpha", 0f);

        float startWin = clamp(getFloat(input, "getStartWindowAlpha", 1f), 0f, 1f);
        float rot = getFloat(output, "getRotation", 0f);
        if (rot != 0f || startWin <= 0.01f) {
            Refl.call(output, "setWindowAlpha", 0f);
            return;
        }
        float alpha = startWin * (1f - evalSmoothFade(fadeProgress, getFadeStart(), getFadeEnd()));
        Refl.call(output, "setWindowAlpha", alpha);
    }

    private static void applyScaledCornerRadius(
            Object ctxObj, Object input, Object output, float p) {
        float density = (ctxObj instanceof Context ctx)
                ? ctx.getResources().getDisplayMetrics().density
                : 3.0f;
        int cornerDp = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_NO_TARGET_CORNER_DP,
                        ModulePrefs.DEF_NO_TARGET_CORNER_DP),
                4, 80);
        float startRad = Math.max(0f, getFloat(input, "getStartCornerRadius", 0f));
        float targetVisualRad = cornerDp * density;
        float visualRad = startRad + ((targetVisualRad - startRad) * p);
        float scale = Math.max(0.005f, getFloat(output, "getScale", 1f));
        float surfaceRad = visualRad / scale;

        Object cropObj = Refl.call(output, "getCropRect");
        if (cropObj instanceof Rect crop && crop.width() > 0 && crop.height() > 0) {
            float maxRad = Math.min(crop.width(), crop.height()) * 0.5f;
            surfaceRad = Math.min(surfaceRad, maxRad);
        }
        Refl.call(output, "setRadius", Math.max(0f, surfaceRad));
    }

    private static float evalSmoothFade(float t, float fadeStart, float fadeEnd) {
        if (t >= 0.999f) {
            return 1f;
        }
        float u = clamp((t - fadeStart) / Math.max(0.10f, fadeEnd - fadeStart), 0f, 1f);
        return u * u * (3f - (2f * u));
    }

    /** Subclasses PathInterpolator so covariant return descriptors on CloseParams match natively. */
    private static final class SmoothFadePathInterpolator extends PathInterpolator {
        private final float fadeStart;
        private final float fadeEnd;

        SmoothFadePathInterpolator(float fadeStart, float fadeEnd) {
            super(0f, 0f, 1f, 1f);
            this.fadeStart = fadeStart;
            this.fadeEnd = fadeEnd;
        }

        @Override
        public float getInterpolation(float input) {
            return evalSmoothFade(input, fadeStart, fadeEnd);
        }
    }

    private static boolean isActive() {
        return ModulePrefs.isModuleEnabled()
                && ModulePrefs.getBoolean(
                        ModulePrefs.KEY_NO_TARGET_ENABLED, ModulePrefs.DEF_NO_TARGET_ENABLED);
    }

    private static boolean isEligibleNoTarget(Object input) {
        if (input == null) {
            return false;
        }
        return !getBool(input, "isForward", true)
                && getBool(input, "getNeedTopWindowOnly", false)
                && !getBool(input, "isTranslucent", false)
                && !getBool(input, "isMultiTargets", false)
                && !Boolean.TRUE.equals(Refl.callQuiet(input, "getStartFromExtraDisplay"));
    }

    private static float getEndScaleFraction() {
        int pct = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_NO_TARGET_END_SCALE, ModulePrefs.DEF_NO_TARGET_END_SCALE),
                1, 95);
        return pct / 100f;
    }

    private static float getCenterYFraction() {
        int pct = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_NO_TARGET_CENTER_Y, ModulePrefs.DEF_NO_TARGET_CENTER_Y),
                30, 70);
        return pct / 100f;
    }

    private static float getFadeStart() {
        return clamp(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_NO_TARGET_FADE_START,
                        ModulePrefs.DEF_NO_TARGET_FADE_START) / 100f,
                0f, 0.75f);
    }

    private static float getFadeEnd() {
        float start = getFadeStart();
        float rawEnd = clamp(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_NO_TARGET_FADE_END,
                        ModulePrefs.DEF_NO_TARGET_FADE_END) / 100f,
                0.2f, 1f);
        return Math.min(1f, Math.max(start + 0.12f, rawEnd));
    }

    private static int getDurationMs() {
        return clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_NO_TARGET_DURATION_MS,
                        ModulePrefs.DEF_NO_TARGET_DURATION_MS),
                150, 900);
    }

    private static Object resolveContext(Object target) {
        if (target == null) {
            return null;
        }
        Object ctx = Refl.getQuiet(target, "context");
        if (ctx != null) {
            return ctx;
        }
        Object outer = Refl.get(target, "this$0");
        return outer != null ? Refl.get(outer, "context") : null;
    }

    private static boolean getBool(Object obj, String getter, boolean fallback) {
        Object val = Refl.call(obj, getter);
        return (val instanceof Boolean b) ? b : fallback;
    }

    private static float getFloat(Object obj, String getter, float fallback) {
        Object val = Refl.call(obj, getter);
        return (val instanceof Number n) ? n.floatValue() : fallback;
    }

    private static float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }

    private static int clampInt(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }
}
