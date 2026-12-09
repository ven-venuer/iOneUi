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

import android.animation.AnimatorSet;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.Refl;
import io.orvex.oneui.xposed.SafeHook;
import io.orvex.oneui.xposed.XLog;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Trims repeated work on the One UI Home transition hot path: duplicate blur
 * collector restarts, repeated visible-view walks during rapid re-entry, and
 * stale floating players left behind by interrupted launches.
 */
public final class AnimationHotPathHooks {
    private static final String BLUR_ANIMATOR_CLASS = "com.honeyspace.transition.anim.BlurAnimator";
    private static final String FLOATING_ANIMATOR_CLASS =
            "com.honeyspace.transition.anim.floating.FloatingAnimator";

    private static final long BLUR_DEDUPE_WINDOW_MS = 300L;
    private static final long VISIBLE_CACHE_WINDOW_MS = 300L;
    private static final int MAX_PLAYERS = 3;

    private static final Map<Object, BlurStart> BLUR_STARTS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, VisibleCache> VISIBLE_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Boolean> CACHE_SERVED = new ThreadLocal<>();

    private static final AtomicInteger BLUR_SKIPS = new AtomicInteger();
    private static final AtomicInteger CACHE_HITS = new AtomicInteger();
    private static final AtomicInteger PLAYER_TRIMS = new AtomicInteger();

    private static final class BlurStart {
        final Object root;
        final Object flow;
        final long time;

        BlurStart(Object root, Object flow, long time) {
            this.root = root;
            this.flow = flow;
            this.time = time;
        }
    }

    private static final class VisibleCache {
        final long time;
        final List<?> views;

        VisibleCache(long time, List<?> views) {
            this.time = time;
            this.views = views;
        }
    }

    private AnimationHotPathHooks() {
    }

    public static void install(ClassLoader classLoader) {
        Class<?> blurClass = Refl.findClassQuiet(BLUR_ANIMATOR_CLASS, classLoader);
        Class<?> floatingClass = Refl.findClass(FLOATING_ANIMATOR_CLASS, classLoader);

        int count = 0;
        count += Refl.hookAllQuiet(
                blurClass, "start", SafeHook.before("BlurAnimator.start", AnimationHotPathHooks::beforeBlurStart));
        count += Refl.hookAllQuiet(
                blurClass, "start", SafeHook.after("BlurAnimator.start.end", AnimationHotPathHooks::afterBlurStart));
        count += Refl.hookAllQuiet(
                blurClass,
                "findVisibleChildViews",
                SafeHook.before("BlurAnimator.findVisible", AnimationHotPathHooks::beforeFindVisible));
        count += Refl.hookAllQuiet(
                blurClass,
                "findVisibleChildViews",
                SafeHook.after("BlurAnimator.findVisible.end", AnimationHotPathHooks::afterFindVisible));
        count += Refl.hookAll(
                floatingClass, "get", SafeHook.after("FloatingAnimator.get", AnimationHotPathHooks::afterGetPlayer));

        XLog.i("AnimationHotPathHooks installed: hooks=" + count);
    }

    private static void beforeBlurStart(XC_MethodHook.MethodHookParam param) {
        if (!ModulePrefs.isAnimBlurOptEnabled()) {
            return;
        }
        Object self = param.thisObject;
        Object root = arg(param, 0);
        Object flow = arg(param, 1);
        if (self == null || root == null || flow == null) {
            return;
        }
        BlurStart previous;
        synchronized (BLUR_STARTS) {
            previous = BLUR_STARTS.get(self);
        }
        long now = SystemClock.uptimeMillis();
        if (previous == null
                || previous.root != root
                || previous.flow != flow
                || now - previous.time > BLUR_DEDUPE_WINDOW_MS) {
            return;
        }
        if (!Boolean.TRUE.equals(Refl.call(self, "isRunning"))) {
            return;
        }
        param.setResult(null);
        int total = BLUR_SKIPS.incrementAndGet();
        XLog.i("blur collector restart skipped (total=" + total + ")");
    }

    private static void afterBlurStart(XC_MethodHook.MethodHookParam param) {
        Object self = param.thisObject;
        Object root = arg(param, 0);
        Object flow = arg(param, 1);
        if (self == null || root == null || flow == null) {
            return;
        }
        synchronized (BLUR_STARTS) {
            BLUR_STARTS.put(self, new BlurStart(root, flow, SystemClock.uptimeMillis()));
        }
    }

    private static void beforeFindVisible(XC_MethodHook.MethodHookParam param) {
        if (!ModulePrefs.isAnimBlurOptEnabled()) {
            return;
        }
        CACHE_SERVED.remove();
        Object viewGroup = arg(param, 0);
        if (viewGroup == null) {
            return;
        }
        VisibleCache cached;
        synchronized (VISIBLE_CACHE) {
            cached = VISIBLE_CACHE.get(viewGroup);
        }
        if (cached == null
                || SystemClock.uptimeMillis() - cached.time > VISIBLE_CACHE_WINDOW_MS) {
            return;
        }
        CACHE_SERVED.set(Boolean.TRUE);
        param.setResult(cached.views);
        int total = CACHE_HITS.incrementAndGet();
        XLog.i("blur visible-view walk reused (total=" + total + ")");
    }

    private static void afterFindVisible(XC_MethodHook.MethodHookParam param) {
        if (Boolean.TRUE.equals(CACHE_SERVED.get())) {
            CACHE_SERVED.remove();
            return;
        }
        Object viewGroup = arg(param, 0);
        Object result = param.getResult();
        if (viewGroup == null || !(result instanceof List)) {
            return;
        }
        synchronized (VISIBLE_CACHE) {
            VISIBLE_CACHE.put(
                    viewGroup, new VisibleCache(SystemClock.uptimeMillis(), (List<?>) result));
        }
    }

    private static void afterGetPlayer(XC_MethodHook.MethodHookParam param) {
        if (!ModulePrefs.isAnimPlayerCapEnabled()) {
            return;
        }
        Object created = param.getResult();
        if (created == null) {
            return;
        }
        Object stack = Refl.getQuiet(param.thisObject, "playerStack");
        if (stack == null) {
            return;
        }
        Object listed = Refl.call(stack, "toList");
        if (!(listed instanceof List)) {
            return;
        }
        List<?> players = (List<?>) listed;
        if (players.size() <= MAX_PLAYERS) {
            return;
        }
        int createdId = asInt(Refl.call(created, "getTransitionId"));
        int removed = 0;
        for (Object player : new ArrayList<>(players)) {
            if (player == created) {
                continue;
            }
            if (asInt(Refl.call(player, "getTransitionId")) == createdId) {
                continue;
            }
            if (isPlayerActiveOrPending(player)) {
                continue;
            }
            Refl.call(player, "finish");
            removed++;
        }
        if (removed > 0) {
            int total = PLAYER_TRIMS.addAndGet(removed);
            XLog.i("trimmed " + removed + " stale floating player(s), stack=" + players.size()
                    + " (total=" + total + ")");
        }
    }

    private static boolean isPlayerActiveOrPending(Object player) {
        Object input = Refl.get(player, "inputData");
        if (input == null) {
            return true;
        }
        Object animSet = Refl.get(input, "animatorSet");
        if (animSet instanceof AnimatorSet set && (set.isRunning() || set.isStarted())) {
            return true;
        }
        if (Boolean.TRUE.equals(Refl.call(player, "isAnimationRunning"))) {
            return true;
        }
        return !Boolean.TRUE.equals(Refl.call(player, "hasUpdatedOnce"));
    }

    private static Object arg(XC_MethodHook.MethodHookParam param, int index) {
        return param.args != null && param.args.length > index ? param.args[index] : null;
    }

    private static int asInt(Object value) {
        return value instanceof Integer ? ((Integer) value).intValue() : Integer.MIN_VALUE;
    }
}
