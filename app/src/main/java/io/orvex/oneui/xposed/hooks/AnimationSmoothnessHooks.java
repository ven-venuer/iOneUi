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
import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.graphics.RectF;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.Refl;
import io.orvex.oneui.xposed.SafeHook;
import io.orvex.oneui.xposed.XLog;
import io.orvex.oneui.xposed.util.FramePacingPolicy;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Keeps the floating app window animation visually continuous when the device
 * drops frames: transition animators run on a per-animation virtual clock that
 * caps each rendered step, and the three independent springs of the floating
 * player are coalesced into a single apply per frame.
 */
public final class AnimationSmoothnessHooks {
    private static final String PLAYER_CLASS =
            "com.honeyspace.transition.anim.floating.FloatingAnimator$Player";
    private static final String SPRING_RUNNER_CLASS =
            "com.honeyspace.transition.anim.floating.SpringAnimPlayer$SpringAnimRunner";
    private static final String DYNAMIC_ANIMATION_CLASS =
            "androidx.dynamicanimation.animation.DynamicAnimation";
    private static final String DYNAMIC_HANDLER_CLASS =
            "androidx.dynamicanimation.animation.AnimationHandler";
    private static final String HONEYSPACE_ANIM_PREFIX = "com.honeyspace.transition.anim.";

    private static final long FRAME_CAP_MS = 1000L / 60L;
    private static final long MAX_LAG_MS = 250L;
    private static final long LOG_INTERVAL_MS = 5000L;

    private static final Set<Object> TAGGED =
            Collections.synchronizedSet(
                    Collections.newSetFromMap(new WeakHashMap<Object, Boolean>()));
    private static final Map<Object, Clock> CLOCKS =
            Collections.synchronizedMap(new WeakHashMap<Object, Clock>());
    private static final Map<Object, Pending> PENDING = new LinkedHashMap<>();
    private static final ThreadLocal<int[]> DISPATCH_DEPTH =
            new ThreadLocal<int[]>() {
                @Override
                protected int[] initialValue() {
                    return new int[1];
                }
            };
    private static final ThreadLocal<Boolean> FLUSHING =
            new ThreadLocal<Boolean>() {
                @Override
                protected Boolean initialValue() {
                    return Boolean.FALSE;
                }
            };

    private static final AtomicBoolean FIRST_TAG = new AtomicBoolean();
    private static final AtomicInteger DILATED_STEPS = new AtomicInteger();
    private static final AtomicInteger COALESCED_UPDATES = new AtomicInteger();
    private static final AtomicInteger FLUSHED_UPDATES = new AtomicInteger();

    private static final ConcurrentHashMap<Class<?>, Boolean> TARGET_ELIGIBLE =
            new ConcurrentHashMap<>();
    private static volatile boolean hasTaggedAnimators;
    private static volatile long cachedPrefsVersion = Long.MIN_VALUE;
    private static volatile boolean cachedTimeDilation;
    private static volatile boolean cachedSpringCoalesce;
    private static volatile Method springOnUpdate;
    private static volatile long lastLog;

    private static final class Clock {
        boolean initialized;
        long lastReal;
        long virtual;
    }

    private static final class Pending {
        final RectF rect;
        final float progress;

        Pending(RectF rect, float progress) {
            this.rect = rect;
            this.progress = progress;
        }
    }

    private AnimationSmoothnessHooks() {
    }

    public static void install(ClassLoader classLoader) {
        Class<?> playerClass = Refl.findClass(PLAYER_CLASS, classLoader);
        Class<?> springRunnerClass = Refl.findClass(SPRING_RUNNER_CLASS, classLoader);
        Class<?> dynamicAnimationClass = Refl.findClass(DYNAMIC_ANIMATION_CLASS, classLoader);
        Class<?> dynamicHandlerClass = Refl.findClass(DYNAMIC_HANDLER_CLASS, classLoader);

        int count = 0;
        count += Refl.hookAll(
                ValueAnimator.class,
                "pulseAnimationFrame",
                SafeHook.before(
                        "ValueAnimator.pulseAnimationFrame.dilate",
                        AnimationSmoothnessHooks::beforeValueAnimatorPulse));
        count += Refl.hookAll(
                playerClass,
                "start",
                SafeHook.after(
                        "PlayerImpl.start.tag",
                        param -> tagAnimatorSet(param.thisObject)));
        count += Refl.hookAll(
                playerClass,
                "startSpring",
                SafeHook.after(
                        "PlayerImpl.startSpring.tag",
                        param -> tagAnimatorSet(param.thisObject)));
        count += Refl.hookAll(
                dynamicAnimationClass,
                "doAnimationFrame",
                SafeHook.before(
                        "DynamicAnimation.doAnimationFrame.dilate",
                        AnimationSmoothnessHooks::beforeDynamicAnimationFrame));
        count += Refl.hookAll(
                dynamicHandlerClass,
                "doAnimationFrame",
                SafeHook.before(
                        "DynamicAnimationHandler.dispatch.begin",
                        param -> {
                            DISPATCH_DEPTH.get()[0]++;
                        }));
        count += Refl.hookAll(
                dynamicHandlerClass,
                "doAnimationFrame",
                SafeHook.after(
                        "DynamicAnimationHandler.dispatch.end",
                        param -> {
                            int[] depth = DISPATCH_DEPTH.get();
                            if (depth[0] > 0) {
                                depth[0]--;
                            }
                            if (depth[0] == 0) {
                                flushSpringUpdates();
                            }
                        }));
        count += Refl.hookAll(
                springRunnerClass,
                "onUpdate",
                SafeHook.before(
                        "SpringAnimRunner.onUpdate.coalesce",
                        AnimationSmoothnessHooks::beforeSpringUpdate));

        FramePacingPolicy.ensureInitialized();
        XLog.i("AnimationSmoothnessHooks installed: hooks="
                + count
                + ", dilate="
                + ModulePrefs.isAnimTimeDilationEnabled()
                + ", coalesce="
                + ModulePrefs.isAnimSpringCoalesceEnabled()
                + ", framePacing="
                + FramePacingPolicy.isEnabled()
                + ", frameCapMs="
                + FramePacingPolicy.getAdaptiveFrameCapMs(FRAME_CAP_MS));
    }

    private static void ensurePrefsFresh() {
        long ver = ModulePrefs.getVersion();
        if (cachedPrefsVersion == ver) {
            return;
        }
        cachedTimeDilation = ModulePrefs.isAnimTimeDilationEnabled();
        cachedSpringCoalesce = ModulePrefs.isAnimSpringCoalesceEnabled();
        cachedPrefsVersion = ver;
    }

    private static boolean isTimeDilationEnabled() {
        ensurePrefsFresh();
        return cachedTimeDilation;
    }

    private static boolean isSpringCoalesceEnabled() {
        ensurePrefsFresh();
        return cachedSpringCoalesce;
    }

    private static void beforeValueAnimatorPulse(XC_MethodHook.MethodHookParam param) {
        if (!hasTaggedAnimators) {
            return;
        }
        Object self = param.thisObject;
        if (self == null || !TAGGED.contains(self) || param.args == null || param.args.length == 0) {
            return;
        }
        if (!isTimeDilationEnabled()) {
            return;
        }
        if (!(param.args[0] instanceof Long)) {
            return;
        }
        long frame = ((Long) param.args[0]).longValue();
        param.args[0] = Long.valueOf(dilate(self, frame));
    }

    private static void beforeDynamicAnimationFrame(XC_MethodHook.MethodHookParam param) {
        if (!isTimeDilationEnabled()) {
            return;
        }
        Object self = param.thisObject;
        if (self == null || param.args == null || param.args.length == 0) {
            return;
        }
        Object target = Refl.get(self, "mTarget");
        if (target == null) {
            return;
        }
        Class<?> targetClass = target.getClass();
        Boolean eligible = TARGET_ELIGIBLE.get(targetClass);
        if (eligible == null) {
            boolean matches = false;
            try {
                matches = targetClass.getName().startsWith(HONEYSPACE_ANIM_PREFIX);
            } catch (Throwable ignored) {
            }
            eligible = Boolean.valueOf(matches);
            TARGET_ELIGIBLE.putIfAbsent(targetClass, eligible);
        }
        if (!eligible.booleanValue()) {
            return;
        }
        if (!(param.args[0] instanceof Long)) {
            return;
        }
        long frame = ((Long) param.args[0]).longValue();
        param.args[0] = Long.valueOf(dilate(self, frame));
    }

    private static void tagAnimatorSet(Object player) {
        if (player == null || !isTimeDilationEnabled()) {
            return;
        }
        Object input = Refl.get(player, "inputData");
        if (input == null) {
            return;
        }
        Object animatorSet = Refl.get(input, "animatorSet");
        if (!(animatorSet instanceof AnimatorSet)) {
            return;
        }
        List<Animator> children = ((AnimatorSet) animatorSet).getChildAnimations();
        if (children == null || children.isEmpty()) {
            return;
        }
        int tagged = 0;
        for (Animator child : children) {
            if (child instanceof ValueAnimator) {
                TAGGED.add(child);
                tagged++;
            }
        }
        if (tagged > 0) {
            hasTaggedAnimators = true;
            if (FIRST_TAG.compareAndSet(false, true)) {
                XLog.i("transition animators tagged: " + tagged + " (known=" + TAGGED.size() + ")");
            }
        }
    }

    private static long dilate(Object key, long frameMs) {
        Clock clock;
        synchronized (CLOCKS) {
            clock = CLOCKS.get(key);
            if (clock == null) {
                clock = new Clock();
                CLOCKS.put(key, clock);
            }
        }
        if (!clock.initialized) {
            clock.initialized = true;
            clock.lastReal = frameMs;
            clock.virtual = frameMs;
            return frameMs;
        }
        long delta = frameMs - clock.lastReal;
        if (delta < 0L) {
            clock.lastReal = frameMs;
            clock.virtual = frameMs;
            return frameMs;
        }
        if (delta == 0L) {
            return clock.virtual;
        }
        long frameCapMs = FramePacingPolicy.getAdaptiveFrameCapMs(FRAME_CAP_MS);
        long step = delta <= frameCapMs ? delta : frameCapMs;
        long lag = (clock.lastReal + delta) - (clock.virtual + step);
        if (lag > MAX_LAG_MS) {
            step += lag - MAX_LAG_MS;
        }
        clock.lastReal = frameMs;
        clock.virtual += step;
        if (step < delta) {
            DILATED_STEPS.incrementAndGet();
            maybeLog();
        }
        return clock.virtual;
    }

    private static void beforeSpringUpdate(XC_MethodHook.MethodHookParam param) {
        if (!isSpringCoalesceEnabled()) {
            return;
        }
        if (DISPATCH_DEPTH.get()[0] == 0 || Boolean.TRUE.equals(FLUSHING.get())) {
            return;
        }
        Object self = param.thisObject;
        if (self == null || param.args == null || param.args.length < 2) {
            return;
        }
        Object rect = param.args[0];
        Object progress = param.args[1];
        if (!(rect instanceof RectF) || !(progress instanceof Float)) {
            return;
        }
        if (springOnUpdate == null && param.method instanceof Method) {
            springOnUpdate = (Method) param.method;
        }
        synchronized (PENDING) {
            PENDING.put(self, new Pending((RectF) rect, ((Float) progress).floatValue()));
        }
        param.setResult(null);
        COALESCED_UPDATES.incrementAndGet();
    }

    private static void flushSpringUpdates() {
        if (!ModulePrefs.isAnimSpringCoalesceEnabled()) {
            clearPending();
            return;
        }
        List<Map.Entry<Object, Pending>> batch;
        synchronized (PENDING) {
            if (PENDING.isEmpty()) {
                return;
            }
            batch = new ArrayList<>(PENDING.entrySet());
            PENDING.clear();
        }
        Method method = springOnUpdate;
        if (method == null) {
            FLUSHED_UPDATES.addAndGet(batch.size());
            return;
        }
        FLUSHING.set(Boolean.TRUE);
        try {
            for (Map.Entry<Object, Pending> entry : batch) {
                Object runner = entry.getKey();
                if (isSpringRunnerInactive(runner)) {
                    continue;
                }
                Pending pending = entry.getValue();
                try {
                    method.invoke(
                            runner,
                            pending.rect,
                            Float.valueOf(pending.progress));
                } catch (Throwable t) {
                    XLog.e("spring apply flush failed", t);
                }
            }
        } finally {
            FLUSHING.remove();
        }
        FLUSHED_UPDATES.addAndGet(batch.size());
        maybeLog();
    }

    private static boolean isSpringRunnerInactive(Object runner) {
        if (runner == null) {
            return true;
        }
        Object owner = Refl.get(runner, "this$0");
        if (owner == null) {
            return false;
        }
        return Boolean.TRUE.equals(Refl.get(owner, "isPaused"))
                || Boolean.TRUE.equals(Refl.get(owner, "isCanceled"));
    }

    private static void clearPending() {
        synchronized (PENDING) {
            PENDING.clear();
        }
    }

    private static void maybeLog() {
        long now = SystemClock.uptimeMillis();
        long previous = lastLog;
        if (now - previous < LOG_INTERVAL_MS) {
            return;
        }
        lastLog = now;
        XLog.i("animation smoothness: dilatedSteps=" + DILATED_STEPS.get()
                + ", coalescedUpdates=" + COALESCED_UPDATES.get()
                + ", flushedUpdates=" + FLUSHED_UPDATES.get()
                + ", taggedAnimators=" + TAGGED.size());
    }
}
