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

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Display;
import android.view.SurfaceControl;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.Refl;
import io.orvex.oneui.xposed.SafeHook;
import io.orvex.oneui.xposed.XLog;
import io.orvex.oneui.xposed.util.FramePacer;
import io.orvex.oneui.xposed.util.FramePacingPolicy;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Installs Xposed hooks targeting System UI ({@code com.android.systemui})
 * for smooth unlock-into-app zoom transitions.
 */
public final class SystemUiHooks {
    private static final String UNLOCK_CONTROLLER =
            "com.android.systemui.keyguard.KeyguardSecLegacyUnlockAnimationControllerImpl";
    private static final long GIVE_UP_MS = 4000L;
    private static final long READY_FALLBACK_MS = 700L;

    private static long aAnchor;
    private static long aDelay;
    private static long aStart;
    private static long aStartNs;
    private static long aAnchorNs;
    private static long aDelayNs;
    private static Object activeController;
    private static boolean choreographerActive;
    private static final FramePacer unlockPacer = new FramePacer();
    private static Display display;
    private static ValueAnimator lastAnimator;
    private static int playingCount;
    private static PowerManager powerManager;
    private static boolean wakingUp;
    private static volatile boolean zooming;
    private static boolean enabled = ModulePrefs.DEF_APP_UNLOCK_ENABLED;
    private static float startScale = ModulePrefs.DEF_APP_ZOOM_SCALE / 100.0f;
    private static int durationMs = ModulePrefs.DEF_APP_ZOOM_DURATION;
    private static volatile float appAlpha = 1.0f;
    private static final List<ValueAnimator> stockAnimators = new ArrayList<>();

    private SystemUiHooks() {
    }

    public static void install(ClassLoader classLoader) {
        ModulePrefs.watchRemote();
        FramePacingPolicy.ensureInitialized();
        Class<?> cls = Refl.findClass(UNLOCK_CONTROLLER, classLoader);
        if (cls == null) {
            XLog.i("SystemUiHooks: " + UNLOCK_CONTROLLER + " not found");
            return;
        }

        SafeHook unlockHook = new SafeHook("playAppUnlockAnimation") {
            @Override
            protected void before(XC_MethodHook.MethodHookParam param) {
                Object ctrl = resolveController(param);
                if (ctrl == null || Boolean.TRUE.equals(Refl.getQuiet(ctrl, "isLauncherActivity"))) {
                    return;
                }
                endStockAnimators();
                playingCount++;
                ensureServices();
                loadSettings();
                wakingUp = !isScreenInteractive();
            }

            @Override
            protected void after(XC_MethodHook.MethodHookParam param) {
                Object ctrl = resolveController(param);
                if (ctrl == null || Boolean.TRUE.equals(Refl.getQuiet(ctrl, "isLauncherActivity"))) {
                    return;
                }
                if (playingCount > 0) {
                    playingCount--;
                }
                if (!ModulePrefs.isModuleEnabled() || !enabled) {
                    return;
                }
                startAppUnlockZoom(ctrl);
            }
        };
        int hooks = Refl.hookAllQuiet(cls, "playAppUnlockAnimation", unlockHook);
        if (hooks == 0) {
            hooks += Refl.hookAll(cls, "access$playUnlockAnimation", unlockHook);
        }
        hooks += Refl.hookAllQuiet(
                cls,
                "getUnlockAnimationDuration",
                SafeHook.after("getUnlockAnimationDuration", param -> {
                    if (!ModulePrefs.isModuleEnabled() || !enabled || param.thisObject == null) {
                        return;
                    }
                    if (Boolean.TRUE.equals(Refl.getQuiet(param.thisObject, "isLauncherActivity"))) {
                        return;
                    }
                    param.setResult(Long.valueOf(durationMs + (wakingUp ? 1000L : 0L)));
                }));

        hooks += Refl.hookAll(
                cls,
                "updateLeashAlpha",
                SafeHook.before("updateLeashAlpha", param -> {
                    if (!zooming
                            || SystemClock.uptimeMillis() - aStart >= 3000L
                            || param.args == null
                            || param.args.length == 0
                            || !(param.args[0] instanceof Float)) {
                        return;
                    }
                    float current = (Float) param.args[0];
                    param.args[0] = Math.max(current, appAlpha);
                }));

        try {
            Method setDuration = ValueAnimator.class.getDeclaredMethod("setDuration", Long.TYPE);
            XposedBridge.hookMethod(
                    setDuration,
                    SafeHook.before("ValueAnimator.setDuration", param -> {
                        if (playingCount <= 0 || !ModulePrefs.isModuleEnabled() || !enabled) {
                            return;
                        }
                        long d = (Long) param.args[0];
                        long stretch = durationMs + (wakingUp ? 1000L : 0L);
                        if (d <= 0L || d >= stretch || !isInsideUnlockController()) {
                            return;
                        }
                        param.args[0] = stretch;
                        if (param.thisObject instanceof ValueAnimator) {
                            stockAnimators.add((ValueAnimator) param.thisObject);
                        }
                    }));
            hooks++;
        } catch (Throwable t) {
            XLog.e("SystemUiHooks: failed to hook ValueAnimator.setDuration", t);
        }

        XLog.i("SystemUiHooks installed: hooks=" + hooks);
    }

    private static void loadSettings() {
        ModulePrefs.watchRemote();
        enabled = ModulePrefs.getBoolean(
                ModulePrefs.KEY_APP_UNLOCK_ENABLED, ModulePrefs.DEF_APP_UNLOCK_ENABLED);
        startScale = ModulePrefs.getInt(
                ModulePrefs.KEY_APP_ZOOM_SCALE, ModulePrefs.DEF_APP_ZOOM_SCALE) / 100.0f;
        durationMs = Math.max(
                100,
                ModulePrefs.getInt(
                        ModulePrefs.KEY_APP_ZOOM_DURATION, ModulePrefs.DEF_APP_ZOOM_DURATION));
    }

    private static void ensureServices() {
        if (display != null && powerManager != null) {
            return;
        }
        try {
            Context ctx = (Context) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication")
                    .invoke(null);
            if (ctx == null) {
                return;
            }
            DisplayManager dm = ctx.getSystemService(DisplayManager.class);
            if (dm != null) {
                display = dm.getDisplay(0);
            }
            powerManager = ctx.getSystemService(PowerManager.class);
        } catch (Throwable t) {
            XLog.e("SystemUiHooks: ensureServices failed", t);
        }
    }

    private static boolean isScreenInteractive() {
        try {
            if (display == null || display.getState() == Display.STATE_ON) {
                return powerManager == null || powerManager.isInteractive();
            }
            return false;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isInsideUnlockController() {
        for (StackTraceElement el : Thread.currentThread().getStackTrace()) {
            if (el.getClassName().contains("KeyguardSecLegacyUnlockAnimationControllerImpl")) {
                return true;
            }
        }
        return false;
    }

    private static void endStockAnimators() {
        stopPacedZoom();
        if (lastAnimator != null && lastAnimator.isRunning()) {
            lastAnimator.cancel();
        }
        lastAnimator = null;
        zooming = false;
        appAlpha = 1.0f;
        Object[] snapshot = stockAnimators.toArray();
        stockAnimators.clear();
        for (Object item : snapshot) {
            ValueAnimator anim = (ValueAnimator) item;
            if (anim.isRunning()) {
                anim.end();
            }
        }
    }

    private static void stopPacedZoom() {
        if (choreographerActive) {
            choreographerActive = false;
            try {
                Choreographer.getInstance().removeFrameCallback(UNLOCK_FRAME_CALLBACK);
            } catch (Throwable ignored) {
            }
        }
        activeController = null;
        unlockPacer.reset();
    }

    private static final Choreographer.FrameCallback UNLOCK_FRAME_CALLBACK =
            frameTimeNanos -> onPacedAppUnlockFrame(frameTimeNanos);

    private static void startAppUnlockZoom(final Object controller) {
        Object delayObj = Refl.get(controller, "animStartDelay");
        long delay = delayObj instanceof Long ? (Long) delayObj : 0L;
        aStart = SystemClock.uptimeMillis();
        aAnchor = 0L;
        aDelay = delay;
        measureLeashBounds(controller);
        appAlpha = 0.0f;
        zooming = true;

        FramePacingPolicy.ensureInitialized();
        if (FramePacingPolicy.isEnabled()) {
            aStartNs = System.nanoTime();
            aAnchorNs = 0L;
            aDelayNs = delay * 1_000_000L;
            activeController = controller;
            unlockPacer.reset();
            choreographerActive = true;
            Choreographer.getInstance().postFrameCallback(UNLOCK_FRAME_CALLBACK);
            return;
        }

        ValueAnimator anim = ValueAnimator.ofFloat(0.0f, 1.0f);
        anim.setDuration(durationMs + delay + 3000L);
        anim.addUpdateListener(va -> onAppUnlockFrame(controller, va));
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                appAlpha = 1.0f;
                zooming = false;
            }
        });
        lastAnimator = anim;
        anim.start();
    }

    private static void onPacedAppUnlockFrame(long frameTimeNanos) {
        if (!choreographerActive || activeController == null) {
            return;
        }
        try {
            long nowNs = (frameTimeNanos > 0L) ? frameTimeNanos : System.nanoTime();
            if (!unlockPacer.ready(
                    nowNs,
                    FramePacingPolicy.getAnimationFps(),
                    FramePacingPolicy.getCapturePacingHz())) {
                Choreographer.getInstance().postFrameCallback(UNLOCK_FRAME_CALLBACK);
                return;
            }
            Object ctrl = activeController;
            Object leash = Refl.get(ctrl, "curLeash");
            if (leash instanceof SurfaceControl
                    && ((SurfaceControl) leash).isValid()
                    && Refl.get(ctrl, "curTransaction") != null) {
                if (aAnchorNs == 0L) {
                    if (!isScreenInteractive()
                            && (nowNs - aStartNs) <= READY_FALLBACK_MS * 1_000_000L) {
                        Choreographer.getInstance().postFrameCallback(UNLOCK_FRAME_CALLBACK);
                        return;
                    }
                    aAnchorNs = nowNs;
                }
                long elapsedNs = (nowNs - aAnchorNs) - aDelayNs;
                float x = settleCurveNs(elapsedNs);
                boolean done = x >= 1.0f;
                float scale = startScale + ((1.0f - startScale) * x);
                Refl.set(ctrl, "reqLeashScale", scale);
                double fadeDenomNs = durationMs * 0.6d * 1_000_000.0d;
                appAlpha = elapsedNs < 0L
                        ? 0.0f
                        : (float) Math.min(1.0d, (double) elapsedNs / Math.max(1.0d, fadeDenomNs));
                Object curAlpha = Refl.get(ctrl, "reqLeashAlpha");
                if (!(curAlpha instanceof Float) || (Float) curAlpha < appAlpha) {
                    Refl.set(ctrl, "reqLeashAlpha", appAlpha);
                }
                Refl.call(ctrl, "applyTransaction");
                if (done) {
                    finishPacedZoom();
                } else {
                    Choreographer.getInstance().postFrameCallback(UNLOCK_FRAME_CALLBACK);
                }
                return;
            }
            if ((nowNs - aStartNs) > GIVE_UP_MS * 1_000_000L) {
                finishPacedZoom();
            } else {
                Choreographer.getInstance().postFrameCallback(UNLOCK_FRAME_CALLBACK);
            }
        } catch (Throwable t) {
            XLog.e("SystemUiHooks: paced frame error", t);
            finishPacedZoom();
        }
    }

    private static void finishPacedZoom() {
        stopPacedZoom();
        appAlpha = 1.0f;
        zooming = false;
    }

    private static float settleCurveNs(long elapsedNs) {
        if (elapsedNs <= 0L) {
            return 0.0f;
        }
        double omega = 6.2d / (durationMs / 1000.0d);
        double x = 1.0d - Math.exp(-omega * (elapsedNs * 1e-9d));
        return x >= 0.998d ? 1.0f : (float) x;
    }

    private static void onAppUnlockFrame(Object ctrl, ValueAnimator anim) {
        try {
            long now = SystemClock.uptimeMillis();
            Object leash = Refl.get(ctrl, "curLeash");
            if (leash instanceof SurfaceControl
                    && ((SurfaceControl) leash).isValid()
                    && Refl.get(ctrl, "curTransaction") != null) {
                if (aAnchor == 0L) {
                    if (!isScreenInteractive() && now - aStart <= READY_FALLBACK_MS) {
                        return;
                    }
                    aAnchor = now;
                }
                long elapsed = (now - aAnchor) - aDelay;
                float x = settleCurve(elapsed);
                boolean done = x >= 1.0f;
                float scale = startScale + ((1.0f - startScale) * x);
                Refl.set(ctrl, "reqLeashScale", scale);
                appAlpha = elapsed < 0L ? 0.0f : Math.min(1.0f, elapsed / (durationMs * 0.6f));
                Object curAlpha = Refl.get(ctrl, "reqLeashAlpha");
                if (!(curAlpha instanceof Float) || (Float) curAlpha < appAlpha) {
                    Refl.set(ctrl, "reqLeashAlpha", appAlpha);
                }
                Refl.call(ctrl, "applyTransaction");
                if (done) {
                    anim.cancel();
                }
                return;
            }
            if (now - aStart > GIVE_UP_MS) {
                anim.cancel();
            }
        } catch (Throwable t) {
            XLog.e("SystemUiHooks: frame error", t);
            anim.cancel();
        }
    }

    private static float settleCurve(long elapsedMs) {
        if (elapsedMs <= 0L) {
            return 0.0f;
        }
        double omega = 6.2d / (durationMs / 1000.0d);
        double x = 1.0d - Math.exp((-omega * elapsedMs) / 1000.0d);
        return x >= 0.998d ? 1.0f : (float) x;
    }

    private static Object resolveController(XC_MethodHook.MethodHookParam param) {
        if (param.thisObject != null) {
            return param.thisObject;
        }
        return (param.args != null && param.args.length > 0) ? param.args[0] : null;
    }

    private static void measureLeashBounds(Object controller) {
        Object width = Refl.get(controller, "curLeashWidth");
        if (width instanceof Float && (Float) width > 0.0f) {
            return;
        }
        Object surfaces = Refl.getQuiet(controller, "surfaceBehindRemoteAnimationTargets");
        if (surfaces == null) {
            surfaces = Refl.getQuiet(controller, "surfacesBehind");
        }
        if (!(surfaces instanceof Object[]) || ((Object[]) surfaces).length == 0) {
            return;
        }
        Object taskInfo = Refl.get(((Object[]) surfaces)[0], "taskInfo");
        Object config = Refl.get(taskInfo, "configuration");
        Object winConfig = Refl.get(config, "windowConfiguration");
        Object boundsObj = Refl.call(winConfig, "getBounds");
        if (boundsObj instanceof Rect && !((Rect) boundsObj).isEmpty()) {
            Rect bounds = (Rect) boundsObj;
            Refl.set(controller, "curLeashWidth", (float) bounds.width());
            Refl.set(controller, "curLeashHeight", (float) bounds.height());
        }
    }
}
