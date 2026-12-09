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

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.Refl;
import io.orvex.oneui.xposed.SafeHook;
import io.orvex.oneui.xposed.XLog;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Hooks One UI Home floating app open, drag, and close transitions strictly to:
 * 1) Eliminate semi-transparent wallpaper ghosting ({@code KEY_APP_NO_TRANSPARENCY})
 * 2) Keep the icon foreground and card container locked as a unified single piece ({@code KEY_APP_SINGLE_PIECE})
 * 3) Optionally scale and place the icon (Center / Top) with seamless stroke-immune color fill
 * ({@code KEY_APP_ICON_FIT_MODE}) while leaving Samsung's native timing, curves, and springs untouched.
 */
public final class AppTransitionHooks {
    private static final int MODE_UNKNOWN = 0;
    private static final int MODE_MOVING = 1;
    private static final int MODE_SPRING_CLOSE = 2;
    private static final int MODE_VALUE = 3;
    private static final int MODE_WIDGET = 4;

    private static final float HANDOFF_POINT = 0.32f;

    private static final String PLAYER_IMPL_CLASS =
            "com.honeyspace.transition.anim.floating.FloatingAnimator$Player";
    private static final String MOVING_CALCULATOR_CLASS =
            "com.honeyspace.transition.anim.floating.MovingCalculator";
    private static final String SPRING_CALCULATOR_CLASS =
            "com.honeyspace.transition.anim.floating.SpringCalculator";
    private static final String VALUE_BASE_CALCULATOR_CLASS =
            "com.honeyspace.transition.anim.floating.ValueBaseCalculator";
    private static final String ICON_VALUE_CALCULATOR_CLASS =
            "com.honeyspace.transition.anim.floating.IconValueCalculator";
    private static final String TRANSITION_PARAMS_CLASS =
            "com.honeyspace.transition.data.AppTransitionParams$TransitionParams";

    private static final String[] OPEN_PARAMS_CLASSES = {
        "com.honeyspace.transition.data.open.HighEndOpenParams",
        "com.honeyspace.transition.data.open.HomeUpOpenParams",
        "com.honeyspace.transition.data.open.LowEndOpenParams",
        "com.honeyspace.transition.data.open.LowestEndOpenParams"
    };

    private static final String[] CLOSE_PARAMS_CLASSES = {
        "com.honeyspace.transition.data.close.HighEndCloseParams",
        "com.honeyspace.transition.data.close.HomeUpCloseParams",
        "com.honeyspace.transition.data.close.LowEndCloseParams",
        "com.honeyspace.transition.data.close.LowestEndCloseParams"
    };

    // Pointer-identity weak table so mutable FloatingOutputData hashCode() changes never break lookups.
    private static final List<ModeEntry> MODE_ENTRIES = new ArrayList<>();
    private static final Set<Object> TASK_LAUNCH_PLAYERS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<Object, SmartIconBackdrop.Session> PLAYER_SESSIONS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, Integer> ORIG_FG_GRAVITY =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, Drawable> ORIG_FG_DRAWABLE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, float[]> ACTIVE_FG_TARGET =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, View.OnLayoutChangeListener> FG_LAYOUT_LISTENERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final class ModeEntry {
        final WeakReference<Object> ref;
        int mode;

        ModeEntry(Object obj, int mode) {
            this.ref = new WeakReference<>(obj);
            this.mode = mode;
        }
    }

    private AppTransitionHooks() {
    }

    public static void install(ClassLoader classLoader) {
        int hookCount = 0;
        hookCount += installOpenParamHooks(classLoader);
        hookCount += installCloseParamHooks(classLoader);
        hookCount += installCalculatorHooks(classLoader);
        hookCount += installPlayerHooks(classLoader);

        XLog.i("AppTransitionHooks installed: hooks=" + hookCount);
    }

    private static int installOpenParamHooks(ClassLoader classLoader) {
        BooleanSupplier noTransparency = AppTransitionHooks::isNoTransparency;

        int count = 0;
        for (String name : OPEN_PARAMS_CLASSES) {
            Class<?> cls = Refl.findClassQuiet(name, classLoader);
            if (cls == null) {
                continue;
            }
            // Tighten window & icon alpha handoff timings when Eliminate Transparency is active.
            count += hookGetter(cls, "getWindowAlphaDuration", () -> 60L, noTransparency);
            count += hookGetter(cls, "getTaskWindowAlphaDuration", () -> 60L, noTransparency);
            count += hookGetter(cls, "getIconAlphaLowerBound", () -> 0.06f, noTransparency);
            count += hookGetter(cls, "getIconAlphaUpperBound", () -> 0.15f, noTransparency);
        }
        Class<?> transitionParamsCls = Refl.findClass(TRANSITION_PARAMS_CLASS, classLoader);
        if (transitionParamsCls != null) {
            count += hookGetter(transitionParamsCls, "getAPP_ENTER_WINDOW_ALPHA_DURATION", () -> 60L, noTransparency);
            count += hookGetter(transitionParamsCls, "getAPP_OPEN_FG_ALPHA_LOWER_BOUND", () -> 0.06f, noTransparency);
            count += hookGetter(transitionParamsCls, "getAPP_OPEN_FG_ALPHA_UPPER_BOUND", () -> 0.15f, noTransparency);
        }
        return count;
    }

    private static int installCloseParamHooks(ClassLoader classLoader) {
        BooleanSupplier singlePiece = AppTransitionHooks::isSinglePiece;
        BooleanSupplier noTransparency = AppTransitionHooks::isNoTransparency;

        int count = 0;
        for (String name : CLOSE_PARAMS_CLASSES) {
            Class<?> cls = Refl.findClassQuiet(name, classLoader);
            if (cls == null) {
                continue;
            }
            count += hookGetter(cls, "getBgOutlineOffset", () -> 0, singlePiece);
            count += hookGetter(cls, "getWindowAlphaDurationMs", () -> 80L, noTransparency);
        }
        Class<?> transitionParamsCls = Refl.findClass(TRANSITION_PARAMS_CLASS, classLoader);
        if (transitionParamsCls != null) {
            count += hookGetter(transitionParamsCls, "getBG_OUTLINE_OFFSET", () -> 0, singlePiece);
            count += hookGetter(transitionParamsCls, "getAPP_EXIT_WINDOW_ALPHA_DURATION", () -> 80L, noTransparency);
        }
        return count;
    }

    private static int installCalculatorHooks(ClassLoader classLoader) {
        int count = 0;

        Class<?> valueBaseCls = Refl.findClass(VALUE_BASE_CALCULATOR_CLASS, classLoader);
        if (valueBaseCls != null) {
            count += Refl.hookConstructors(classLoader, VALUE_BASE_CALCULATOR_CLASS,
                    SafeHook.after("ValueBaseCalculator.<init>", param -> {
                        if (param.thisObject != null
                                && !param.thisObject.getClass().getName().contains("Task")
                                && isActive()
                                && isSinglePiece()) {
                            Refl.set(param.thisObject, "bgOutlineOffset", 0);
                        }
                    }));
        }

        Class<?> iconValueCls = Refl.findClass(ICON_VALUE_CALCULATOR_CLASS, classLoader);
        if (iconValueCls != null) {
            count += Refl.hookAll(iconValueCls, "calculate",
                    SafeHook.before("IconValueCalculator.calculate", param -> {
                        Object calc = param.thisObject;
                        if (calc == null) {
                            return;
                        }
                        Object output = Refl.call(calc, "getOutput");
                        setOutputMode(output, MODE_VALUE);
                        if (!isActive()) {
                            return;
                        }
                        if (isSinglePiece()) {
                            Refl.set(calc, "bgOutlineOffset", 0);
                        }
                        if (isNoTransparency()) {
                            Object input = Refl.call(calc, "getInput");
                            boolean forward = input == null || getBool(input, "isForward", true);
                            long winAlphaDur = forward ? 60L : 80L;
                            if (!Refl.set(calc, "windowAlphaDuration", winAlphaDur)) {
                                Refl.call(calc, "setWindowAlphaDuration", winAlphaDur);
                            }
                        }
                    }));
        }

        Class<?> movingCls = Refl.findClass(MOVING_CALCULATOR_CLASS, classLoader);
        if (movingCls != null) {
            count += Refl.hookAll(movingCls, "calculate",
                    SafeHook.after("MovingCalculator.calculate", param -> {
                        Object calc = param.thisObject;
                        if (calc == null) {
                            return;
                        }
                        Object output = Refl.call(calc, "getOutput");
                        setOutputMode(output, MODE_MOVING);
                    }));
        }

        Class<?> springCls = Refl.findClass(SPRING_CALCULATOR_CLASS, classLoader);
        if (springCls != null) {
            count += Refl.hookAll(springCls, "calculate",
                    SafeHook.after("SpringCalculator.calculate", param -> {
                        Object calc = param.thisObject;
                        if (calc == null) {
                            return;
                        }
                        Object output = Refl.call(calc, "getOutput");
                        if (Boolean.TRUE.equals(Refl.get(calc, "isWidget"))) {
                            setOutputMode(output, MODE_WIDGET);
                            return;
                        }
                        setOutputMode(output, MODE_SPRING_CLOSE);
                        if (!isActive()) {
                            return;
                        }
                        Object input = Refl.call(calc, "getInput");
                        if (input == null || output == null || !isEligibleOpaqueIcon(input)) {
                            return;
                        }
                        float progress = (param.args != null && param.args.length > 1
                                && param.args[1] instanceof Float)
                                ? (Float) param.args[1]
                                : getFloat(output, "getProgress", 0.0f);
                        if (param.args != null && param.args.length > 1 && param.args[1] instanceof Float) {
                            Refl.call(output, "setProgress", progress);
                        }
                        enforceSinglePieceAndOpacity(null, input, output, progress, MODE_SPRING_CLOSE);
                    }));
        }

        return count;
    }

    private static int installPlayerHooks(ClassLoader classLoader) {
        Class<?> playerCls = Refl.findClass(PLAYER_IMPL_CLASS, classLoader);
        if (playerCls == null) {
            return 0;
        }
        int count = 0;

        count += Refl.hookAll(playerCls, "setupForegroundView",
                SafeHook.after("PlayerImpl.setupForegroundView", param -> {
                    onSetupForegroundView(param.thisObject, param.args);
                }));

        SafeHook bgLambdaHook = SafeHook.before("PlayerImpl.setupBackgroundView$lambda", param -> {
            if (param.args == null || param.args.length < 4 || !isCustomFitActive()) {
                return;
            }
            if (PLAYER_SESSIONS.get(param.args[3]) != null) {
                param.setResult(null);
            }
        });
        int bgLambdaHooks = Refl.hookAllQuiet(playerCls, "setupBackgroundView$lambda$0$1", bgLambdaHook);
        if (bgLambdaHooks == 0) {
            for (java.lang.reflect.Method m : playerCls.getDeclaredMethods()) {
                if (m.getName().startsWith("setupBackgroundView$lambda$")) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length == 4 && pts[3] == playerCls) {
                        de.robv.android.xposed.XposedBridge.hookMethod(m, bgLambdaHook);
                        bgLambdaHooks++;
                    }
                }
            }
        }
        count += bgLambdaHooks;

        count += Refl.hookAll(playerCls, "setup",
                SafeHook.before("PlayerImpl.setup.taskGuard", param -> {
                    Object player = param.thisObject;
                    if (player == null) {
                        return;
                    }
                    Object setupData = (param.args != null && param.args.length > 0)
                            ? param.args[0]
                            : null;
                    Object target = (setupData != null) ? Refl.call(setupData, "getTarget") : null;
                    if (isRecentsTargetObject(target)) {
                        TASK_LAUNCH_PLAYERS.add(player);
                        teardownPlayerSession(player);
                    } else {
                        TASK_LAUNCH_PLAYERS.remove(player);
                    }
                }));

        count += Refl.hookAll(playerCls, "start",
                SafeHook.before("PlayerImpl.start.taskGuard", param -> {
                    Object player = param.thisObject;
                    if (player == null) {
                        return;
                    }
                    boolean isTaskLaunch = (param.args != null
                            && param.args.length > 1
                            && Boolean.TRUE.equals(param.args[1]))
                            || isRecentsTargetPlayer(player);
                    if (isTaskLaunch) {
                        TASK_LAUNCH_PLAYERS.add(player);
                        teardownPlayerSession(player);
                    } else {
                        TASK_LAUNCH_PLAYERS.remove(player);
                    }
                }));

        count += Refl.hookAll(playerCls, "start",
                SafeHook.after("PlayerImpl.start.fit", param -> {
                    if (param.thisObject != null && TASK_LAUNCH_PLAYERS.contains(param.thisObject)) {
                        return;
                    }
                    onPlayerLifecycleStart(param.thisObject);
                }));

        count += Refl.hookAll(playerCls, "startSpring",
                SafeHook.before("PlayerImpl.startSpring.taskGuard", param -> {
                    if (param.thisObject != null && !isRecentsTargetPlayer(param.thisObject)) {
                        TASK_LAUNCH_PLAYERS.remove(param.thisObject);
                    }
                }));

        count += Refl.hookAll(playerCls, "startSpring",
                SafeHook.after("PlayerImpl.startSpring.fit", param -> {
                    if (param.thisObject != null && TASK_LAUNCH_PLAYERS.contains(param.thisObject)) {
                        return;
                    }
                    onPlayerLifecycleStart(param.thisObject);
                }));

        count += Refl.hookAll(playerCls, "apply",
                SafeHook.before("PlayerImpl.apply", param -> {
                    if (PLAYER_SESSIONS.containsKey(param.thisObject)) {
                        Object inputObj = Refl.get(param.thisObject, "inputData");
                        if (!isCustomFitActive()
                                || TASK_LAUNCH_PLAYERS.contains(param.thisObject)
                                || (inputObj != null && !isEligibleOpaqueIcon(inputObj))) {
                            teardownPlayerSession(param.thisObject);
                        }
                    }
                    Object[] pair = getEligiblePlayerData(param.thisObject);
                    if (pair == null) {
                        return;
                    }
                    Object input = pair[0];
                    Object output = pair[1];
                    int mode = getOutputMode(output);
                    if (mode == MODE_WIDGET || mode == MODE_MOVING) {
                        return;
                    }
                    if (mode == MODE_SPRING_CLOSE
                            && (param.args == null || param.args.length == 0)) {
                        return;
                    }
                    float rawProgress;
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof Float) {
                        rawProgress = (Float) param.args[0];
                    } else {
                        rawProgress = getFloat(output, "getProgress", 0.0f);
                    }
                    // Respect explicit cancellation/reset (e.g. SpringAnim cancel passes -1f with alpha 0).
                    if (rawProgress < 0.0f) {
                        return;
                    }
                    enforceSinglePieceAndOpacity(param.thisObject, input, output, rawProgress, mode);
                }));

        // Defensive guards so standalone applyForeground/applyBackground calls never desync geometry.
        count += Refl.hookAll(playerCls, "applyForeground",
                SafeHook.before("PlayerImpl.applyForeground", param -> {
                    if (!isSinglePiece()) {
                        return;
                    }
                    Object[] pair = getEligiblePlayerData(param.thisObject);
                    if (pair != null) {
                        Refl.call(pair[1], "setFgScaleOffset", 1.0f);
                    }
                }));

        count += Refl.hookAll(playerCls, "applyForeground",
                SafeHook.after("PlayerImpl.applyForeground.fit", param -> {
                    applyCustomIconGeometry(param.thisObject);
                }));

        count += Refl.hookAll(playerCls, "applyBackground",
                SafeHook.before("PlayerImpl.applyBackground", param -> {
                    if (!isSinglePiece()) {
                        return;
                    }
                    Object[] pair = getEligiblePlayerData(param.thisObject);
                    if (pair != null) {
                        Refl.call(pair[1], "setOutlineOffset", getTargetOutlineOffset(param.thisObject));
                    }
                }));

        count += Refl.hookAll(playerCls, "applyBackground",
                SafeHook.after("PlayerImpl.applyBackground.fit", param -> {
                    syncCustomBackdrop(param.thisObject);
                }));

        count += Refl.hookAll(playerCls, "setCornerRadius",
                SafeHook.before("PlayerImpl.setCornerRadius", param -> {
                    if (!isCustomFitActive()) {
                        return;
                    }
                    SmartIconBackdrop.Session session = PLAYER_SESSIONS.get(param.thisObject);
                    if (session == null || param.args == null || param.args.length < 2
                            || !(param.args[1] instanceof Number)) {
                        return;
                    }
                    View targetView = asView(param.args[0]);
                    if (targetView == null) {
                        return;
                    }
                    Object container = Refl.call(param.thisObject, "getContainerView");
                    View bgView = container != null
                            ? asView(Refl.call(container, "getBackgroundView"))
                            : null;
                    if (targetView != bgView && targetView != container) {
                        return;
                    }
                    float rawRadius = ((Number) param.args[1]).floatValue();
                    float safeRadius = session.clampOutlineRadius(rawRadius);
                    if (Math.abs(safeRadius - rawRadius) > 0.25f) {
                        param.args[1] = safeRadius;
                    }
                }));

        count += Refl.hookAll(playerCls, "setupCenterMostView",
                SafeHook.before("PlayerImpl.setupCenterMostView", param -> {
                    teardownPlayerSession(param.thisObject);
                }));

        count += Refl.hookAll(playerCls, "reset",
                SafeHook.before("PlayerImpl.reset.fit", param -> {
                    teardownPlayerSession(param.thisObject);
                }));

        count += Refl.hookAll(playerCls, "reset",
                SafeHook.after("PlayerImpl.reset", param -> {
                    PLAYER_SESSIONS.remove(param.thisObject);
                    TASK_LAUNCH_PLAYERS.remove(param.thisObject);
                }));

        return count;
    }

    private static void onSetupForegroundView(Object player, Object[] args) {
        View fgView = (args != null && args.length > 0 && args[0] instanceof View)
                ? (View) args[0]
                : null;
        if (fgView == null) {
            return;
        }
        Drawable argDrawable = (args != null && args.length > 1 && args[1] instanceof Drawable)
                ? (Drawable) args[1]
                : null;
        if (argDrawable == null || !isSetupEligiblePlayer(player)) {
            teardownPlayerSession(player);
            resetForegroundView(fgView);
            return;
        }

        Object container = Refl.call(player, "getContainerView");
        View bgView = container != null ? asView(Refl.call(container, "getBackgroundView")) : null;
        bindSessionToViews(player, fgView, bgView);
    }

    private static void onPlayerLifecycleStart(Object player) {
        if (!isSetupEligiblePlayer(player)) {
            teardownPlayerSession(player);
            return;
        }
        SmartIconBackdrop.Session session = validateOrEnsureSession(player);
        if (session != null && Refl.get(player, "outputData") != null) {
            applyCustomIconGeometry(player);
            syncCustomBackdrop(player);
        }
    }

    private static SmartIconBackdrop.Session validateOrEnsureSession(Object player) {
        if (!isSetupEligiblePlayer(player)) {
            teardownPlayerSession(player);
            return null;
        }
        Object container = Refl.call(player, "getContainerView");
        if (container == null) {
            PLAYER_SESSIONS.remove(player);
            return null;
        }
        View fgView = asView(Refl.call(container, "getForegroundView"));
        View bgView = asView(Refl.call(container, "getBackgroundView"));
        if (fgView == null || bgView == null) {
            return null;
        }
        SmartIconBackdrop.Session existing = PLAYER_SESSIONS.get(player);
        if (existing != null) {
            lockForegroundGravityTopLeft(fgView);
            if (fgView.getBackground() != existing.foregroundDrawable) {
                fgView.setBackground(existing.foregroundDrawable);
            }
            fgView.setPivotX(0.0f);
            fgView.setPivotY(0.0f);
            attachFgLayoutSync(fgView);
            if (bgView.getBackground() != existing.backdropDrawable) {
                bgView.setBackground(existing.backdropDrawable);
            }
            return existing;
        }
        return bindSessionToViews(player, fgView, bgView);
    }

    private static SmartIconBackdrop.Session bindSessionToViews(
            Object player, View fgView, View bgView) {
        Drawable currentBg = fgView.getBackground();
        Drawable rawSource = (currentBg instanceof SmartIconBackdrop.SeamlessForegroundDrawable)
                ? ORIG_FG_DRAWABLE.get(fgView)
                : currentBg;
        if (rawSource == null) {
            teardownPlayerSession(player);
            resetForegroundView(fgView);
            return null;
        }

        fgView.setScaleX(1.0f);
        fgView.setScaleY(1.0f);
        fgView.setTranslationX(0.0f);
        fgView.setTranslationY(0.0f);

        SmartIconBackdrop.Session session = SmartIconBackdrop.createSession(rawSource);
        if (session == null) {
            teardownPlayerSession(player);
            resetForegroundView(fgView);
            return null;
        }

        ORIG_FG_DRAWABLE.put(fgView, session.sourceDrawable);
        PLAYER_SESSIONS.put(player, session);
        lockForegroundGravityTopLeft(fgView);
        fgView.setBackground(session.foregroundDrawable);
        fgView.setPivotX(0.0f);
        fgView.setPivotY(0.0f);
        attachFgLayoutSync(fgView);

        if (bgView != null) {
            bgView.setBackground(session.backdropDrawable);
            bgView.setAlpha(session.backingAlpha);
        }
        return session;
    }

    private static void teardownPlayerSession(Object player) {
        if (player == null) {
            return;
        }
        SmartIconBackdrop.Session removed = PLAYER_SESSIONS.remove(player);
        Object container = Refl.call(player, "getContainerView");
        if (container == null) {
            return;
        }
        View fgView = asView(Refl.call(container, "getForegroundView"));
        if (fgView != null) {
            resetForegroundView(fgView);
        }
        View bgView = asView(Refl.call(container, "getBackgroundView"));
        if (bgView != null && (bgView.getBackground() instanceof SmartIconBackdrop.SeamlessBackdropDrawable
                || (removed != null && bgView.getBackground() == removed.backdropDrawable))) {
            bgView.setBackground(new ColorDrawable(0));
            bgView.setAlpha(1.0f);
        }
    }

    private static void resetForegroundView(View fgView) {
        if (fgView == null) {
            return;
        }
        detachFgLayoutSync(fgView);
        ACTIVE_FG_TARGET.remove(fgView);
        Drawable orig = ORIG_FG_DRAWABLE.remove(fgView);
        if (orig != null && fgView.getBackground() instanceof SmartIconBackdrop.SeamlessForegroundDrawable) {
            fgView.setBackground(orig);
        }
        fgView.setScaleX(1.0f);
        fgView.setScaleY(1.0f);
        fgView.setTranslationX(0.0f);
        fgView.setTranslationY(0.0f);
        restoreForegroundGravity(fgView);
    }

    private static void attachFgLayoutSync(View fgView) {
        if (FG_LAYOUT_LISTENERS.containsKey(fgView)) {
            return;
        }
        View.OnLayoutChangeListener listener = (v, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (!(v.getBackground() instanceof SmartIconBackdrop.SeamlessForegroundDrawable)) {
                return;
            }
            float[] desired = ACTIVE_FG_TARGET.get(v);
            if (desired == null || desired.length < 2) {
                return;
            }
            if (left != oldLeft || v.getTranslationX() != desired[0] - left) {
                v.setTranslationX(desired[0] - left);
            }
            if (top != oldTop || v.getTranslationY() != desired[1] - top) {
                v.setTranslationY(desired[1] - top);
            }
        };
        FG_LAYOUT_LISTENERS.put(fgView, listener);
        fgView.addOnLayoutChangeListener(listener);
    }

    private static void detachFgLayoutSync(View fgView) {
        View.OnLayoutChangeListener listener = FG_LAYOUT_LISTENERS.remove(fgView);
        if (listener != null) {
            fgView.removeOnLayoutChangeListener(listener);
        }
    }

    private static void lockForegroundGravityTopLeft(View fgView) {
        if (!(fgView.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return;
        }
        FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) fgView.getLayoutParams();
        synchronized (ORIG_FG_GRAVITY) {
            if (!ORIG_FG_GRAVITY.containsKey(fgView)) {
                ORIG_FG_GRAVITY.put(fgView, flp.gravity);
            }
        }
        // Explicit physical Gravity.LEFT keeps getLeft() at 0 across both LTR and RTL locales.
        int targetGravity = Gravity.TOP | Gravity.LEFT;
        if (flp.gravity != targetGravity) {
            flp.gravity = targetGravity;
            fgView.setLayoutParams(flp);
        }
    }

    private static void restoreForegroundGravity(View fgView) {
        Integer saved = ORIG_FG_GRAVITY.remove(fgView);
        if (saved != null && fgView.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) fgView.getLayoutParams();
            if (flp.gravity != saved) {
                flp.gravity = saved;
                fgView.setLayoutParams(flp);
            }
        }
    }

    private static void applyCustomIconGeometry(Object player) {
        int fitMode = getFitMode();
        if (!ModulePrefs.isModuleEnabled() || fitMode == ModulePrefs.APP_ICON_FIT_DEFAULT) {
            teardownPlayerSession(player);
            return;
        }
        SmartIconBackdrop.Session session = validateOrEnsureSession(player);
        if (session == null) {
            return;
        }
        Object output = Refl.get(player, "outputData");
        Object container = Refl.call(player, "getContainerView");
        if (output == null || container == null) {
            return;
        }

        View bgView = asView(Refl.call(container, "getBackgroundView"));
        View fgView = asView(Refl.call(container, "getForegroundView"));
        if (bgView == null || fgView == null) {
            return;
        }

        boolean isFixedOrientation = Boolean.TRUE.equals(Refl.get(player, "isFixedOrientation"));
        float rawBgW = getFloat(output, "getBgWidth", 0.0f);
        float rawBgH = getFloat(output, "getBgHeight", 0.0f);
        int cardW;
        int cardH;
        if (rawBgW > 0.0f && rawBgH > 0.0f) {
            cardW = Math.max(1, Math.round(isFixedOrientation ? rawBgH : rawBgW));
            cardH = Math.max(1, Math.round(isFixedOrientation ? rawBgW : rawBgH));
        } else {
            ViewGroup.LayoutParams bgLp = bgView.getLayoutParams();
            cardW = (bgLp != null && bgLp.width > 0) ? bgLp.width : bgView.getWidth();
            cardH = (bgLp != null && bgLp.height > 0) ? bgLp.height : bgView.getHeight();
        }
        if (cardW <= 0 || cardH <= 0) {
            return;
        }

        ViewGroup.LayoutParams fgLp = fgView.getLayoutParams();
        int fgBaseW = (fgLp != null && fgLp.width > 0) ? fgLp.width : fgView.getWidth();
        int fgBaseH = (fgLp != null && fgLp.height > 0) ? fgLp.height : fgView.getHeight();
        if (fgBaseW <= 0 || fgBaseH <= 0) {
            return;
        }

        float minDim = Math.min(cardW, cardH);
        float fgScaleOffset = isSinglePiece()
                ? 1.0f
                : clamp(getFloat(output, "getFgScaleOffset", 1.0f), 0.1f, 2.0f);
        float targetSize = minDim * fgScaleOffset;
        float targetLeft = (cardW - targetSize) * 0.5f;
        float targetTop = (fitMode == ModulePrefs.APP_ICON_FIT_TOP)
                ? 0.0f
                : (cardH - targetSize) * 0.5f;

        float bgOriginX = bgView.getLeft() + bgView.getTranslationX();
        float bgOriginY = bgView.getTop() + bgView.getTranslationY();
        float desiredX = bgOriginX + targetLeft;
        float desiredY = bgOriginY + targetTop;
        float[] targetArr = ACTIVE_FG_TARGET.get(fgView);
        if (targetArr == null || targetArr.length < 2) {
            targetArr = new float[2];
            ACTIVE_FG_TARGET.put(fgView, targetArr);
        }
        targetArr[0] = desiredX;
        targetArr[1] = desiredY;

        if (fgView.getBackground() != session.foregroundDrawable) {
            fgView.setBackground(session.foregroundDrawable);
        }
        fgView.setPivotX(0.0f);
        fgView.setPivotY(0.0f);
        fgView.setScaleX(targetSize / fgBaseW);
        fgView.setScaleY(targetSize / fgBaseH);
        fgView.setTranslationX(desiredX - fgView.getLeft());
        fgView.setTranslationY(desiredY - fgView.getTop());

        float windowAlpha = clamp(getFloat(output, "getWindowAlpha", 0.0f), 0.0f, 1.0f);
        session.updateGeometry(
                targetLeft,
                targetTop,
                targetLeft + targetSize,
                targetTop + targetSize,
                cardW,
                cardH,
                windowAlpha,
                fitMode == ModulePrefs.APP_ICON_FIT_CENTER);
    }

    private static void syncCustomBackdrop(Object player) {
        if (!isCustomFitActive()) {
            teardownPlayerSession(player);
            return;
        }
        SmartIconBackdrop.Session session = PLAYER_SESSIONS.get(player);
        if (session == null) {
            applyCustomIconGeometry(player);
            session = PLAYER_SESSIONS.get(player);
            if (session == null) {
                return;
            }
        }
        Object container = Refl.call(player, "getContainerView");
        if (container == null || Refl.call(container, "getCenterMostView") != null) {
            teardownPlayerSession(player);
            return;
        }
        View bgView = asView(Refl.call(container, "getBackgroundView"));
        if (bgView == null) {
            return;
        }
        if (bgView.getBackground() != session.backdropDrawable) {
            bgView.setBackground(session.backdropDrawable);
        }
        if (!session.transparentGlyph
                && session.rawCardRadius >= 0.0f
                && session.safeOutlineRadius >= 0.0f) {
            float desiredRadius = Math.min(session.rawCardRadius, session.safeOutlineRadius);
            syncViewOutlineRadius(bgView, desiredRadius);
            View containerView = asView(container);
            if (containerView != null && containerView.getClipToOutline()) {
                syncViewOutlineRadius(containerView, desiredRadius);
            }
        }
        View fgView = asView(Refl.call(container, "getForegroundView"));
        float targetBgAlpha;
        if (isNoTransparency()) {
            targetBgAlpha = session.backingAlpha;
        } else {
            float stockAlpha = bgView.getAlpha();
            float minSolidForMelt = fgView != null ? (fgView.getAlpha() * session.stretch) : 0.0f;
            targetBgAlpha = Math.max(stockAlpha, minSolidForMelt);
            targetBgAlpha = Math.min(targetBgAlpha, session.backingAlpha);
        }
        bgView.setAlpha(targetBgAlpha);
    }

    private static void syncViewOutlineRadius(View view, float desiredRadius) {
        Object tag = view.getTag();
        if (tag instanceof Float && Math.abs(((Float) tag) - desiredRadius) <= 1.0f) {
            return;
        }
        view.setTag(desiredRadius);
        view.invalidateOutline();
    }

    private static boolean isSetupEligiblePlayer(Object player) {
        if (!isCustomFitActive() || player == null) {
            return false;
        }
        if (TASK_LAUNCH_PLAYERS.contains(player)
                || Boolean.TRUE.equals(Refl.get(player, "isWidget"))
                || Boolean.TRUE.equals(Refl.get(player, "isMultiTargets"))
                || isRecentsTargetPlayer(player)) {
            return false;
        }
        // Samsung assigns inputData after setup(SetupData) in start()/startSpring()/setInputData(),
        // so null inputData during setup must be allowed and validated once bound.
        Object input = Refl.get(player, "inputData");
        if (input != null && !isEligibleOpaqueIcon(input)) {
            return false;
        }
        Object container = Refl.call(player, "getContainerView");
        return container == null || Refl.call(container, "getCenterMostView") == null;
    }

    private static View asView(Object obj) {
        return (obj instanceof View) ? (View) obj : null;
    }

    private static boolean isRecentsTargetPlayer(Object player) {
        if (player == null) {
            return false;
        }
        return isRecentsTargetObject(Refl.call(player, "getOriginalView"));
    }

    private static boolean isRecentsTargetObject(Object obj) {
        if (obj == null) {
            return false;
        }
        if (isRecentsClassName(obj.getClass().getName())) {
            return true;
        }
        if (obj instanceof View view) {
            android.view.ViewParent parent = view.getParent();
            if (parent != null && isRecentsClassName(parent.getClass().getName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRecentsClassName(String name) {
        if (name == null) {
            return false;
        }
        return name.contains("TaskView")
                || name.contains("TaskScene")
                || name.contains("Recents")
                || name.contains("RecentView")
                || name.contains("Overview");
    }

    /** Returns {@code {inputData, outputData}} when eligible for opaque icon hooks, else null. */
    private static Object[] getEligiblePlayerData(Object player) {
        if (!isActive() || player == null) {
            return null;
        }
        if (TASK_LAUNCH_PLAYERS.contains(player)
                || Boolean.TRUE.equals(Refl.get(player, "isWidget"))
                || Boolean.TRUE.equals(Refl.get(player, "isMultiTargets"))
                || isRecentsTargetPlayer(player)) {
            return null;
        }
        Object input = Refl.get(player, "inputData");
        Object output = Refl.get(player, "outputData");
        if (input == null || output == null || !isEligibleOpaqueIcon(input)) {
            return null;
        }
        return new Object[] {input, output};
    }

    private static int getTargetOutlineOffset(Object player) {
        if (!isCustomFitActive() || player == null) {
            return 0;
        }
        SmartIconBackdrop.Session session = PLAYER_SESSIONS.get(player);
        return session != null ? session.targetOutlineOffset : 0;
    }

    private static void enforceSinglePieceAndOpacity(
            Object player, Object input, Object output, float progress, int mode) {
        if (isSinglePiece()) {
            Refl.call(output, "setOutlineOffset", getTargetOutlineOffset(player));
            Refl.call(output, "setFgScaleOffset", 1.0f);
        }
        if (!isNoTransparency()) {
            return;
        }

        // Keep card container and backing 100% solid so wallpaper never bleeds through.
        Refl.call(output, "setContainerAlpha", 1.0f);
        Refl.call(output, "setBgAlpha", 1.0f);

        if (mode == MODE_MOVING) {
            Refl.call(output, "setWindowAlpha", 1.0f);
            Refl.call(output, "setFgAlpha", 0.0f);
            return;
        }

        boolean isForward = getBool(input, "isForward", true);
        float startWinAlpha = clamp(getFloat(input, "getStartWindowAlpha", 0.0f), 0.0f, 1.0f);
        float p = clamp(progress, 0.0f, 1.0f);

        if (isForward) {
            applyOpenOpacity(output, p, startWinAlpha);
        } else {
            applyCloseOpacity(output, p, startWinAlpha, mode);
        }
    }

    private static void applyOpenOpacity(Object output, float p, float startWinAlpha) {
        if (startWinAlpha > 0.15f) {
            // Interruptible reverse-to-open: keep live app solid without flashing back to icon,
            // and keep the icon backing beneath until the app window reaches full opacity.
            float u = smoothstep(p / 0.06f);
            float winAlpha = startWinAlpha + ((1.0f - startWinAlpha) * u);
            Refl.call(output, "setWindowAlpha", winAlpha);
            Refl.call(output, "setFgAlpha", winAlpha >= 0.99f ? 0.0f : 1.0f);
            return;
        }

        float tStart;
        float tEnd;
        if (isGenieActive()) {
            // Exact iOS 27 cross-fade window measured from real ios 27 animation.mp4 (~36ms..127ms)
            tStart = 0.06f;
            tEnd = 0.21f;
        } else {
            tStart = 0.03f + ((HANDOFF_POINT - 0.10f) * 0.35f);
            tEnd = Math.min(0.45f, tStart + 0.06f);
        }
        if (p < tStart) {
            Refl.call(output, "setWindowAlpha", 0.0f);
            Refl.call(output, "setFgAlpha", 1.0f);
        } else if (p < tEnd) {
            // Keep opaque icon beneath during the cross-fade so no blank background frame appears.
            float u = smoothstep((p - tStart) / (tEnd - tStart));
            Refl.call(output, "setWindowAlpha", u);
            Refl.call(output, "setFgAlpha", 1.0f);
        } else {
            Refl.call(output, "setWindowAlpha", 1.0f);
            Refl.call(output, "setFgAlpha", 0.0f);
        }
    }

    private static void applyCloseOpacity(
            Object output, float p, float startWinAlpha, int mode) {
        if (startWinAlpha <= 0.10f || getFloat(output, "getRotation", 0.0f) != 0.0f) {
            // Launch cancelled before app appeared, or orientation changed: stay cleanly on solid icon.
            Refl.call(output, "setWindowAlpha", 0.0f);
            Refl.call(output, "setFgAlpha", 1.0f);
            return;
        }

        boolean genieActive = isGenieActive();
        float effectiveP = p;
        if (mode == MODE_VALUE) {
            float posP = clamp(getFloat(output, "getPositionProgress", p), 0.0f, 1.0f);
            effectiveP = genieActive ? posP : Math.max(p, posP * 0.88f);
        }

        float tStart;
        float tEnd;
        if (genieActive) {
            // Exact iOS 27 close cross-fade measured from real ios 27 animation.mp4 (minimized 0.70..0.89)
            tStart = 0.70f;
            tEnd = 0.89f;
        } else {
            tEnd = clamp(1.04f - (HANDOFF_POINT * 0.70f), 0.45f, 0.95f);
            tStart = Math.max(0.20f, tEnd - 0.07f);
        }
        if (effectiveP < tStart) {
            Refl.call(output, "setWindowAlpha", startWinAlpha);
            Refl.call(output, "setFgAlpha", startWinAlpha < 0.98f ? 1.0f : 0.0f);
        } else if (effectiveP < tEnd) {
            // Solid icon sits underneath ready at 100% while app surface dissolves smoothly into the icon.
            float u = smoothstep((effectiveP - tStart) / (tEnd - tStart));
            Refl.call(output, "setWindowAlpha", startWinAlpha * (1.0f - u));
            Refl.call(output, "setFgAlpha", 1.0f);
        } else {
            Refl.call(output, "setWindowAlpha", 0.0f);
            Refl.call(output, "setFgAlpha", 1.0f);
        }
    }

    private static boolean isEligibleOpaqueIcon(Object input) {
        return !getBool(input, "isTranslucent", false)
                && !getBool(input, "getNeedTopWindowOnly", false)
                && !getBool(input, "isMultiTargets", false);
    }

    private static int hookGetter(
            Class<?> cls, String methodName, Supplier<?> value, BooleanSupplier condition) {
        return Refl.hookAll(cls, methodName,
                SafeHook.after(cls.getSimpleName() + "." + methodName, param -> {
                    if (isActive() && condition.getAsBoolean()) {
                        param.setResult(value.get());
                    }
                }));
    }

    private static volatile long cachedPrefsVersion = Long.MIN_VALUE;
    private static volatile boolean cachedModuleEnabled;
    private static volatile boolean cachedNoTransparency;
    private static volatile boolean cachedSinglePiece;
    private static volatile int cachedFitMode;
    private static volatile boolean cachedGenieActive;

    private static void ensurePrefsFresh() {
        long ver = ModulePrefs.getVersion();
        if (cachedPrefsVersion == ver) {
            return;
        }
        boolean enabled = ModulePrefs.isModuleEnabled();
        cachedModuleEnabled = enabled;
        cachedNoTransparency = ModulePrefs.getBoolean(
                ModulePrefs.KEY_APP_NO_TRANSPARENCY, ModulePrefs.DEF_APP_NO_TRANSPARENCY);
        cachedSinglePiece = ModulePrefs.getBoolean(
                ModulePrefs.KEY_APP_SINGLE_PIECE, ModulePrefs.DEF_APP_SINGLE_PIECE);
        cachedFitMode = enabled ? ModulePrefs.getAppIconFitMode() : ModulePrefs.APP_ICON_FIT_DEFAULT;
        cachedGenieActive = ModulePrefs.getBoolean(
                        ModulePrefs.KEY_GENIE_ENABLED, ModulePrefs.DEF_GENIE_ENABLED)
                || ModulePrefs.getBoolean(
                        ModulePrefs.KEY_BA31K_ENABLED, ModulePrefs.DEF_BA31K_ENABLED);
        cachedPrefsVersion = ver;
    }

    private static boolean isActive() {
        ensurePrefsFresh();
        return cachedModuleEnabled
                && (cachedNoTransparency
                        || cachedSinglePiece
                        || cachedFitMode != ModulePrefs.APP_ICON_FIT_DEFAULT);
    }

    private static int getFitMode() {
        ensurePrefsFresh();
        return cachedFitMode;
    }

    private static boolean isCustomFitActive() {
        ensurePrefsFresh();
        return cachedModuleEnabled && cachedFitMode != ModulePrefs.APP_ICON_FIT_DEFAULT;
    }

    private static boolean isNoTransparency() {
        ensurePrefsFresh();
        return cachedNoTransparency;
    }

    private static boolean isSinglePiece() {
        ensurePrefsFresh();
        return cachedSinglePiece;
    }

    private static boolean isGenieActive() {
        ensurePrefsFresh();
        return cachedGenieActive;
    }

    private static boolean getBool(Object obj, String method, boolean fallback) {
        Object res = Refl.call(obj, method);
        return (res instanceof Boolean) ? (Boolean) res : fallback;
    }

    private static float getFloat(Object obj, String method, float fallback) {
        Object res = Refl.call(obj, method);
        return (res instanceof Number) ? ((Number) res).floatValue() : fallback;
    }

    private static float smoothstep(float x) {
        float t = clamp(x, 0.0f, 1.0f);
        return t * t * (3.0f - (2.0f * t));
    }

    private static void setOutputMode(Object output, int mode) {
        if (output == null) {
            return;
        }
        synchronized (MODE_ENTRIES) {
            Iterator<ModeEntry> it = MODE_ENTRIES.iterator();
            boolean updated = false;
            while (it.hasNext()) {
                ModeEntry entry = it.next();
                Object cur = entry.ref.get();
                if (cur == null) {
                    it.remove();
                } else if (cur == output) {
                    entry.mode = mode;
                    updated = true;
                }
            }
            if (!updated) {
                MODE_ENTRIES.add(new ModeEntry(output, mode));
            }
        }
    }

    private static int getOutputMode(Object output) {
        if (output == null) {
            return MODE_UNKNOWN;
        }
        synchronized (MODE_ENTRIES) {
            Iterator<ModeEntry> it = MODE_ENTRIES.iterator();
            while (it.hasNext()) {
                ModeEntry entry = it.next();
                Object cur = entry.ref.get();
                if (cur == null) {
                    it.remove();
                } else if (cur == output) {
                    return entry.mode;
                }
            }
        }
        return MODE_UNKNOWN;
    }

    private static float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }
}
