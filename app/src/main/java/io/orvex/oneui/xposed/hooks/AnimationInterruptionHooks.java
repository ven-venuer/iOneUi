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

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.Refl;
import io.orvex.oneui.xposed.SafeHook;
import io.orvex.oneui.xposed.XLog;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Keeps One UI Home transitions continuous when the user re-enters an app before
 * the previous animation ends: retarget/merge up to ~97% progress, deduplicate
 * duplicate cancels, and recover from a stuck running flag.
 */
public final class AnimationInterruptionHooks {
    private static final String RUNNER_CLASS = "com.honeyspace.transition.ShellAnimationRunner";
    private static final String MANAGER_CLASS = "com.honeyspace.transition.ShellTransitionManager";
    private static final String OTHER_APP_WHILE_OPEN_CLASS =
            "com.honeyspace.transition.ShellTransitionManager$launchOptions$3";
    private static final String OTHER_APP_WHILE_CLOSE_CLASS =
            "com.honeyspace.transition.ShellTransitionManager$getLaunchOptions$2$1";
    private static final String DELAY_KT_CLASS = "kotlinx.coroutines.DelayKt";

    private static final String RESULT_FIELD = "animationResult";
    private static final float MERGE_MIN_PROGRESS = 0.9f;
    private static final float MERGE_MAX_PROGRESS = 0.97f;
    private static final long WATCHDOG_TIMEOUT_MS = 1000L;
    private static final long PARALLEL_LAUNCH_DELAY_MS = 12L;

    private static final Runnable NOOP = () -> {
    };

    private static final Map<Object, Object> PENDING_RETARGET =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Object> LAST_CANCELLED_RESULT =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Object NULL_RESULT_SENTINEL = new Object();
    private static final ThreadLocal<int[]> PARALLEL_LAUNCH_DELAY_DEPTH =
            ThreadLocal.withInitial(() -> new int[1]);

    private static final AtomicInteger RETARGETS = new AtomicInteger();
    private static final AtomicInteger MERGE_OVERRIDES = new AtomicInteger();
    private static final AtomicInteger DUPLICATE_CANCELS = new AtomicInteger();
    private static final AtomicInteger WATCHDOG_CLEARS = new AtomicInteger();
    private static final AtomicInteger PARALLEL_DELAY_TRIMS = new AtomicInteger();

    private static Handler mainHandler;
    private static Class<?> managerClass;
    private static Object transitionRunningFlow;
    private static volatile boolean watchdogArmed;
    private static volatile long lastActivityUptime;

    private AnimationInterruptionHooks() {
    }

    public static void install(ClassLoader classLoader) {
        Class<?> runnerClass = Refl.findClass(RUNNER_CLASS, classLoader);
        managerClass = Refl.findClass(MANAGER_CLASS, classLoader);
        mainHandler = new Handler(Looper.getMainLooper());

        int count = 0;
        int startHooks = Refl.hookAllQuiet(
                runnerClass,
                "onAnimationStart$lambda$5",
                SafeHook.before("ShellAnimationRunner.start", AnimationInterruptionHooks::beforeAnimationStart));
        startHooks += Refl.hookAllQuiet(
                runnerClass,
                "onAnimationStart$lambda$5",
                SafeHook.after("ShellAnimationRunner.start.end", AnimationInterruptionHooks::afterAnimationStart));
        if (startHooks == 0) {
            startHooks += Refl.hookAll(
                    runnerClass,
                    "onAnimationStart$lambda$4",
                    SafeHook.before("ShellAnimationRunner.start", AnimationInterruptionHooks::beforeAnimationStart));
            startHooks += Refl.hookAll(
                    runnerClass,
                    "onAnimationStart$lambda$4",
                    SafeHook.after("ShellAnimationRunner.start.end", AnimationInterruptionHooks::afterAnimationStart));
        }
        count += startHooks;
        count += Refl.hookAll(
                runnerClass,
                "finishExistingAnimation",
                SafeHook.before("ShellAnimationRunner.finishExisting", AnimationInterruptionHooks::beforeFinishExisting));
        count += Refl.hookAll(
                runnerClass,
                "onAnimationCancelled",
                SafeHook.before("ShellAnimationRunner.cancelled", AnimationInterruptionHooks::beforeAnimationCancelled));
        count += Refl.hookAll(
                runnerClass,
                "setCallbacks",
                SafeHook.before("ShellAnimationRunner.setCallbacks", param -> {
                    if (param.thisObject != null) {
                        LAST_CANCELLED_RESULT.remove(param.thisObject);
                    }
                }));
        count += Refl.hookAll(
                runnerClass,
                "setDelegate",
                SafeHook.before("ShellAnimationRunner.setDelegate", param -> {
                    if (param.thisObject != null) {
                        LAST_CANCELLED_RESULT.remove(param.thisObject);
                    }
                }));
        int mergeHooks = Refl.hookAllQuiet(
                runnerClass,
                "setMergeFilter$lambda$6",
                SafeHook.after("ShellAnimationRunner.mergeFilter", AnimationInterruptionHooks::afterMergeFilter));
        if (mergeHooks == 0) {
            mergeHooks += Refl.hookAll(
                    runnerClass,
                    "setMergeFilter$lambda$0",
                    SafeHook.after("ShellAnimationRunner.mergeFilter", AnimationInterruptionHooks::afterMergeFilter));
        }
        count += mergeHooks;
        int fastFinishHooks = Refl.hookAllQuiet(
                managerClass,
                "fastFinishAndWaitForFinishCallback",
                SafeHook.before("ShellTransitionManager.fastFinish", AnimationInterruptionHooks::beforeFastFinish));
        fastFinishHooks += Refl.hookAllQuiet(
                managerClass,
                "fastFinishAndWaitForFinishCallback",
                SafeHook.after("ShellTransitionManager.fastFinish.end", AnimationInterruptionHooks::afterFastFinish));
        if (fastFinishHooks == 0) {
            fastFinishHooks += Refl.hookAll(
                    managerClass,
                    "finishRunningTransition",
                    SafeHook.before("ShellTransitionManager.finishRunning", AnimationInterruptionHooks::beforeFastFinish));
            fastFinishHooks += Refl.hookAll(
                    managerClass,
                    "finishRunningTransition",
                    SafeHook.after("ShellTransitionManager.finishRunning.end", AnimationInterruptionHooks::afterFastFinish));
        }
        count += fastFinishHooks;
        count += Refl.hookAll(
                managerClass,
                "finishGestureTransition",
                SafeHook.before("ShellTransitionManager.finishGesture", AnimationInterruptionHooks::beforeFinishGesture));
        count += installParallelLaunchDelayHooks(classLoader);

        XLog.i("AnimationInterruptionHooks installed: hooks=" + count);
    }

    private static int installParallelLaunchDelayHooks(ClassLoader classLoader) {
        int coroutineHooks = 0;
        Class<?> otherWhileOpenCls = Refl.findClass(OTHER_APP_WHILE_OPEN_CLASS, classLoader);
        if (otherWhileOpenCls != null) {
            coroutineHooks += Refl.hookAll(
                    otherWhileOpenCls,
                    "invokeSuspend",
                    SafeHook.before("ShellTransitionManager.launchOptions$3.begin", param -> {
                        PARALLEL_LAUNCH_DELAY_DEPTH.get()[0]++;
                    }));
            coroutineHooks += Refl.hookAll(
                    otherWhileOpenCls,
                    "invokeSuspend",
                    SafeHook.after("ShellTransitionManager.launchOptions$3.end", param -> {
                        int[] depth = PARALLEL_LAUNCH_DELAY_DEPTH.get();
                        if (depth[0] > 0) {
                            depth[0]--;
                        }
                    }));
        }
        Class<?> otherWhileCloseCls = Refl.findClass(OTHER_APP_WHILE_CLOSE_CLASS, classLoader);
        if (otherWhileCloseCls != null) {
            coroutineHooks += Refl.hookAll(
                    otherWhileCloseCls,
                    "invokeSuspend",
                    SafeHook.before("ShellTransitionManager.getLaunchOptions$2$1.begin", param -> {
                        PARALLEL_LAUNCH_DELAY_DEPTH.get()[0]++;
                    }));
            coroutineHooks += Refl.hookAll(
                    otherWhileCloseCls,
                    "invokeSuspend",
                    SafeHook.after("ShellTransitionManager.getLaunchOptions$2$1.end", param -> {
                        int[] depth = PARALLEL_LAUNCH_DELAY_DEPTH.get();
                        if (depth[0] > 0) {
                            depth[0]--;
                        }
                    }));
        }
        if (coroutineHooks == 0) {
            return 0;
        }
        Class<?> delayKtCls = Refl.findClass(DELAY_KT_CLASS, classLoader);
        int delayHooks = Refl.hookAll(
                delayKtCls,
                "delay",
                SafeHook.before("DelayKt.delay.parallel", AnimationInterruptionHooks::beforeParallelLaunchDelay));
        return coroutineHooks + delayHooks;
    }

    private static void beforeParallelLaunchDelay(XC_MethodHook.MethodHookParam param) {
        int[] depth = PARALLEL_LAUNCH_DELAY_DEPTH.get();
        if (depth[0] <= 0 || !ModulePrefs.isAnimRetargetEnabled()) {
            return;
        }
        if (param.args == null || param.args.length != 2 || !(param.args[0] instanceof Long delayMs)) {
            return;
        }
        long ms = delayMs.longValue();
        if (ms > PARALLEL_LAUNCH_DELAY_MS && ms <= 60L) {
            param.args[0] = Long.valueOf(PARALLEL_LAUNCH_DELAY_MS);
            int total = PARALLEL_DELAY_TRIMS.incrementAndGet();
            if (total <= 3 || (total % 25) == 0) {
                XLog.i("trimmed parallel launch delay " + ms + "ms -> "
                        + PARALLEL_LAUNCH_DELAY_MS + "ms (total=" + total + ")");
            }
        }
    }

    private static void beforeAnimationStart(XC_MethodHook.MethodHookParam param) {
        Object runner = firstArg(param);
        if (runner == null) {
            return;
        }
        LAST_CANCELLED_RESULT.remove(runner);
        PENDING_RETARGET.remove(runner);

        Object oldResult = Refl.get(runner, RESULT_FIELD);
        if (oldResult == null || !ModulePrefs.isAnimRetargetEnabled()) {
            return;
        }
        if (Boolean.TRUE.equals(Refl.call(oldResult, "getFinished"))) {
            return;
        }
        float progress = currentProgress(runner);
        if (progress < 0.0f || progress > MERGE_MAX_PROGRESS) {
            return;
        }
        PENDING_RETARGET.put(runner, oldResult);
        XLog.i("retarget armed, progress=" + progress);
    }

    private static void afterAnimationStart(XC_MethodHook.MethodHookParam param) {
        Object runner = firstArg(param);
        if (runner != null) {
            PENDING_RETARGET.remove(runner);
        }
    }

    private static void beforeFinishExisting(XC_MethodHook.MethodHookParam param) {
        Object runner = param.thisObject;
        if (runner == null) {
            return;
        }
        Object expected = PENDING_RETARGET.remove(runner);
        if (expected == null || Refl.get(runner, RESULT_FIELD) != expected) {
            return;
        }
        if (!neutralize(expected)) {
            XLog.i("retarget skipped, could not neutralize previous AnimationResult");
            return;
        }
        param.setResult(null);
        int total = RETARGETS.incrementAndGet();
        XLog.i("retarget kept previous animation alive (total=" + total + ")");
    }

    private static void beforeAnimationCancelled(XC_MethodHook.MethodHookParam param) {
        noteActivity();
        Object runner = param.thisObject;
        if (runner == null || !ModulePrefs.isAnimRetargetEnabled()) {
            return;
        }
        Object currentResult = Refl.get(runner, RESULT_FIELD);
        Object key = (currentResult != null) ? currentResult : NULL_RESULT_SENTINEL;
        synchronized (LAST_CANCELLED_RESULT) {
            if (LAST_CANCELLED_RESULT.get(runner) == key) {
                param.setResult(null);
                int total = DUPLICATE_CANCELS.incrementAndGet();
                XLog.i("ignored duplicate animation cancel (total=" + total + ")");
                return;
            }
            LAST_CANCELLED_RESULT.put(runner, key);
        }
    }

    private static void afterMergeFilter(XC_MethodHook.MethodHookParam param) {
        if (!Boolean.FALSE.equals(param.getResult()) || !ModulePrefs.isAnimRetargetEnabled()) {
            return;
        }
        Object runner = (param.args != null && param.args.length > 1 && param.args[0] instanceof Boolean)
                ? param.args[1]
                : firstArg(param);
        Object info = param.args != null && param.args.length > 2 ? param.args[2] : null;
        if (runner == null || info == null) {
            return;
        }
        if (!Boolean.TRUE.equals(Refl.call(info, "canMergeAnimation"))) {
            return;
        }
        float progress = currentProgress(runner);
        if (progress <= MERGE_MIN_PROGRESS || progress > MERGE_MAX_PROGRESS) {
            return;
        }
        param.setResult(Boolean.TRUE);
        int total = MERGE_OVERRIDES.incrementAndGet();
        XLog.i("merge allowed at progress=" + progress + " (total=" + total + ")");
    }

    private static void beforeFastFinish(XC_MethodHook.MethodHookParam param) {
        armWatchdog();
    }

    private static void afterFastFinish(XC_MethodHook.MethodHookParam param) {
        Object result = param.getResult();
        boolean suspended =
                result != null && result.getClass().getName().contains("CoroutineSingletons");
        if (!suspended) {
            disarmWatchdog();
        }
    }

    private static void beforeFinishGesture(XC_MethodHook.MethodHookParam param) {
        noteActivity();
    }

    private static Object firstArg(XC_MethodHook.MethodHookParam param) {
        return param.args != null && param.args.length > 0 ? param.args[0] : null;
    }

    private static float currentProgress(Object runner) {
        Object delegate = Refl.call(runner, "getDelegate");
        if (delegate == null) {
            return -1.0f;
        }
        Object player = Refl.callQuiet(delegate, "getCurrentRunningPlayer");
        if (player == null) {
            player = Refl.getQuiet(delegate, "appPlayer");
        }
        if (player == null) {
            Object animator = Refl.callQuiet(delegate, "getFloatingAnimator");
            if (animator != null) {
                player = Refl.callQuiet(animator, "getCurrentPlayer");
            }
        }
        if (player == null) {
            return -1.0f;
        }
        Object forwardObj = Refl.callQuiet(player, "isForward");
        if (forwardObj == null) {
            forwardObj = Refl.getQuiet(player, "isForward");
        }
        if (!Boolean.TRUE.equals(forwardObj)) {
            return -1.0f;
        }
        Object flow = Refl.callQuiet(player, "getProgressFlow");
        if (flow == null) {
            Object output = Refl.getQuiet(player, "outputData");
            if (output != null) {
                Object progress = Refl.callQuiet(output, "getProgress");
                return progress instanceof Float ? ((Float) progress).floatValue() : -1.0f;
            }
            return -1.0f;
        }
        Object state = Refl.call(flow, "getValue");
        if (state == null) {
            return -1.0f;
        }
        Object progress = Refl.call(state, "getProgress");
        return progress instanceof Float ? ((Float) progress).floatValue() : -1.0f;
    }

    private static boolean neutralize(Object result) {
        Object sync = Refl.get(result, "syncFinishRunnable");
        Object async = Refl.get(result, "asyncFinishRunnable");
        Object complete = Refl.get(result, "completeCallback");
        boolean ok = Refl.set(result, "syncFinishRunnable", NOOP)
                & Refl.set(result, "asyncFinishRunnable", NOOP)
                & Refl.set(result, "completeCallback", null);
        if (!ok) {
            Refl.set(result, "syncFinishRunnable", sync);
            Refl.set(result, "asyncFinishRunnable", async);
            Refl.set(result, "completeCallback", complete);
            return false;
        }
        Refl.set(result, "finished", Boolean.TRUE);
        // Still release WMShell's wrapped remote transition finish callback so SystemUI/WMShell
        // does not stall waiting on the replaced transition, without firing ShellAnimationRunner's
        // endCallback which would clobber the incoming transition.
        invokeWrappedWmShellFinishCallback(async);
        return true;
    }

    private static void invokeWrappedWmShellFinishCallback(Object asyncFinishRunnable) {
        if (asyncFinishRunnable == null || asyncFinishRunnable == NOOP) {
            return;
        }
        try {
            for (Class<?> cls = asyncFinishRunnable.getClass();
                    cls != null && cls != Object.class;
                    cls = cls.getSuperclass()) {
                for (Field f : cls.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) {
                        continue;
                    }
                    f.setAccessible(true);
                    Object val = f.get(asyncFinishRunnable);
                    if (val instanceof Runnable r && val != asyncFinishRunnable && val != NOOP) {
                        r.run();
                        return;
                    }
                }
            }
        } catch (Throwable t) {
            XLog.d("failed to invoke wrapped WMShell finish callback: " + t.getMessage());
        }
    }

    private static void noteActivity() {
        lastActivityUptime = SystemClock.uptimeMillis();
    }

    private static void armWatchdog() {
        noteActivity();
        if (!ModulePrefs.isAnimWatchdogEnabled()) {
            return;
        }
        Handler handler = mainHandler;
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
            mainHandler = handler;
        }
        watchdogArmed = true;
        handler.removeCallbacks(WATCHDOG);
        handler.postDelayed(WATCHDOG, WATCHDOG_TIMEOUT_MS);
    }

    private static void disarmWatchdog() {
        watchdogArmed = false;
        Handler handler = mainHandler;
        if (handler != null) {
            handler.removeCallbacks(WATCHDOG);
        }
    }

    private static final Runnable WATCHDOG = new Runnable() {
        @Override
        public void run() {
            if (!watchdogArmed) {
                return;
            }
            long idle = SystemClock.uptimeMillis() - lastActivityUptime;
            if (idle < WATCHDOG_TIMEOUT_MS) {
                Handler handler = mainHandler;
                if (handler != null) {
                    handler.postDelayed(this, WATCHDOG_TIMEOUT_MS - idle);
                }
                return;
            }
            watchdogArmed = false;
            Object flow = transitionRunningFlow();
            if (!Boolean.TRUE.equals(Refl.call(flow, "getValue"))) {
                return;
            }
            Refl.call(flow, "setValue", Boolean.FALSE);
            int total = WATCHDOG_CLEARS.incrementAndGet();
            XLog.i("watchdog cleared stale transitionRunning after " + idle + "ms (total=" + total + ")");
        }
    };

    private static Object transitionRunningFlow() {
        if (transitionRunningFlow != null || managerClass == null) {
            return transitionRunningFlow;
        }
        if (transitionRunningFlow == null) {
            try {
                Method method = managerClass.getDeclaredMethod("access$getTransitionRunning$cp");
                method.setAccessible(true);
                transitionRunningFlow = method.invoke(null);
            } catch (Throwable ignored) {
            }
        }
        if (transitionRunningFlow == null) {
            Field field = Refl.field(managerClass, "transitionRunning");
            if (field != null) {
                try {
                    transitionRunningFlow = field.get(null);
                } catch (Throwable ignored) {
                }
            }
        }
        if (transitionRunningFlow == null) {
            try {
                Method method = managerClass.getDeclaredMethod("getTransitionRunning");
                method.setAccessible(true);
                transitionRunningFlow = method.invoke(null);
            } catch (Throwable ignored) {
            }
        }
        return transitionRunningFlow;
    }
}
