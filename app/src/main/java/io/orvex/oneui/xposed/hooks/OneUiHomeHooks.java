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

import android.appwidget.AppWidgetHostView;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import de.robv.android.xposed.XposedBridge;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.Refl;
import io.orvex.oneui.xposed.SafeHook;
import io.orvex.oneui.xposed.XLog;
import io.orvex.oneui.xposed.util.FramePacer;
import io.orvex.oneui.xposed.util.FramePacingPolicy;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Installs Xposed hooks targeting One UI Home ({@code com.sec.android.app.launcher})
 * to render the 3D radial center-out lock screen unlock fly-in animation.
 */
public final class OneUiHomeHooks implements Choreographer.FrameCallback {
    private static final String CELL_LAYOUT_CLASS = "com.honeyspace.ui.common.CellLayout";
    private static final String HOTSEAT_CELL_CLASS =
            "com.honeyspace.ui.honeypots.hotseat.presentation.HotseatCellLayout";
    private static final String UNLOCK_CONTROLLER_STUB =
            "com.android.systemui.shared.system.smartspace.ILauncherUnlockAnimationController$Stub";
    private static final String JANK_MONITOR_WRAPPER =
            "com.android.systemui.shared.system.InteractionJankMonitorWrapper";

    private static final OneUiHomeHooks INSTANCE = new OneUiHomeHooks();
    private static boolean controllerHooked;

    private Class<?> cellLayoutClass;
    private Class<?> hotseatCellClass;

    // Live animation parameters (loaded before each unlock)
    private boolean enabled = ModulePrefs.DEF_UNLOCK_ENABLED;
    private int directionMode = ModulePrefs.DEF_UNLOCK_DIRECTION;
    private int durationMs = ModulePrefs.DEF_UNLOCK_DURATION;
    private float dampingRatio = ModulePrefs.dampingRatio(ModulePrefs.DEF_UNLOCK_BOUNCE);
    private float omega0 =
            ModulePrefs.angularFrequency(ModulePrefs.DEF_UNLOCK_DURATION, dampingRatio);
    private float startScale = ModulePrefs.DEF_UNLOCK_SCALE / 100.0f;
    private float radialSpread = ModulePrefs.DEF_UNLOCK_SPREAD / 100.0f;
    private float anchorX = ModulePrefs.DEF_UNLOCK_ANCHOR_X / 100.0f;
    private float anchorY = ModulePrefs.DEF_UNLOCK_ANCHOR_Y / 100.0f;
    private long staggerNs = ModulePrefs.DEF_UNLOCK_STAGGER * 1_000_000L;
    private long widgetDelayNs = ModulePrefs.DEF_UNLOCK_WIDGET_DELAY * 1_000_000L;
    private long maxDelayNs = 340_000_000L;
    private float fadeMultiplier = ModulePrefs.DEF_UNLOCK_FADE / 100.0f;
    private boolean includeDock = ModulePrefs.DEF_UNLOCK_INCLUDE_DOCK;

    // Runtime state
    private boolean running;
    private long startNs;
    private long extraDelayNs;
    private boolean awaitingFirstFrame;
    private final FramePacer framePacer = new FramePacer();
    private final List<AnimItem> items = new ArrayList<>();
    private final List<ClipBackup> clipBackups = new ArrayList<>();
    private final Matrix tempMatrix = new Matrix();

    private static final class AnimItem {
        View view;
        float pivotX;
        float pivotY;
        float rawDist;
        boolean isWidget;
        long delayNs;
        float progress;
    }

    private static final class ClipBackup {
        final ViewGroup group;
        final boolean clipChildren;
        final boolean clipToPadding;

        ClipBackup(ViewGroup group, boolean clipChildren, boolean clipToPadding) {
            this.group = group;
            this.clipChildren = clipChildren;
            this.clipToPadding = clipToPadding;
        }
    }

    private OneUiHomeHooks() {
    }

    public static void install(ClassLoader classLoader) {
        INSTANCE.cellLayoutClass = Refl.findClass(CELL_LAYOUT_CLASS, classLoader);
        INSTANCE.hotseatCellClass = Refl.findClass(HOTSEAT_CELL_CLASS, classLoader);

        int stubCtors = Refl.hookConstructors(
                classLoader,
                UNLOCK_CONTROLLER_STUB,
                SafeHook.after("ILauncherUnlockAnimationController$Stub.<init>", param -> {
                    if (param.thisObject != null) {
                        hookUnlockControllerClass(param.thisObject.getClass());
                    }
                }));

        Refl.hookAll(
                classLoader,
                JANK_MONITOR_WRAPPER,
                "begin",
                SafeHook.before("InteractionJankMonitorWrapper.begin", param -> {
                    if (param.args != null
                            && param.args.length > 0
                            && param.args[0] instanceof View
                            && !((View) param.args[0]).isAttachedToWindow()) {
                        param.setResult(null);
                    }
                }));

        AppTransitionHooks.install(classLoader);
        OneUiGenieTransitionHooks.install(classLoader);
        HomeWallpaperTransitionHooks.install(classLoader);
        NoTargetCloseHooks.install(classLoader);
        AnimationInterruptionHooks.install(classLoader);
        AnimationHotPathHooks.install(classLoader);
        AnimationSmoothnessHooks.install(classLoader);

        ModulePrefs.watchRemote();
        FramePacingPolicy.ensureInitialized();
        XLog.i("OneUiHomeHooks installed: stubCtors="
                + stubCtors
                + " cellLayout="
                + (INSTANCE.cellLayoutClass != null));
    }

    private static synchronized void hookUnlockControllerClass(Class<?> cls) {
        if (controllerHooked || cls == null) {
            return;
        }
        for (Method m : cls.getDeclaredMethods()) {
            Class<?>[] paramTypes = m.getParameterTypes();
            if (paramTypes.length == 3
                    && paramTypes[0] == View.class
                    && paramTypes[1] == Long.TYPE
                    && paramTypes[2] == Long.TYPE) {
                XposedBridge.hookMethod(
                        m,
                        SafeHook.before("playSpringUnlockAnimation", param -> {
                            ModulePrefs.watchRemote();
                            INSTANCE.loadSettings();
                            if (!ModulePrefs.isModuleEnabled() || !INSTANCE.enabled) {
                                return;
                            }
                            View rootView = (View) param.args[0];
                            if (rootView == null) {
                                return;
                            }
                            long startDelayMs = (Long) param.args[2];
                            param.args[0] = new View(rootView.getContext());
                            INSTANCE.startUnlockAnimation(rootView, startDelayMs);
                        }));
                controllerHooked = true;
                XLog.i("Hooked One UI Home unlock animation method: "
                        + cls.getName()
                        + "#"
                        + m.getName());
                break;
            }
        }
        if (!controllerHooked) {
            XLog.i("No (View, long, long) unlock method found on " + cls.getName());
        }
    }

    private void loadSettings() {
        try {
            this.enabled = ModulePrefs.getBoolean(
                    ModulePrefs.KEY_UNLOCK_ENABLED, ModulePrefs.DEF_UNLOCK_ENABLED);
            this.directionMode = ModulePrefs.getInt(
                    ModulePrefs.KEY_UNLOCK_DIRECTION, ModulePrefs.DEF_UNLOCK_DIRECTION);
            this.durationMs = Math.max(
                    120,
                    ModulePrefs.getInt(
                            ModulePrefs.KEY_UNLOCK_DURATION, ModulePrefs.DEF_UNLOCK_DURATION));
            int bounce = ModulePrefs.getInt(
                    ModulePrefs.KEY_UNLOCK_BOUNCE, ModulePrefs.DEF_UNLOCK_BOUNCE);
            this.dampingRatio = ModulePrefs.dampingRatio(bounce);
            this.omega0 = ModulePrefs.angularFrequency(this.durationMs, this.dampingRatio);

            this.startScale = ModulePrefs.getInt(
                    ModulePrefs.KEY_UNLOCK_SCALE, ModulePrefs.DEF_UNLOCK_SCALE) / 100.0f;
            this.radialSpread = ModulePrefs.getInt(
                    ModulePrefs.KEY_UNLOCK_SPREAD, ModulePrefs.DEF_UNLOCK_SPREAD) / 100.0f;
            this.anchorX = ModulePrefs.getInt(
                    ModulePrefs.KEY_UNLOCK_ANCHOR_X, ModulePrefs.DEF_UNLOCK_ANCHOR_X) / 100.0f;
            this.anchorY = ModulePrefs.getInt(
                    ModulePrefs.KEY_UNLOCK_ANCHOR_Y, ModulePrefs.DEF_UNLOCK_ANCHOR_Y) / 100.0f;

            int staggerMs = Math.max(
                    0,
                    ModulePrefs.getInt(
                            ModulePrefs.KEY_UNLOCK_STAGGER, ModulePrefs.DEF_UNLOCK_STAGGER));
            int widgetBonusMs = Math.max(
                    0,
                    ModulePrefs.getInt(
                            ModulePrefs.KEY_UNLOCK_WIDGET_DELAY,
                            ModulePrefs.DEF_UNLOCK_WIDGET_DELAY));
            this.staggerNs = staggerMs * 1_000_000L;
            this.widgetDelayNs = widgetBonusMs * 1_000_000L;
            this.maxDelayNs = Math.max(180_000_000L, (this.staggerNs * 7) + this.widgetDelayNs);

            this.fadeMultiplier = Math.max(
                    0.3f,
                    ModulePrefs.getInt(
                            ModulePrefs.KEY_UNLOCK_FADE, ModulePrefs.DEF_UNLOCK_FADE) / 100.0f);
            this.includeDock = ModulePrefs.getBoolean(
                    ModulePrefs.KEY_UNLOCK_INCLUDE_DOCK, ModulePrefs.DEF_UNLOCK_INCLUDE_DOCK);
        } catch (Throwable t) {
            XLog.e("Failed to load unlock settings", t);
        }
    }

    private void startUnlockAnimation(View root, long startDelayMs) {
        finishAnimation();

        // Reset root view transform set by prepareForUnlock (alpha=0, scale=0.72)
        root.setAlpha(1.0f);
        root.setScaleX(1.0f);
        root.setScaleY(1.0f);

        int rootW = root.getWidth();
        int rootH = root.getHeight();
        if (rootW <= 0 || rootH <= 0) {
            return;
        }

        int[] rootLoc = new int[2];
        root.getLocationOnScreen(rootLoc);

        collectVisibleTargets(root, rootLoc[0], rootW, rootH);
        if (this.items.isEmpty()) {
            XLog.i("Unlock animation: no visible home items found");
            return;
        }

        disableAncestorClipping(root);

        float focalX = rootLoc[0] + (rootW * this.anchorX);
        float focalY = rootLoc[1] + (rootH * this.anchorY);
        float halfW = Math.max(1.0f, rootW * 0.5f);
        float halfH = Math.max(1.0f, rootH * 0.5f);

        int[] viewLoc = new int[2];
        float minIconDist = Float.MAX_VALUE;

        for (AnimItem item : this.items) {
            View v = item.view;
            v.getLocationOnScreen(viewLoc);
            int vw = v.getWidth();
            int vh = v.getHeight();
            float cx = viewLoc[0] + (vw * 0.5f);
            float cy = viewLoc[1] + (vh * 0.5f);

            // Pivot in view-local coordinates so scaling around (pivotX, pivotY)
            // scales the view and displaces it radially outward from (focalX, focalY)
            item.pivotX = (vw * 0.5f) + ((focalX - cx) * this.radialSpread);
            item.pivotY = (vh * 0.5f) + ((focalY - cy) * this.radialSpread);

            float dist;
            if (this.directionMode == 1) {
                // Bottom-Up wave
                dist = Math.max(0.0f, ((rootLoc[1] + rootH) - cy) / (rootH * 0.30f));
            } else if (this.directionMode == 2) {
                // Top-Down wave
                dist = Math.max(0.0f, (cy - rootLoc[1]) / (rootH * 0.30f));
            } else {
                // Mode 0: Radial Center-Out wave matching reference video
                // Inner columns (Col 1 & 2) lead outer columns (Col 0 & 3)
                float nx = (cx - focalX) / halfW;
                float ny = (cy - focalY) / halfH;
                dist = (float) Math.hypot(nx * 1.35f, ny * 0.85f);
            }

            item.rawDist = dist;
            if (!item.isWidget && dist < minIconDist) {
                minIconDist = dist;
            }
        }

        if (minIconDist == Float.MAX_VALUE) {
            minIconDist = 0.0f;
        }

        // Normalize distances so the center-most 4 icons start immediately at delay = 0ms
        for (AnimItem item : this.items) {
            float relDist = Math.max(0.0f, item.rawDist - minIconDist);
            long waveDelay = (long) (relDist * this.staggerNs * 3.1f);
            if (item.isWidget) {
                waveDelay += this.widgetDelayNs;
            }
            item.delayNs = Math.min(this.maxDelayNs, waveDelay);
            item.progress = 0.0f;
            applyTransform(item, false);
        }

        FramePacingPolicy.ensureInitialized();
        this.extraDelayNs = Math.max(0L, Math.min(80L, startDelayMs)) * 1_000_000L;
        this.startNs = System.nanoTime() + this.extraDelayNs;
        this.awaitingFirstFrame = FramePacingPolicy.isEnabled();
        this.framePacer.reset();
        this.running = true;
        Choreographer.getInstance().postFrameCallback(this);
        XLog.i("Started 3D radial unlock fly-in on " + this.items.size() + " items");
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        if (!this.running) {
            return;
        }
        try {
            long now;
            if (FramePacingPolicy.isEnabled()) {
                long vsyncNs = (frameTimeNanos > 0L) ? frameTimeNanos : System.nanoTime();
                if (!this.framePacer.ready(
                        vsyncNs,
                        FramePacingPolicy.getAnimationFps(),
                        FramePacingPolicy.getCapturePacingHz())) {
                    Choreographer.getInstance().postFrameCallback(this);
                    return;
                }
                if (this.awaitingFirstFrame) {
                    this.awaitingFirstFrame = false;
                    this.startNs = vsyncNs + this.extraDelayNs;
                }
                now = vsyncNs;
            } else {
                this.awaitingFirstFrame = false;
                now = System.nanoTime();
            }
            boolean anyMoving = false;
            float settleLimitSec = (this.durationMs / 1000.0f) * 1.85f;

            for (AnimItem item : this.items) {
                long elapsedNs = now - (this.startNs + item.delayNs);
                if (elapsedNs < 0L) {
                    item.progress = 0.0f;
                    applyTransform(item, false);
                    anyMoving = true;
                } else {
                    float tSec = elapsedNs / 1_000_000_000.0f;
                    float x = evaluateSpring(tSec);
                    item.progress = x;
                    applyTransform(item, true);
                    if (tSec < settleLimitSec && Math.abs(1.0f - x) > 0.0012f) {
                        anyMoving = true;
                    }
                }
            }

            if (anyMoving) {
                Choreographer.getInstance().postFrameCallback(this);
            } else {
                finishAnimation();
            }
        } catch (Throwable t) {
            XLog.e("Error during unlock animation frame", t);
            finishAnimation();
        }
    }

    /**
     * Exact closed-form analytical solution for a damped harmonic oscillator starting at 0
     * with target 1 and initial velocity 0. Frame-rate independent (60/90/120Hz).
     */
    private float evaluateSpring(float tSec) {
        if (tSec <= 0.0f) {
            return 0.0f;
        }
        float zeta = this.dampingRatio;
        float w0 = this.omega0;
        double expTerm = Math.exp(-zeta * w0 * tSec);
        double pos;
        if (zeta < 0.999f) {
            double sq = Math.sqrt(1.0d - (zeta * zeta));
            double wd = w0 * sq;
            pos = 1.0d - (expTerm * (Math.cos(wd * tSec) + ((zeta / sq) * Math.sin(wd * tSec))));
        } else {
            pos = 1.0d - (expTerm * (1.0d + (w0 * tSec)));
        }
        if (tSec > (this.durationMs / 1000.0f) * 1.6f && Math.abs(1.0d - pos) < 0.0015d) {
            return 1.0f;
        }
        return (float) pos;
    }

    private void applyTransform(AnimItem item, boolean started) {
        View v = item.view;
        if (!started) {
            float s = this.startScale;
            this.tempMatrix.setScale(s, s, item.pivotX, item.pivotY);
            v.setAnimationMatrix(this.tempMatrix);
            v.setTransitionAlpha(0.0f);
            return;
        }
        float p = item.progress;
        float inv = 1.0f - p;
        float s = 1.0f + ((this.startScale - 1.0f) * inv);
        this.tempMatrix.setScale(s, s, item.pivotX, item.pivotY);
        v.setAnimationMatrix(this.tempMatrix);
        float alpha = Math.max(0.0f, Math.min(1.0f, p * this.fadeMultiplier));
        v.setTransitionAlpha(alpha);
    }

    private void finishAnimation() {
        this.running = false;
        this.awaitingFirstFrame = false;
        this.framePacer.reset();
        try {
            Choreographer.getInstance().removeFrameCallback(this);
        } catch (Throwable ignored) {
        }
        for (AnimItem item : this.items) {
            try {
                item.view.setAnimationMatrix(null);
                item.view.setTransitionAlpha(1.0f);
            } catch (Throwable ignored) {
            }
        }
        this.items.clear();

        for (int i = this.clipBackups.size() - 1; i >= 0; i--) {
            ClipBackup backup = this.clipBackups.get(i);
            try {
                backup.group.setClipChildren(backup.clipChildren);
                backup.group.setClipToPadding(backup.clipToPadding);
            } catch (Throwable ignored) {
            }
        }
        this.clipBackups.clear();
    }

    private void disableAncestorClipping(View root) {
        this.clipBackups.clear();
        Map<ViewGroup, Boolean> visited = new IdentityHashMap<>();
        for (AnimItem item : this.items) {
            ViewParent parent = item.view.getParent();
            while (parent instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) parent;
                if (!visited.containsKey(group)) {
                    visited.put(group, Boolean.TRUE);
                    this.clipBackups.add(new ClipBackup(
                            group, group.getClipChildren(), group.getClipToPadding()));
                    group.setClipChildren(false);
                    group.setClipToPadding(false);
                }
                if (group == root) {
                    break;
                }
                parent = group.getParent();
            }
        }
    }

    private void collectVisibleTargets(View root, int rootLeft, int rootW, int rootH) {
        this.items.clear();
        List<ViewGroup> cellLayouts = new ArrayList<>();
        List<View> extraViews = new ArrayList<>();
        findHomeContainers(root, cellLayouts, extraViews);

        Rect visibleRect = new Rect();
        int[] loc = new int[2];

        if (this.includeDock) {
            for (View extra : extraViews) {
                if (extra.isShown()
                        && extra.getWidth() > 0
                        && extra.getHeight() > 0
                        && extra.getGlobalVisibleRect(visibleRect)) {
                    AnimItem item = new AnimItem();
                    item.view = extra;
                    item.isWidget = false;
                    this.items.add(item);
                }
            }
        }

        for (ViewGroup cell : cellLayouts) {
            boolean isHotseat =
                    (this.hotseatCellClass != null && this.hotseatCellClass.isInstance(cell))
                            || cell.getClass().getName().contains("Hotseat");
            if (isHotseat && !this.includeDock) {
                continue;
            }
            if (!cell.isShown() || !cell.getGlobalVisibleRect(visibleRect)) {
                continue;
            }
            // Ensure the CellLayout is actually on the currently visible workspace page
            cell.getLocationOnScreen(loc);
            float cellCenterX = loc[0] + (cell.getWidth() * 0.5f);
            if (cellCenterX < rootLeft - (rootW * 0.15f)
                    || cellCenterX > rootLeft + (rootW * 1.15f)) {
                continue;
            }

            int childCount = cell.getChildCount();
            for (int i = 0; i < childCount; i++) {
                View child = cell.getChildAt(i);
                if (child != null
                        && child.getVisibility() == View.VISIBLE
                        && child.getWidth() > 0
                        && child.getHeight() > 0
                        && child.getGlobalVisibleRect(visibleRect)) {
                    AnimItem item = new AnimItem();
                    item.view = child;
                    item.isWidget = isWidgetView(child, rootW, rootH);
                    this.items.add(item);
                }
            }
        }
    }

    private static boolean isWidgetView(View view, int screenW, int screenH) {
        if (view instanceof AppWidgetHostView) {
            return true;
        }
        String clsName = view.getClass().getName();
        if (clsName.contains("Widget") || clsName.contains("Spannable")) {
            return true;
        }
        return view.getWidth() > (screenW * 0.34f) || view.getHeight() > (screenH * 0.17f);
    }

    private void findHomeContainers(View v, List<ViewGroup> cellLayouts, List<View> extras) {
        if (v == null || v.getVisibility() != View.VISIBLE) {
            return;
        }
        if (this.cellLayoutClass != null && this.cellLayoutClass.isInstance(v)) {
            cellLayouts.add((ViewGroup) v);
            return;
        }
        String className = v.getClass().getName();
        if (className.endsWith(".QSBContainer") || className.endsWith(".PageIndicatorView")) {
            extras.add(v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            int count = group.getChildCount();
            for (int i = 0; i < count; i++) {
                findHomeContainers(group.getChildAt(i), cellLayouts, extras);
            }
        }
    }
}
