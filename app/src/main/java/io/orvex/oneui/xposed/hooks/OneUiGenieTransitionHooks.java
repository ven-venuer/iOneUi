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
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.Refl;
import io.orvex.oneui.xposed.SafeHook;
import io.orvex.oneui.xposed.XLog;
import io.orvex.oneui.xposed.genie.AppGenieMotion;
import io.orvex.oneui.xposed.genie.AppGenieTrajectory;
import io.orvex.oneui.xposed.genie.AppWindowDeformation;
import io.orvex.oneui.xposed.genie.Ba31kGenieMotion;
import io.orvex.oneui.xposed.genie.CpiSpringInterpolator;
import io.orvex.oneui.xposed.genie.GenieIconProjection;
import io.orvex.oneui.xposed.util.FramePacer;
import io.orvex.oneui.xposed.util.FramePacingPolicy;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Exact Samsung One UI 9 ({@code com.honeyspace.transition}) reproduction of
 * CherryPick Icons 0.3.20-dev's {@code AppGenieTransition}, {@code Ba31kAppTransitions},
 * {@code GenieTransitionLayers}, and {@code Ba31kTransitionBackdrop}.
 *
 * <p>Captures the live app window {@link SurfaceControl} buffer via SurfaceFlinger's
 * {@code ScreenCaptureInternal.captureLayers} and renders both the live app window and
 * floating icon through Skia's hardware 3x3/4x4 projective homography matrix
 * ({@link AppWindowDeformation#writeProjectiveMatrix}) on {@code ContainerView}, producing
 * true 3D perspective, asymmetric top/bottom edge deformation, droplet corner morphing,
 * and CPI's exact analytical spring open/close physics.
 */
public final class OneUiGenieTransitionHooks {
    private static final String PLAYER_IMPL_CLASS =
            "com.honeyspace.transition.anim.floating.FloatingAnimator$Player";
    private static final String UPDATE_INFO_CLASS =
            "com.honeyspace.transition.anim.floating.UpdateInfo";
    private static final String CONTAINER_VIEW_CLASS =
            "com.honeyspace.transition.anim.floating.ContainerView";
    private static final String CONTAINER_WIDGET_VIEW_CLASS =
            "com.honeyspace.transition.anim.floating.ContainerWidgetView";
    private static final String VALUE_BASE_CALCULATOR_CLASS =
            "com.honeyspace.transition.anim.floating.ValueBaseCalculator";
    private static final String SPRING_ANIM_PLAYER_CLASS =
            "com.honeyspace.transition.anim.floating.SpringAnimPlayer";
    private static final String RECT_F_SPRING_ANIM_CLASS =
            "com.honeyspace.transition.anim.RectFSpringAnim";
    private static final String BLUR_ANIMATOR_CLASS =
            "com.honeyspace.transition.anim.BlurAnimator";
    private static final String CAPTURED_BLUR_MANAGER_CLASS = "u1.q";
    private static final String CAPTURED_BLUR_VIEW_CLASS =
            "com.honeyspace.core.background.presentation.CapturedBlurView";
    private static final String APP_LAUNCH_DELEGATE_CLASS =
            "com.honeyspace.transition.delegate.AppLaunchAnimationDelegate";
    private static final String APP_CLOSE_DELEGATE_CLASS =
            "com.honeyspace.transition.delegate.AppCloseAnimationDelegate";
    private static final String SHELL_TRANSITION_MANAGER_CLASS =
            "com.honeyspace.transition.ShellTransitionManager";
    private static final String BASE_REMOTE_ACTION_HANDLER_CLASS =
            "com.honeyspace.transition.engine.remote.actionhandlers.BaseRemoteActionHandler";
    private static final String OPEN_FULL_FOLDER_CLASS =
            "com.honeyspace.ui.honeypots.folder.presentation.OpenFullFolderContainer";
    private static final String OPEN_POPUP_FOLDER_CLASS =
            "com.honeyspace.ui.honeypots.folder.presentation.OpenPopupFolderContainer";
    private static final String OPEN_FOLDER_BLUR_BG_CLASS =
            "com.honeyspace.ui.honeypots.folder.presentation.OpenFolderBlurBackground";

    private static final long POSE_NS = 3_000_000_000L;
    private static final long BACKDROP_VALID_NS = 70_000_000L;
    private static final float CAPTURE_SCALE = 0.55f;
    private static final float CAPTURE_MAX_SHORT_SIDE_PX = 540.0f;
    private static final float PROBE_CAPTURE_SCALE = 0.04f;
    private static final long CONTENT_CROSSFADE_NS = 110_000_000L;
    private static final long OPEN_EARLY_RETRY_MIN_NS = 16_000_000L;
    private static final long PLACEHOLDER_RETRY_NS = 40_000_000L;
    private static final long OPEN_UNIFORM_REFRESH_NS = 55_000_000L;
    private static final long OPEN_SPLASH_REFRESH_NS = 80_000_000L;
    private static final int OPEN_MAX_PLACEHOLDER_RETRIES = 6;
    private static final int OPEN_MAX_UNIFORM_REFRESHES = 4;
    private static final int OPEN_MAX_SPLASH_REFRESHES = 2;
    private static final int PLACEHOLDER_COLOR = 0xFF141416;

    private static final int CONTENT_EMPTY = 0;
    private static final int CONTENT_BLANK_BLACK = 1;
    private static final int CONTENT_UNIFORM = 2;
    private static final int CONTENT_SPLASH = 3;
    private static final int CONTENT_FULL_UI = 4;
    private static final int ANALYSIS_QUALITY_MASK = 0x7;
    private static final int ANALYSIS_OPAQUE_BIT = 0x8;

    private static final float[] SAMPLE_GRID_X = {0.14f, 0.32f, 0.50f, 0.68f, 0.86f};
    private static final float[] SAMPLE_GRID_Y = {0.10f, 0.23f, 0.36f, 0.50f, 0.64f, 0.77f, 0.90f};

    private static Class<?> containerViewClass;
    private static Class<?> containerWidgetViewClass;
    private static Field viewRenderNodeField;
    private static Method captureLayersMethod;
    private static Method captureLayersArgsMethod;
    private static Constructor<?> layerArgsBuilderCtor;
    private static Method layerArgsSetSourceCropMethod;
    private static Method layerArgsSetFrameScaleMethod;
    private static Method layerArgsSetChildrenOnlyMethod;
    private static Method layerArgsBuildMethod;
    private static Method asBitmapMethod;
    private static Method getHardwareBufferMethod;
    private static Method containsSecureLayersMethod;
    private static Constructor<SurfaceControl> surfaceControlCopyCtor;
    private static Constructor<SurfaceControl> surfaceControlEmptyCtor;
    private static Method surfaceControlCopyFromMethod;
    private static volatile Handler captureHandler;
    private static boolean captureApiResolved;
    private static volatile Bitmap placeholderBitmap;

    private static final Map<Object, PlayerGenieSession> SESSIONS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, DrawPose> VIEW_POSES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, Boolean> ORIG_CLIP_OUTLINE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<SurfaceControl, Object> HIDDEN_LEASH_OWNERS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Boolean> HIDDEN_UPDATE_INFOS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, Boolean> OPEN_FOLDER_INSTANCES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, Boolean> CLOSING_CONTAINERS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static boolean loggedFolderGhostSuppression;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final Runnable CLEAR_BLUR_WATCHDOG =
            OneUiGenieTransitionHooks::clearOneUi7BackdropBlur;
    private static volatile boolean lastTransitionWasOpening;
    private static boolean nativeBlurAnimatorPresent;
    private static Class<?> capturedBlurViewClass;
    private static WeakReference<View> capturedBlurViewRef;
    private static WeakReference<Object> capturedBlurVmRef;
    private static Method capturedBlurSetAlphaMethod;
    private static int capturedBlurCtxHash;
    private static boolean weOwnCapturedBlur;
    private static float lastCapturedBlurAlpha = -1.0f;
    private static final Runnable FOCUS_CLEAR_WATCHDOG = () -> {
        if (weOwnCapturedBlur && lastTransitionWasOpening) {
            clearOneUi7BackdropBlur();
        }
    };

    private static final ThreadLocal<Frame> CURRENT_FRAME = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> IN_ELIGIBLE_SPRING_PLAY = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> IN_MOVING = new ThreadLocal<>();
    private static final ThreadLocal<View> DRAWING_VIEW = new ThreadLocal<>();
    private static final ThreadLocal<float[]> SCRATCH_16 =
            ThreadLocal.withInitial(() -> new float[16]);

    private static volatile BackdropFrame backdropFrame;
    private static volatile Ba31kConfig lastBa31kConfig;
    private static volatile long cachedGenieVersion = Long.MIN_VALUE;
    private static volatile GenieConfig cachedGenieConfig;
    private static volatile long cachedBa31kVersion = Long.MIN_VALUE;
    private static volatile Ba31kConfig cachedBa31kConfig;

    private static final AtomicLong OPEN_FRAMES = new AtomicLong();
    private static final AtomicLong CLOSE_FRAMES = new AtomicLong();

    private static final class GenieConfig {
        final boolean enabled;
        final boolean opening;
        final boolean closing;
        final double strength;
        final double openResponse;
        final double closeResponse;
        final boolean droplet;
        final boolean trajectory;

        GenieConfig(
                boolean enabled,
                boolean opening,
                boolean closing,
                double strength,
                double openResponse,
                double closeResponse,
                boolean droplet,
                boolean trajectory) {
            this.enabled = enabled;
            this.opening = opening;
            this.closing = closing;
            this.strength = strength;
            this.openResponse = openResponse;
            this.closeResponse = closeResponse;
            this.droplet = droplet;
            this.trajectory = trajectory;
        }
    }

    private static final class Ba31kConfig {
        final boolean opening;
        final boolean closing;
        final double strength;
        final double droplet;
        final double openSpeed;
        final double closeSpeed;
        final double bounce;
        final double stiffness;
        final double damping;
        final double initialVelocity;
        final boolean backdrop;

        Ba31kConfig(
                boolean opening,
                boolean closing,
                double strength,
                double droplet,
                double openSpeed,
                double closeSpeed,
                double bounce,
                double stiffness,
                double damping,
                double initialVelocity,
                boolean backdrop) {
            this.opening = opening;
            this.closing = closing;
            this.strength = strength;
            this.droplet = droplet;
            this.openSpeed = openSpeed;
            this.closeSpeed = closeSpeed;
            this.bounce = bounce;
            this.stiffness = stiffness;
            this.damping = damping;
            this.initialVelocity = initialVelocity;
            this.backdrop = backdrop;
        }

        double speed(boolean isOpening) {
            return isOpening ? openSpeed : closeSpeed;
        }

        boolean sameParameters(Ba31kConfig other) {
            if (other == null) {
                return false;
            }
            return opening == other.opening
                    && closing == other.closing
                    && Double.compare(strength, other.strength) == 0
                    && Double.compare(droplet, other.droplet) == 0
                    && Double.compare(openSpeed, other.openSpeed) == 0
                    && Double.compare(closeSpeed, other.closeSpeed) == 0
                    && Double.compare(bounce, other.bounce) == 0
                    && Double.compare(stiffness, other.stiffness) == 0
                    && Double.compare(damping, other.damping) == 0
                    && Double.compare(initialVelocity, other.initialVelocity) == 0
                    && backdrop == other.backdrop;
        }
    }

    private static final class RadiusTiming {
        final boolean opening;
        final long start;
        long last;

        RadiusTiming(boolean opening, long start, long last) {
            this.opening = opening;
            this.start = start;
            this.last = last;
        }
    }

    private static final class BackdropFrame {
        final double amount;
        final long time;

        BackdropFrame(double amount, long time) {
            this.amount = amount;
            this.time = time;
        }
    }

    private static final class PlayerGenieSession {
        final AppGenieMotion genieMotion = new AppGenieMotion();
        final Ba31kGenieMotion ba31kMotion = new Ba31kGenieMotion();
        final AppGenieTrajectory trajectory = new AppGenieTrajectory();
        final FramePacer capturePacer = new FramePacer();
        RadiusTiming radiusTiming;
        boolean swipe;
        boolean isTaskLaunch;
        boolean caughtActiveTransition;
        AppWindowDeformation lastDeformation;
        long lastCaughtMoveNs;

        volatile Bitmap appBitmap;
        volatile int bitmapQuality = CONTENT_EMPTY;
        volatile boolean bitmapOpaque = true;
        volatile WeakReference<SurfaceControl> capturedLeash;
        volatile int capturedTaskId = -1;
        volatile boolean needsRefreshCapture;
        volatile boolean remoteFinishedWhileClosing;
        volatile float bitmapScaleX = 1.0f;
        volatile float bitmapScaleY = 1.0f;
        volatile boolean secureLayer;
        volatile boolean captureInFlight;
        volatile int captureGen;
        volatile boolean placeholderShown;
        volatile long lastCaptureNs;
        volatile long bitmapFirstReadyNs;
        volatile boolean lateBitmapReveal;
        volatile int captureCount;
        volatile int placeholderRetryCount;
        volatile int openRefreshCount;
        boolean lastOpeningKnown;
        boolean lastOpening;
        boolean leashHidden;
        boolean leashOwnerRecorded;
        boolean suppressFolderGhost;
        boolean using3DActive;
        long lastCaptureAttemptNs;

        Bitmap shaderBoundBitmap;
        BitmapShader bitmapShader;
        Bitmap placeholderShaderBoundBitmap;
        BitmapShader placeholderShader;
        final Matrix shaderMatrix = new Matrix();
        final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final Paint placeholderPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final Paint solidBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path roundClipPath = new Path();
        float lastClipW = -1.0f;
        float lastClipH = -1.0f;
        float lastClipR = -1.0f;
        final RectF srcRectF = new RectF();
        final RectF dstRectF = new RectF();

        // Per-session reusable scratch objects for zero-allocation 60-120fps frames on UI thread.
        final Matrix reusableMatrix = new Matrix();
        final Rect reusableCrop = new Rect();
        final RectF reusableRect = new RectF();
        final RectF reusableFullRect = new RectF();
        final RectF reusableIconRect = new RectF();
        final DrawPose reusablePose = new DrawPose(this, reusableMatrix, reusableCrop);
        final Frame reusableFrame = new Frame();
        WeakReference<View> boundPoseContainer;
        WeakReference<View> clipDisabledContainer;

        void resetCapture() {
            captureGen++;
            appBitmap = null;
            bitmapQuality = CONTENT_EMPTY;
            bitmapOpaque = true;
            capturedLeash = null;
            capturedTaskId = -1;
            needsRefreshCapture = false;
            shaderBoundBitmap = null;
            bitmapShader = null;
            secureLayer = false;
            captureInFlight = false;
            placeholderShown = false;
            lastCaptureNs = 0L;
            lastCaptureAttemptNs = 0L;
            bitmapFirstReadyNs = 0L;
            lateBitmapReveal = false;
            captureCount = 0;
            placeholderRetryCount = 0;
            openRefreshCount = 0;
            capturePacer.reset();
        }

        void resetPhaseState() {
            placeholderRetryCount = 0;
            openRefreshCount = 0;
            placeholderShown = false;
            lateBitmapReveal = false;
            leashOwnerRecorded = false;
        }

        void markRefreshCapture() {
            needsRefreshCapture = true;
            secureLayer = false;
            lastCaptureAttemptNs = 0L;
            leashOwnerRecorded = false;
            capturePacer.reset();
        }
    }

    private static final class DrawPose {
        final PlayerGenieSession session;
        final Matrix matrix;
        final Rect cropRect;
        long time;
        View bgView;
        View fgView;
        Bitmap appBitmap;
        Bitmap placeholderBitmap;
        boolean bitmapOpaque;
        boolean opening;
        float progress;
        float stagedW;
        float stagedH;
        float placeholderAlpha;
        float windowAlpha;
        float bgAlpha;
        float fgAlpha;
        float cornerRadius;

        DrawPose(PlayerGenieSession session, Matrix matrix, Rect cropRect) {
            this.session = session;
            this.matrix = matrix;
            this.cropRect = cropRect;
        }

        void update(
                long time,
                View bgView,
                View fgView,
                Bitmap appBitmap,
                Bitmap placeholderBitmap,
                boolean bitmapOpaque,
                boolean opening,
                float progress,
                float stagedW,
                float stagedH,
                float placeholderAlpha,
                float windowAlpha,
                float bgAlpha,
                float fgAlpha,
                float cornerRadius) {
            this.time = time;
            this.bgView = bgView;
            this.fgView = fgView;
            this.appBitmap = appBitmap;
            this.placeholderBitmap = placeholderBitmap;
            this.bitmapOpaque = bitmapOpaque;
            this.opening = opening;
            this.progress = progress;
            this.stagedW = stagedW;
            this.stagedH = stagedH;
            this.placeholderAlpha = placeholderAlpha;
            this.windowAlpha = windowAlpha;
            this.bgAlpha = bgAlpha;
            this.fgAlpha = fgAlpha;
            this.cornerRadius = cornerRadius;
        }
    }

    private static final class Frame {
        Object player;
        PlayerGenieSession session;
        Rect crop;
        RectF screenRect;
        double minimized;
        float progress;
        boolean opening;
        boolean widget;
        long time;
        Ba31kConfig ba31k;
        float nativeAlpha;
        float bgAlpha;
        float fgAlpha;
        AppWindowDeformation deformation;
        boolean using3DContainerRender;
        DrawPose stagedPose;
        Object primaryUpdateInfo;

        void set(
                Object player,
                PlayerGenieSession session,
                Rect crop,
                RectF screenRect,
                double minimized,
                float progress,
                boolean opening,
                boolean widget,
                long time,
                Ba31kConfig ba31k,
                float nativeAlpha,
                float bgAlpha,
                float fgAlpha,
                AppWindowDeformation deformation,
                boolean using3DContainerRender,
                DrawPose stagedPose) {
            this.player = player;
            this.session = session;
            this.crop = crop;
            this.screenRect = screenRect;
            this.minimized = minimized;
            this.progress = progress;
            this.opening = opening;
            this.widget = widget;
            this.time = time;
            this.ba31k = ba31k;
            this.nativeAlpha = nativeAlpha;
            this.bgAlpha = bgAlpha;
            this.fgAlpha = fgAlpha;
            this.deformation = deformation;
            this.using3DContainerRender = using3DContainerRender;
            this.stagedPose = stagedPose;
            this.primaryUpdateInfo = null;
        }
    }

    private OneUiGenieTransitionHooks() {
    }

    public static void install(ClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        containerViewClass = Refl.findClass(CONTAINER_VIEW_CLASS, classLoader);
        containerWidgetViewClass = Refl.findClass(CONTAINER_WIDGET_VIEW_CLASS, classLoader);
        resolveViewRenderNodeField();
        resolveScreenCaptureApi(classLoader);
        FramePacingPolicy.ensureInitialized();

        int hooks = 0;
        hooks += installPlayerHooks(classLoader);
        hooks += installParallelTransitionHooks(classLoader);
        hooks += installUpdateInfoHook(classLoader);
        hooks += installContainerDrawHook();
        hooks += installSpeedHooks(classLoader);
        hooks += installBackdropHook(classLoader);

        XLog.i("OneUiGenieTransitionHooks installed: hooks="
                + hooks
                + " captureApi="
                + (captureLayersMethod != null)
                + " layerArgsApi="
                + (captureLayersArgsMethod != null)
                + " asyncCapture="
                + (surfaceControlCopyCtor != null || surfaceControlCopyFromMethod != null)
                + " renderNodeClip="
                + (viewRenderNodeField != null));
    }

    private static void resolveViewRenderNodeField() {
        try {
            Field f = View.class.getDeclaredField("mRenderNode");
            f.setAccessible(true);
            viewRenderNodeField = f;
        } catch (Throwable t) {
            XLog.d("View.mRenderNode field unavailable: " + t.getMessage());
        }
    }

    private static synchronized void resolveScreenCaptureApi(ClassLoader classLoader) {
        if (captureApiResolved) {
            return;
        }
        captureApiResolved = true;
        resolveSurfaceControlCloneApi();
        String[] candidates = {
            "android.window.ScreenCaptureInternal",
            "android.window.ScreenCapture",
            "android.view.SurfaceControl"
        };
        for (String clsName : candidates) {
            try {
                Class<?> cls = Class.forName(clsName, false, classLoader);
                for (Method m : cls.getDeclaredMethods()) {
                    if ("captureLayers".equals(m.getName())) {
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length == 3
                                && pts[0] == SurfaceControl.class
                                && pts[1] == Rect.class
                                && pts[2] == Float.TYPE) {
                            m.setAccessible(true);
                            captureLayersMethod = m;
                            Class<?> retType = m.getReturnType();
                            asBitmapMethod = retType.getDeclaredMethod("asBitmap");
                            asBitmapMethod.setAccessible(true);
                            try {
                                getHardwareBufferMethod =
                                        retType.getDeclaredMethod("getHardwareBuffer");
                                getHardwareBufferMethod.setAccessible(true);
                            } catch (Throwable ignored) {
                            }
                            try {
                                containsSecureLayersMethod =
                                        retType.getDeclaredMethod("containsSecureLayers");
                                containsSecureLayersMethod.setAccessible(true);
                            } catch (Throwable ignored) {
                            }
                            resolveLayerCaptureArgsApi(cls, clsName, classLoader);
                            return;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void resolveSurfaceControlCloneApi() {
        try {
            Constructor<SurfaceControl> copyCtor =
                    SurfaceControl.class.getDeclaredConstructor(SurfaceControl.class, String.class);
            copyCtor.setAccessible(true);
            surfaceControlCopyCtor = copyCtor;
        } catch (Throwable ignored) {
        }
        if (surfaceControlCopyCtor == null) {
            try {
                Constructor<SurfaceControl> emptyCtor =
                        SurfaceControl.class.getDeclaredConstructor();
                Method copyFrom = SurfaceControl.class.getDeclaredMethod(
                        "copyFrom", SurfaceControl.class, String.class);
                emptyCtor.setAccessible(true);
                copyFrom.setAccessible(true);
                surfaceControlEmptyCtor = emptyCtor;
                surfaceControlCopyFromMethod = copyFrom;
            } catch (Throwable ignored) {
            }
        }
    }

    private static Handler getCaptureHandler() {
        Handler h = captureHandler;
        if (h != null) {
            return h;
        }
        synchronized (OneUiGenieTransitionHooks.class) {
            h = captureHandler;
            if (h == null) {
                HandlerThread thread =
                        new HandlerThread("iOneUiCapture", Process.THREAD_PRIORITY_DISPLAY);
                thread.setDaemon(true);
                thread.start();
                h = new Handler(thread.getLooper());
                captureHandler = h;
            }
            return h;
        }
    }

    private static SurfaceControl cloneSurfaceControl(SurfaceControl src) {
        if (src == null || !src.isValid()) {
            return null;
        }
        try {
            Constructor<SurfaceControl> ctor = surfaceControlCopyCtor;
            if (ctor != null) {
                SurfaceControl copy = ctor.newInstance(src, "iOneUiCapture");
                if (copy != null && copy.isValid()) {
                    return copy;
                }
            }
            Constructor<SurfaceControl> empty = surfaceControlEmptyCtor;
            Method copyFrom = surfaceControlCopyFromMethod;
            if (empty != null && copyFrom != null) {
                SurfaceControl copy = empty.newInstance();
                copyFrom.invoke(copy, src, "iOneUiCapture");
                if (copy != null && copy.isValid()) {
                    return copy;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void safeReleaseSurfaceControl(SurfaceControl sc) {
        if (sc == null) {
            return;
        }
        try {
            if (sc.isValid()) {
                sc.release();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void resolveLayerCaptureArgsApi(
            Class<?> captureCls, String clsName, ClassLoader classLoader) {
        try {
            Class<?> layerArgsCls =
                    Class.forName(clsName + "$LayerCaptureArgs", false, classLoader);
            Class<?> builderCls =
                    Class.forName(clsName + "$LayerCaptureArgs$Builder", false, classLoader);
            Method captureArgsMethod = captureCls.getDeclaredMethod("captureLayers", layerArgsCls);
            Constructor<?> ctor = builderCls.getDeclaredConstructor(SurfaceControl.class);
            Method setSourceCrop = findMethodInHierarchy(builderCls, "setSourceCrop", Rect.class);
            Method setFrameScale =
                    findMethodInHierarchy(builderCls, "setFrameScale", Float.TYPE);
            Method setChildrenOnly =
                    findMethodInHierarchy(builderCls, "setChildrenOnly", Boolean.TYPE);
            Method build = findMethodInHierarchy(builderCls, "build");
            if (captureArgsMethod != null
                    && ctor != null
                    && setSourceCrop != null
                    && setFrameScale != null
                    && setChildrenOnly != null
                    && build != null) {
                captureArgsMethod.setAccessible(true);
                ctor.setAccessible(true);
                setSourceCrop.setAccessible(true);
                setFrameScale.setAccessible(true);
                setChildrenOnly.setAccessible(true);
                build.setAccessible(true);
                captureLayersArgsMethod = captureArgsMethod;
                layerArgsBuilderCtor = ctor;
                layerArgsSetSourceCropMethod = setSourceCrop;
                layerArgsSetFrameScaleMethod = setFrameScale;
                layerArgsSetChildrenOnlyMethod = setChildrenOnly;
                layerArgsBuildMethod = build;
            }
        } catch (Throwable ignored) {
        }
    }

    private static Method findMethodInHierarchy(
            Class<?> cls, String name, Class<?>... paramTypes) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                return cur.getDeclaredMethod(name, paramTypes);
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static int installPlayerHooks(ClassLoader classLoader) {
        Class<?> playerCls = Refl.findClass(PLAYER_IMPL_CLASS, classLoader);
        if (playerCls == null) {
            return 0;
        }
        int count = 0;

        String[] openFolderClasses = {
                OPEN_FULL_FOLDER_CLASS, OPEN_POPUP_FOLDER_CLASS, OPEN_FOLDER_BLUR_BG_CLASS };
        for (String clsName : openFolderClasses) {
            count += Refl.hookConstructors(classLoader, clsName,
                    SafeHook.after("OpenFolder.ctor", param -> {
                        if (param.thisObject instanceof View v) {
                            OPEN_FOLDER_INSTANCES.put(v, Boolean.TRUE);
                        }
                    }));
        }

        count += Refl.hookAll(playerCls, "setup",
                SafeHook.before("PlayerImpl.setup.genie", param -> {
                    Object player = param.thisObject;
                    if (player == null) {
                        return;
                    }
                    Object setupData = (param.args != null && param.args.length > 0)
                            ? param.args[0]
                            : null;
                    Object target = (setupData != null) ? Refl.call(setupData, "getTarget") : null;
                    boolean recentsTarget = isRecentsTargetObject(target);
                    if (recentsTarget) {
                        PlayerGenieSession session = getOrCreateSession(player);
                        session.isTaskLaunch = true;
                        session.suppressFolderGhost = false;
                        session.caughtActiveTransition = false;
                        session.lastDeformation = null;
                        session.lastCaughtMoveNs = 0L;
                        clearPlayerPoseAndState(player);
                    } else {
                        PlayerGenieSession existing = SESSIONS.get(player);
                        if (existing != null) {
                            existing.isTaskLaunch = false;
                            existing.suppressFolderGhost = false;
                            existing.caughtActiveTransition = false;
                            existing.lastDeformation = null;
                            existing.lastCaughtMoveNs = 0L;
                        }
                    }
                }));

        count += Refl.hookAll(playerCls, "start",
                SafeHook.before("PlayerImpl.start.genie", param -> {
                    Object player = param.thisObject;
                    if (player != null) {
                        boolean taskLaunch = (param.args != null
                                && param.args.length > 1
                                && Boolean.TRUE.equals(param.args[1]))
                                || isRecentsTargetPlayer(player);
                        PlayerGenieSession session = getOrCreateSession(player);
                        session.isTaskLaunch = taskLaunch;
                        session.caughtActiveTransition = false;
                        session.lastCaughtMoveNs = 0L;
                        if (taskLaunch) {
                            session.lastDeformation = null;
                            clearPlayerPoseAndState(player);
                            return;
                        }
                        session.swipe = false;
                        session.trajectory.reset();
                        session.radiusTiming = null;
                        session.resetPhaseState();
                        Object inputArg = (param.args != null && param.args.length > 0)
                                ? param.args[0]
                                : null;
                        if (inputArg == null || getBool(inputArg, "isForward", true)) {
                            session.remoteFinishedWhileClosing = false;
                        }
                        onPlayerTargetsOrPhaseChanged(player, session);
                    }
                }));

        count += Refl.hookAll(playerCls, "startSpring",
                SafeHook.before("PlayerImpl.startSpring.genie", param -> {
                    Object player = param.thisObject;
                    if (player != null) {
                        boolean recentsTarget = isRecentsTargetPlayer(player);
                        PlayerGenieSession session = getOrCreateSession(player);
                        session.isTaskLaunch = recentsTarget;
                        session.caughtActiveTransition = false;
                        session.lastCaughtMoveNs = 0L;
                        if (recentsTarget) {
                            session.lastDeformation = null;
                            clearPlayerPoseAndState(player);
                            return;
                        }
                        session.swipe = true;
                        session.trajectory.reset();
                        session.radiusTiming = null;
                        session.resetPhaseState();
                        session.genieMotion.onSwipeRelease();
                        session.ba31kMotion.onSwipeRelease();
                        onPlayerTargetsOrPhaseChanged(player, session);
                    }
                }));

        count += Refl.hookAll(playerCls, "catch",
                SafeHook.before("PlayerImpl.catch.genie", param -> {
                    Object player = param.thisObject;
                    if (player == null) {
                        return;
                    }
                    // isStartedWithCatch == false means NormalGestureAnimationStrategy.continueStart()
                    // intercepted a live opening/closing animation mid-flight (e.g. quick nav-bar swipe
                    // before app open finishes), whereas true means a fresh swipe from a settled app
                    // (e.g. entering Recent Apps / QuickSwitch / Overview).
                    boolean startedWithCatch = param.args != null
                            && param.args.length > 1
                            && Boolean.TRUE.equals(param.args[1]);
                    PlayerGenieSession existing = SESSIONS.get(player);
                    if (!startedWithCatch
                            && existing != null
                            && existing.using3DActive
                            && !existing.isTaskLaunch) {
                        existing.caughtActiveTransition = true;
                        existing.lastCaughtMoveNs = 0L;
                    } else if (existing != null) {
                        existing.caughtActiveTransition = false;
                        existing.lastCaughtMoveNs = 0L;
                    }
                }));

        count += Refl.hookAll(playerCls, "moving",
                SafeHook.before("PlayerImpl.moving.genie", param -> {
                    IN_MOVING.set(Boolean.TRUE);
                    Object player = param.thisObject;
                    if (player != null) {
                        PlayerGenieSession existing = SESSIONS.get(player);
                        if (existing != null
                                && !existing.caughtActiveTransition
                                && (existing.using3DActive || existing.leashHidden)) {
                            clearPlayerPoseAndState(player);
                        }
                        PlayerGenieSession session = getOrCreateSession(player);
                        session.swipe = true;
                    }
                }));

        count += Refl.hookAll(playerCls, "moving",
                SafeHook.after("PlayerImpl.moving.genie.end", param -> IN_MOVING.remove()));

        count += Refl.hookAllQuiet(playerCls, "desktopMoving",
                SafeHook.before("PlayerImpl.desktopMoving.genie", param -> {
                    IN_MOVING.set(Boolean.TRUE);
                    Object player = param.thisObject;
                    if (player != null) {
                        PlayerGenieSession existing = SESSIONS.get(player);
                        if (existing != null && (existing.using3DActive || existing.leashHidden)) {
                            clearPlayerPoseAndState(player);
                        }
                    }
                }));

        count += Refl.hookAllQuiet(playerCls, "desktopMoving",
                SafeHook.after("PlayerImpl.desktopMoving.genie.end", param -> IN_MOVING.remove()));

        count += Refl.hookAll(playerCls, "setContainerView",
                SafeHook.before("PlayerImpl.setContainerView.genie", param -> {
                    Object player = param.thisObject;
                    if (player != null) {
                        View oldView = asView(Refl.call(player, "getContainerView"));
                        View newView = (param.args != null && param.args.length > 0)
                                ? asView(param.args[0])
                                : null;
                        if (oldView != null && oldView != newView) {
                            CLOSING_CONTAINERS.remove(oldView);
                            clearContainerPose(oldView);
                        }
                        if (newView != null && newView != oldView) {
                            clearContainerPose(newView);
                        }
                    }
                }));

        count += Refl.hookAll(playerCls, "setContainerView",
                SafeHook.after("PlayerImpl.setContainerView.blurPreApply", param -> {
                    if (nativeBlurAnimatorPresent
                            || param.thisObject == null
                            || !ModulePrefs.isModuleEnabled()) {
                        return;
                    }
                    Object input = Refl.call(param.thisObject, "getInput");
                    if (input != null
                            && !getBool(input, "isForward", true)
                            && !getBool(input, "isWidget", false)) {
                        Ba31kConfig ba31k = loadBa31kConfig();
                        GenieConfig genie = loadGenieConfig();
                        boolean enabled = (ba31k != null && ba31k.backdrop)
                                || (ba31k == null && genie.enabled && ModulePrefs.getBoolean(
                                        ModulePrefs.KEY_BA31K_APP_BLUR,
                                        ModulePrefs.DEF_BA31K_APP_BLUR));
                        if (enabled) {
                            preApplyCloseBlur(param.thisObject);
                        }
                    }
                }));

        count += Refl.hookAllQuiet(playerCls, "play",
                SafeHook.before("PlayerImpl.play.blurPreApply", param -> {
                    if (nativeBlurAnimatorPresent
                            || param.thisObject == null
                            || !ModulePrefs.isModuleEnabled()) {
                        return;
                    }
                    Object input = Refl.call(param.thisObject, "getInput");
                    if (input != null
                            && !getBool(input, "isForward", true)
                            && !getBool(input, "isWidget", false)) {
                        Ba31kConfig ba31k = loadBa31kConfig();
                        GenieConfig genie = loadGenieConfig();
                        boolean enabled = (ba31k != null && ba31k.backdrop)
                                || (ba31k == null && genie.enabled && ModulePrefs.getBoolean(
                                        ModulePrefs.KEY_BA31K_APP_BLUR,
                                        ModulePrefs.DEF_BA31K_APP_BLUR));
                        if (enabled) {
                            preApplyCloseBlur(param.thisObject);
                        }
                    }
                }));

        count += Refl.hookAllQuiet(playerCls, "swapAppTargets",
                SafeHook.after("PlayerImpl.swapAppTargets.genie", param -> {
                    Object player = param.thisObject;
                    if (player != null) {
                        PlayerGenieSession session = SESSIONS.get(player);
                        if (session != null) {
                            onPlayerTargetsOrPhaseChanged(player, session);
                        }
                    }
                }));

        count += Refl.hookAll(playerCls, "targetsUpdate",
                SafeHook.after("PlayerImpl.targetsUpdate.genie", param -> {
                    Object player = param.thisObject;
                    if (player != null) {
                        PlayerGenieSession session = SESSIONS.get(player);
                        if (session != null) {
                            onPlayerTargetsOrPhaseChanged(player, session);
                        }
                    }
                }));

        count += Refl.hookAll(playerCls, "lateSetup",
                SafeHook.after("PlayerImpl.lateSetup.genie", param -> {
                    Object player = param.thisObject;
                    if (player != null) {
                        PlayerGenieSession session = SESSIONS.get(player);
                        if (session != null) {
                            onPlayerTargetsOrPhaseChanged(player, session);
                        }
                    }
                }));

        count += Refl.hookAll(playerCls, "reset",
                SafeHook.before("PlayerImpl.reset.genie", param -> {
                    Object player = param.thisObject;
                    if (player != null) {
                        if (isTopPlayerOnStack(player) && !lastTransitionWasOpening) {
                            clearOneUi7BackdropBlur();
                        }
                        View cv = asView(Refl.call(player, "getContainerView"));
                        if (cv != null) {
                            CLOSING_CONTAINERS.remove(cv);
                        }
                        clearPlayerContainerPose(player);
                        PlayerGenieSession session = SESSIONS.remove(player);
                        if (session != null) {
                            session.captureGen++;
                            session.using3DActive = false;
                            session.remoteFinishedWhileClosing = false;
                            session.suppressFolderGhost = false;
                            if (session.leashHidden) {
                                session.leashHidden = false;
                                session.leashOwnerRecorded = false;
                                CURRENT_FRAME.remove();
                                restoreHiddenLeashAlphaSafe(player, session);
                            } else {
                                releaseHiddenLeashOwnership(player);
                            }
                        } else {
                            releaseHiddenLeashOwnership(player);
                        }
                    }
                }));

        // Run after AppTransitionHooks.beforeHookedMethod on PlayerImpl.apply
        for (Method method : playerCls.getDeclaredMethods()) {
            if ("apply".equals(method.getName()) && method.getParameterTypes().length <= 1) {
                XposedBridge.hookMethod(
                        method,
                        new XC_MethodHook(XC_MethodHook.PRIORITY_LOWEST) {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                param.setObjectExtra("cpiGeniePrevious", CURRENT_FRAME.get());
                                CURRENT_FRAME.remove();
                                float rawProgress;
                                if (param.args != null
                                        && param.args.length > 0
                                        && param.args[0] instanceof Float f) {
                                    rawProgress = f.floatValue();
                                } else {
                                    Object out = Refl.getQuiet(param.thisObject, "outputData");
                                    rawProgress = (out != null)
                                            ? getFloat(out, "getProgress", 0.0f)
                                            : 0.0f;
                                }
                                try {
                                    onBeforePlayerApply(param.thisObject, rawProgress);
                                } catch (Throwable t) {
                                    XLog.e("OneUiGenieTransitionHooks.apply before failed", t);
                                }
                            }

                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                Frame prev = (Frame) param.getObjectExtra("cpiGeniePrevious");
                                if (prev == null) {
                                    CURRENT_FRAME.remove();
                                } else {
                                    CURRENT_FRAME.set(prev);
                                }
                            }
                        });
                count++;
            }
        }

        count += Refl.hookAllQuiet(playerCls, "makeUpdateInfo",
                SafeHook.after("PlayerImpl.makeUpdateInfo.genie", param -> {
                    Frame current = CURRENT_FRAME.get();
                    Object updateInfo = param.getResult();
                    if (updateInfo == null) {
                        return;
                    }
                    if (current != null && current.player == param.thisObject) {
                        current.primaryUpdateInfo = updateInfo;
                        if (current.using3DContainerRender) {
                            // UpdateInfo is an immutable Kotlin data class (private final float alpha)
                            // with no setAlpha() method, so mutate the backing field directly to hide
                            // the flat 2D SurfaceControl leash while ContainerView renders in 3D.
                            Refl.set(updateInfo, "alpha", 0.0f);
                            if (!current.session.leashHidden || !current.session.leashOwnerRecorded) {
                                current.session.leashHidden = true;
                                current.session.leashOwnerRecorded =
                                        recordLeashHiddenOwner(param.thisObject, current.opening, true);
                            }
                        } else if (current.session.leashHidden || current.session.leashOwnerRecorded) {
                            current.session.leashHidden = false;
                            current.session.leashOwnerRecorded = false;
                            recordLeashHiddenOwner(param.thisObject, current.opening, false);
                        }
                    } else if (current == null && isPlayerRendering3D(param.thisObject)) {
                        // Direct topWindowUpdater.invoke() outside apply() (e.g. from targetsUpdate)
                        // while ContainerView is actively rendering in 3D: keep the leash hidden so
                        // the swapped target never flashes in flat 2D over the 3D card.
                        Refl.set(updateInfo, "alpha", 0.0f);
                        HIDDEN_UPDATE_INFOS.put(updateInfo, Boolean.TRUE);
                        PlayerGenieSession session = SESSIONS.get(param.thisObject);
                        boolean recorded = recordLeashHiddenOwner(
                                param.thisObject,
                                isPlayerForward(param.thisObject, true),
                                true);
                        if (session != null) {
                            session.leashHidden = true;
                            session.leashOwnerRecorded = recorded;
                        }
                    }
                }));

        count += Refl.hookAll(classLoader, "com.honeyspace.transition.anim.floating.RemoteTargetUpdaterKt", "setUpdate", SafeHook.before("RemoteTargetUpdaterKt.setUpdate.genie", param -> { Object wc = (param.args != null && param.args.length > 0 && param.args[0] != null) ? Refl.get(param.args[0], "windowConfiguration") : null; if (wc != null && Integer.valueOf(2).equals(Refl.call(wc, "getActivityType"))) return; Frame current = CURRENT_FRAME.get(); Object updateInfo = (param.args != null && param.args.length >= 2) ? param.args[1] : null; if (updateInfo != null && current != null && param.args[0] != null && Integer.valueOf(current.opening ? 0 : 1).equals(Refl.get(param.args[0], "mode"))) { current.primaryUpdateInfo = updateInfo; if (current.using3DContainerRender) { Refl.set(updateInfo, "alpha", 0.0f); if (!current.session.leashHidden || !current.session.leashOwnerRecorded) { current.session.leashHidden = true; current.session.leashOwnerRecorded = recordLeashHiddenOwner(current.player, current.opening, true); } } else if (current.session.leashHidden || current.session.leashOwnerRecorded) { current.session.leashHidden = false; current.session.leashOwnerRecorded = false; recordLeashHiddenOwner(current.player, current.opening, false); } } }));
        count += Refl.hookAll(classLoader, "com.honeyspace.transition.anim.floating.ValueAnimPlayer", "play", SafeHook.after("ValueAnimPlayer.play.speed", param -> {
            if (!ModulePrefs.isModuleEnabled()) return;
            Object calc = Refl.get(param.thisObject, "calculator");
            if (calc != null && Refl.getQuiet(calc, "positionInterpolator") instanceof CpiSpringInterpolator) return;
            Object inp = (calc != null) ? Refl.call(calc, "getInput") : null;
            if (inp == null) return;
            Object setObj = Refl.call(inp, "getAnimatorSet");
            if (!(setObj instanceof android.animation.AnimatorSet set)) return;
            boolean open = getBool(inp, "isForward", true);
            Ba31kConfig ba31k = loadBa31kConfig();
            GenieConfig g = loadGenieConfig();
            double spd = 1.0;
            boolean active = false;
            if (ba31k != null && (open ? ba31k.opening : ba31k.closing)) {
                spd = ba31k.speed(open) * Math.sqrt(ba31k.stiffness);
                active = true;
            } else if (g.enabled && (open ? g.opening : g.closing)) {
                spd = open ? (0.240 / g.openResponse) : (0.336 / g.closeResponse);
                active = true;
            }
            if (active && Double.isFinite(spd) && spd > 0.05 && Math.abs(spd - 1.0) > 0.01) {
                long rootD = set.getDuration();
                if (rootD > 0) set.setDuration(Math.max(40L, Math.round(rootD / spd)));
                java.util.ArrayDeque<android.animation.Animator> q = new java.util.ArrayDeque<>();
                q.addAll(set.getChildAnimations());
                while (!q.isEmpty()) {
                    android.animation.Animator a = q.poll();
                    long d = a.getDuration();
                    if (d > 0) a.setDuration(Math.max(40L, Math.round(d / spd)));
                    long sd = a.getStartDelay();
                    if (sd > 0) a.setStartDelay(Math.round(sd / spd));
                    if (a instanceof android.animation.AnimatorSet sub) q.addAll(sub.getChildAnimations());
                }
                XLog.i("ValueAnimPlayer speed: open=" + open + " spd=" + spd + " rootD=" + rootD + " kids=" + set.getChildAnimations().size());
            }
        }));
        count += Refl.hookAll(playerCls, "applyContainer",
                SafeHook.after("PlayerImpl.applyContainer.parallel", param -> {
                    onAfterApplyContainer(param.thisObject);
                }));

        count += Refl.hookAll(playerCls, "applyBackground",
                SafeHook.after("PlayerImpl.applyBackground.genie", param -> {
                    onAfterApplyBackground(param.thisObject);
                }));

        return count;
    }

    private static int installParallelTransitionHooks(ClassLoader classLoader) {
        int count = 0;

        Class<?> launchDelegateCls = Refl.findClass(APP_LAUNCH_DELEGATE_CLASS, classLoader);
        int launchEarly = Refl.hookAllQuiet(launchDelegateCls, "earlyFinishRemoteTransitionOnly",
                SafeHook.before("AppLaunchDelegate.earlyFinish.parallel", param -> {
                    prepareDelegateForEarlyRemoteFinish(param.thisObject);
                }));
        if (launchEarly == 0) {
            launchEarly = Refl.hookAll(launchDelegateCls, "finishRemoteAnimation",
                    SafeHook.before("AppLaunchDelegate.finishRemoteAnimation.parallel", param -> {
                        prepareDelegateForEarlyRemoteFinish(param.thisObject);
                    }));
        }
        count += launchEarly;

        Class<?> closeDelegateCls = Refl.findClass(APP_CLOSE_DELEGATE_CLASS, classLoader);
        int closeEarly = Refl.hookAllQuiet(closeDelegateCls, "earlyFinishRemoteTransitionOnly",
                SafeHook.before("AppCloseDelegate.earlyFinish.parallel", param -> {
                    prepareDelegateForEarlyRemoteFinish(param.thisObject);
                }));
        if (closeEarly == 0) {
            closeEarly = Refl.hookAll(closeDelegateCls, "finishRemoteAnimation",
                    SafeHook.before("AppCloseDelegate.finishRemoteAnimation.parallel", param -> {
                        prepareDelegateForEarlyRemoteFinish(param.thisObject);
                    }));
        }
        count += closeEarly;

        Class<?> managerCls = Refl.findClass(SHELL_TRANSITION_MANAGER_CLASS, classLoader);
        if (managerCls != null) {
            count += Refl.hookAll(managerCls, "launchOptions",
                    SafeHook.before("ShellTransitionManager.launchOptions.parallel", param -> {
                        if (param.args == null || param.args.length != 3) {
                            return;
                        }
                        Object openingInfo = param.args[0];
                        Object launchInfo = param.args[1];
                        if (openingInfo == null || launchInfo == null) {
                            return;
                        }
                        if (!openingInfo.getClass().getName().endsWith("$RemoteOpeningInfo")) {
                            return;
                        }
                        if (Boolean.TRUE.equals(Refl.get(openingInfo, "isWaitingStartedCallback"))) {
                            return;
                        }
                        Object delegate = Refl.call(openingInfo, "getDelegate");
                        if (delegate != null && !isSameOpeningDelegateTarget(delegate, launchInfo)) {
                            prepareDelegateForEarlyRemoteFinish(delegate);
                        }
                    }));

            count += Refl.hookAll(managerCls, "getLaunchOptions",
                    SafeHook.before("ShellTransitionManager.getLaunchOptions.parallel", param -> {
                        Object self = param.thisObject;
                        if (self == null || param.args == null || param.args.length < 2) {
                            return;
                        }
                        if (Boolean.TRUE.equals(param.args[1])) {
                            return;
                        }
                        Object launchInfo = param.args[0];
                        if (launchInfo == null) {
                            return;
                        }
                        Object remoteOpeningInfo = Refl.get(self, "remoteOpeningInfo");
                        if (remoteOpeningInfo != null
                                && !Boolean.TRUE.equals(Refl.get(remoteOpeningInfo, "isFreeForm"))) {
                            return;
                        }
                        Object remoteClosingInfo = Refl.get(self, "remoteClosingInfo");
                        if (remoteClosingInfo == null
                                || !Boolean.TRUE.equals(
                                        Refl.call(remoteClosingInfo, "getAnimationOngoing"))) {
                            return;
                        }
                        Object delegate = Refl.call(remoteClosingInfo, "getDelegate");
                        if (delegate != null && !isSameClosingDelegateTarget(delegate, launchInfo)) {
                            prepareDelegateForEarlyRemoteFinish(delegate);
                        }
                    }));
        }

        Class<?> remoteHandlerCls = Refl.findClassQuiet(BASE_REMOTE_ACTION_HANDLER_CLASS, classLoader);
        count += Refl.hookAllQuiet(remoteHandlerCls, "handleAppClickedEvent",
                SafeHook.before("BaseRemoteActionHandler.click.parallel", param -> {
                    Object handler = param.thisObject;
                    if (handler == null || param.args == null || param.args.length == 0) {
                        return;
                    }
                    Object player = Refl.get(handler, "player");
                    if (player == null || isPlayerForward(player, true)) {
                        return;
                    }
                    Object event = param.args[0];
                    if (event != null && !isSameRemoteHandlerTarget(handler, event)) {
                        preparePlayerForEarlyRemoteFinish(player);
                    }
                }));

        return count;
    }

    private static int installUpdateInfoHook(ClassLoader classLoader) {
        Class<?> updateInfoCls = Refl.findClass(UPDATE_INFO_CLASS, classLoader);
        if (updateInfoCls == null) {
            return 0;
        }
        int count = 0;
        count += Refl.hookAll(updateInfoCls, "getAlpha",
                SafeHook.after("UpdateInfo.getAlpha.genie", param -> {
                    Frame current = CURRENT_FRAME.get();
                    if ((current != null
                                    && current.primaryUpdateInfo == param.thisObject
                                    && current.using3DContainerRender)
                            || Boolean.TRUE.equals(HIDDEN_UPDATE_INFOS.get(param.thisObject))) {
                        param.setResult(0.0f);
                    }
                }));
        count += Refl.hookAll(updateInfoCls, "asMatrix",
                SafeHook.after("UpdateInfo.asMatrix.genie", param -> {
                    Frame current = CURRENT_FRAME.get();
                    if (current == null
                            || current.primaryUpdateInfo != param.thisObject
                            || current.deformation == null
                            || current.using3DContainerRender) {
                        return;
                    }
                    Object res = param.getResult();
                    if (!(res instanceof Matrix nativeMatrix)
                            || current.crop == null
                            || current.crop.isEmpty()) {
                        return;
                    }
                    float left = current.crop.left;
                    float top = current.crop.top;
                    float width = current.crop.width();
                    float height = current.crop.height();
                    if (width <= 0.0f || height <= 0.0f) {
                        return;
                    }
                    Matrix deformAffine = new Matrix();
                    if (current.deformation.writeAffineMatrix(
                            deformAffine, left, top, width, height)) {
                        Matrix combined = new Matrix(nativeMatrix);
                        combined.preConcat(deformAffine);
                        param.setResult(combined);
                    }
                }));
        return count;
    }

    private static int installContainerDrawHook() {
        try {
            Method dispatchDraw = ViewGroup.class.getDeclaredMethod("dispatchDraw", Canvas.class);
            XposedBridge.hookMethod(
                    dispatchDraw,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Object self = param.thisObject;
                                if (self == null
                                        || param.args == null
                                        || param.args.length == 0
                                        || !(param.args[0] instanceof Canvas canvas)) {
                                    return;
                                }
                                Class<?> cls = self.getClass();
                                if (cls != containerViewClass && cls != containerWidgetViewClass) {
                                    return;
                                }
                                View view = (View) self;
                                if (DRAWING_VIEW.get() == view) {
                                    return;
                                }
                                if (Boolean.TRUE.equals(CLOSING_CONTAINERS.get(view))
                                        && isAnyOpenFolderVisible()) {
                                    DrawPose closingPose = VIEW_POSES.get(view);
                                    if (closingPose == null
                                            || (closingPose.windowAlpha <= 0.02f
                                                    && closingPose.placeholderAlpha <= 0.02f)) {
                                        if (!loggedFolderGhostSuppression) {
                                            loggedFolderGhostSuppression = true;
                                            XLog.i("suppressed closing ghost icon over open folder");
                                        }
                                        param.setResult(null);
                                        return;
                                    }
                                    closingPose.fgAlpha = 0.0f;
                                    closingPose.bgAlpha = 0.0f;
                                }
                                DrawPose pose = VIEW_POSES.get(view);
                                if (pose == null) {
                                    return;
                                }
                                if (System.nanoTime() - pose.time > POSE_NS) {
                                    clearContainerPose(view);
                                    return;
                                }
                                float vw = view.getWidth();
                                float vh = view.getHeight();
                                if (vw <= 0.0f || vh <= 0.0f) {
                                    return;
                                }

                                int save = canvas.save();
                                try {
                                    canvas.concat(pose.matrix);
                                    render3DContainerContents(canvas, view, pose, vw, vh);
                                } finally {
                                    canvas.restoreToCount(save);
                                }
                                // Skip child RenderNode pass; we rendered the full 3D-warped card directly.
                                param.setResult(null);
                            } catch (Throwable t) {
                                XLog.e("ContainerView 3D dispatchDraw failed", t);
                            }
                        }
                    });
            return 1;
        } catch (Throwable t) {
            XLog.e("Failed to hook ViewGroup.dispatchDraw for ContainerView", t);
            return 0;
        }
    }

    private static Bitmap getPlaceholderBitmap() {
        Bitmap bmp = placeholderBitmap;
        if (bmp != null && !bmp.isRecycled()) {
            return bmp;
        }
        synchronized (OneUiGenieTransitionHooks.class) {
            bmp = placeholderBitmap;
            if (bmp == null || bmp.isRecycled()) {
                bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(PLACEHOLDER_COLOR);
                placeholderBitmap = bmp;
            }
            return bmp;
        }
    }

    private static Path ensureRoundClipPath(
            PlayerGenieSession session, float vw, float vh, float r) {
        if (session.lastClipW != vw || session.lastClipH != vh || session.lastClipR != r) {
            session.roundClipPath.rewind();
            session.roundClipPath.addRoundRect(0.0f, 0.0f, vw, vh, r, r, Path.Direction.CW);
            session.lastClipW = vw;
            session.lastClipH = vh;
            session.lastClipR = r;
        }
        return session.roundClipPath;
    }

    private static void render3DContainerContents(
            Canvas canvas, View containerView, DrawPose pose, float vw, float vh) {
        PlayerGenieSession session = pose.session;
        float r = pose.cornerRadius;
        if (!Float.isFinite(r) || r < 0.0f) {
            r = 0.0f;
        }
        float maxR = Math.min(vw, vh) * 0.5f;
        if (r > maxR) {
            r = maxR;
        }

        Bitmap appBmp = pose.appBitmap;
        boolean hasAppBmp = appBmp != null
                && !appBmp.isRecycled()
                && (canvas.isHardwareAccelerated()
                        || appBmp.getConfig() != Bitmap.Config.HARDWARE);
        Bitmap placeholderBmp = pose.placeholderBitmap;
        boolean hasPlaceholder = placeholderBmp != null
                && !placeholderBmp.isRecycled()
                && pose.placeholderAlpha > 0.004f;
        boolean appFullyOpaque = hasAppBmp && pose.bitmapOpaque && pose.windowAlpha >= 0.996f;
        boolean placeholderFullyOpaque = hasPlaceholder && pose.placeholderAlpha >= 0.996f;
        boolean windowFullyOpaque = appFullyOpaque || placeholderFullyOpaque;

        // Layers 1 & 2: Icon Backing + Icon Foreground rendered beneath the app window.
        // Share a single perspective rounded-rect clip pass across non-ColorDrawable backing
        // and icon foreground to cut Skia perspective clip-mask work in half.
        if (!windowFullyOpaque) {
            Drawable bgDrawable = (pose.bgView != null && pose.bgAlpha > 0.004f)
                    ? pose.bgView.getBackground()
                    : null;
            boolean bgIsColor = (bgDrawable instanceof ColorDrawable);
            if (bgIsColor) {
                int baseColor = ((ColorDrawable) bgDrawable).getColor();
                int baseAlpha = (baseColor >>> 24) & 0xFF;
                int finalAlpha = Math.min(
                        255, Math.max(0, Math.round(baseAlpha * pose.bgAlpha)));
                if (finalAlpha > 0) {
                    session.solidBgPaint.setColor(
                            (baseColor & 0x00FFFFFF) | (finalAlpha << 24));
                    canvas.drawRoundRect(0.0f, 0.0f, vw, vh, r, r, session.solidBgPaint);
                }
            }
            boolean drawCustomBg = (bgDrawable != null && !bgIsColor);
            View fgView = pose.fgView;
            Drawable fgDrawable = null;
            int fgW = 0;
            int fgH = 0;
            if (fgView != null && pose.fgAlpha > 0.004f) {
                fgDrawable = fgView.getBackground();
                fgW = fgView.getWidth();
                fgH = fgView.getHeight();
            }
            boolean drawFg = (fgDrawable != null && fgW > 0 && fgH > 0);
            if (drawCustomBg || drawFg) {
                int iconSave = canvas.save();
                if (r > 0.5f) {
                    canvas.clipPath(ensureRoundClipPath(session, vw, vh, r));
                }
                if (drawCustomBg) {
                    bgDrawable.setBounds(0, 0, Math.round(vw), Math.round(vh));
                    int prevAlpha = bgDrawable.getAlpha();
                    bgDrawable.setAlpha(
                            Math.min(255, Math.max(0, Math.round(pose.bgAlpha * 255.0f))));
                    bgDrawable.draw(canvas);
                    bgDrawable.setAlpha(prevAlpha);
                }
                if (drawFg) {
                    canvas.translate(
                            fgView.getLeft() + fgView.getTranslationX(),
                            fgView.getTop() + fgView.getTranslationY());
                    canvas.scale(
                            fgView.getScaleX(),
                            fgView.getScaleY(),
                            fgView.getPivotX(),
                            fgView.getPivotY());
                    fgDrawable.setBounds(0, 0, fgW, fgH);
                    int prevFgAlpha = fgDrawable.getAlpha();
                    fgDrawable.setAlpha(
                            Math.min(255, Math.max(0, Math.round(pose.fgAlpha * 255.0f))));
                    fgDrawable.draw(canvas);
                    fgDrawable.setAlpha(prevFgAlpha);
                }
                canvas.restoreToCount(iconSave);
            }
        }

        // Layer 3A: Solid dark-gray/black Placeholder Bitmap while real app capture is unavailable
        // or while smoothly cross-fading into the newly captured real app content.
        if (hasPlaceholder && !appFullyOpaque) {
            if (session.placeholderShaderBoundBitmap != placeholderBmp
                    || session.placeholderShader == null) {
                session.placeholderShader = new BitmapShader(
                        placeholderBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                session.placeholderShaderBoundBitmap = placeholderBmp;
            }
            session.srcRectF.set(
                    0.0f, 0.0f, placeholderBmp.getWidth(), placeholderBmp.getHeight());
            session.dstRectF.set(0.0f, 0.0f, vw, vh);
            session.shaderMatrix.setRectToRect(
                    session.srcRectF, session.dstRectF, Matrix.ScaleToFit.FILL);
            session.placeholderShader.setLocalMatrix(session.shaderMatrix);
            session.placeholderPaint.setShader(session.placeholderShader);
            session.placeholderPaint.setAlpha(
                    Math.min(255, Math.max(0, Math.round(pose.placeholderAlpha * 255.0f))));
            canvas.drawRoundRect(0.0f, 0.0f, vw, vh, r, r, session.placeholderPaint);
        }

        // Layer 3B: Live App Window Bitmap on TOP with perspective-correct hardware-AA BitmapShader
        if (hasAppBmp && pose.windowAlpha > 0.004f) {
            if (session.shaderBoundBitmap != appBmp || session.bitmapShader == null) {
                session.bitmapShader = new BitmapShader(
                        appBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                session.shaderBoundBitmap = appBmp;
            }
            Rect crop = pose.cropRect;
            float srcL = 0.0f;
            float srcT = 0.0f;
            float srcR = appBmp.getWidth();
            float srcB = appBmp.getHeight();
            if (crop != null && !crop.isEmpty()) {
                srcL = clamp(crop.left * session.bitmapScaleX, 0.0f, srcR - 1.0f);
                srcT = clamp(crop.top * session.bitmapScaleY, 0.0f, srcB - 1.0f);
                srcR = clamp(
                        crop.right * session.bitmapScaleX, srcL + 1.0f, (float) appBmp.getWidth());
                srcB = clamp(
                        crop.bottom * session.bitmapScaleY,
                        srcT + 1.0f,
                        (float) appBmp.getHeight());
            }
            session.srcRectF.set(srcL, srcT, srcR, srcB);
            session.dstRectF.set(0.0f, 0.0f, vw, vh);
            session.shaderMatrix.setRectToRect(
                    session.srcRectF, session.dstRectF, Matrix.ScaleToFit.FILL);
            session.bitmapShader.setLocalMatrix(session.shaderMatrix);
            session.bitmapPaint.setShader(session.bitmapShader);
            session.bitmapPaint.setAlpha(
                    Math.min(255, Math.max(0, Math.round(pose.windowAlpha * 255.0f))));
            canvas.drawRoundRect(0.0f, 0.0f, vw, vh, r, r, session.bitmapPaint);
        }
    }

    private static int installSpeedHooks(ClassLoader classLoader) {
        int count = 0;

        // 1. Replace ValueBaseCalculator's stock 650ms cubic-bezier timeline with CPI's
        // exact analytical spring curve on both App Open and Button/Back Close.
        count += Refl.hookAll(classLoader, VALUE_BASE_CALCULATOR_CLASS, "calculateXYCropScale",
                SafeHook.before("ValueBaseCalculator.calculateXYCropScale.genieSpring", param -> {
                    applyCpiSpringToValueCalculator(param.thisObject);
                }));

        // 2. Hook RectFSpringAnim.<init>(SpringConfig) for gesture swipe-to-home close.
        count += Refl.hookAll(classLoader, SPRING_ANIM_PLAYER_CLASS, "play",
                SafeHook.before("SpringAnimPlayer.play.genieSpeed", param -> {
                    IN_ELIGIBLE_SPRING_PLAY.remove();
                    if (param.thisObject == null) {
                        return;
                    }
                    boolean isWidget = Boolean.TRUE.equals(Refl.get(param.thisObject, "isWidget"));
                    if (!isWidget) {
                        IN_ELIGIBLE_SPRING_PLAY.set(Boolean.TRUE);
                    }
                }));

        count += Refl.hookAll(classLoader, SPRING_ANIM_PLAYER_CLASS, "play",
                SafeHook.after("SpringAnimPlayer.play.genieSpeedCleanup",
                        param -> IN_ELIGIBLE_SPRING_PLAY.remove()));

        count += Refl.hookConstructors(classLoader, RECT_F_SPRING_ANIM_CLASS,
                SafeHook.before("RectFSpringAnim.<init>.genieSpeed", param -> {
                    if (!Boolean.TRUE.equals(IN_ELIGIBLE_SPRING_PLAY.get())) {
                        return;
                    }
                    if (param.args == null || param.args.length == 0 || param.args[0] == null) {
                        return;
                    }
                    if (!ModulePrefs.isModuleEnabled() || !ValueAnimator.areAnimatorsEnabled()) {
                        return;
                    }
                    Object springConfig = param.args[0];
                    Ba31kConfig ba31k = loadBa31kConfig();
                    GenieConfig genie = loadGenieConfig();

                    if (ba31k != null) {
                        if (!ba31k.closing) {
                            return;
                        }
                        linearizeSpringScaleInterpolator(springConfig);
                        tuneBa31kSpringConfig(springConfig, ba31k.closeSpeed, ba31k.bounce);
                    } else if (genie.enabled && genie.closing) {
                        linearizeSpringScaleInterpolator(springConfig);
                        tuneCpiGenieSpringConfig(springConfig, genie.closeResponse);
                    }
                }));

        return count;
    }

    private static void applyCpiSpringToValueCalculator(Object calc) {
        if (calc == null
                || !ModulePrefs.isModuleEnabled()
                || !ValueAnimator.areAnimatorsEnabled()) {
            return;
        }
        String calcName = calc.getClass().getName();
        if (calcName.contains("Widget") || calcName.contains("Task")) {
            return;
        }
        Object input = Refl.call(calc, "getInput");
        boolean opening = (input == null) || getBool(input, "isForward", true);
        boolean isRecents = (input != null) && getBoolQuiet(input, "isRecents", false);
        if (isRecents) {
            return;
        }

        Ba31kConfig ba31k = loadBa31kConfig();
        GenieConfig genie = loadGenieConfig();
        CpiSpringInterpolator springInterp;
        double speed;
        if (ba31k != null) {
            if (!(opening ? ba31k.opening : ba31k.closing)) {
                return;
            }
            speed = ba31k.speed(opening);
            double response = (opening ? 0.340 : 0.360)
                    / Math.sqrt(ba31k.stiffness)
                    / speed;
            springInterp = CpiSpringInterpolator.forCpiGenie(response);
        } else if (genie.enabled) {
            if (!(opening ? genie.opening : genie.closing)) {
                return;
            }
            double response = opening
                    ? (genie.openResponse * (0.340 / 0.240))
                    : (genie.closeResponse * (0.360 / 0.336));
            speed = opening
                    ? (0.240 / genie.openResponse)
                    : (0.336 / genie.closeResponse);
            springInterp = CpiSpringInterpolator.forCpiGenie(response);
        } else {
            return;
        }

        long springDurationMs = springInterp.getDurationMs();
        if (!Refl.set(calc, "positionDuration", springDurationMs)) {
            Refl.call(calc, "setPositionDuration", springDurationMs);
        }
        if (!Refl.set(calc, "positionInterpolator", springInterp)) {
            Refl.call(calc, "setPositionInterpolator", springInterp);
        }

        if (Double.isFinite(speed) && speed > 0.0 && Math.abs(speed - 1.0) > 1e-3) {
            Object alphaDurObj = Refl.get(calc, "windowAlphaDuration");
            if (alphaDurObj == null) {
                alphaDurObj = Refl.call(calc, "getWindowAlphaDuration");
            }
            if (alphaDurObj instanceof Number alphaNum) {
                long alphaDur = alphaNum.longValue();
                if (alphaDur > 0L) {
                    long scaledAlphaDur = Math.max(45L, Math.round(alphaDur / speed));
                    if (!Refl.set(calc, "windowAlphaDuration", scaledAlphaDur)) {
                        Refl.call(calc, "setWindowAlphaDuration", scaledAlphaDur);
                    }
                }
            }
        }
    }

    private static void linearizeSpringScaleInterpolator(Object springConfig) {
        // Remove One UI 9's (0.22, 0.25, 0.0, 1.0) height-warping cubic bezier on
        // currentScaleProgress so currentRect.height() follows the pure spring curve.
        Refl.call(springConfig, "setScaleInterpolatorX1", 0.0f);
        Refl.call(springConfig, "setScaleInterpolatorY1", 0.0f);
        Refl.call(springConfig, "setScaleInterpolatorX2", 1.0f);
        Refl.call(springConfig, "setScaleInterpolatorY2", 1.0f);
    }

    private static void tuneBa31kSpringConfig(
            Object springConfig, double speed, double bounce) {
        if (!Double.isFinite(speed) || speed <= 0.0) {
            return;
        }
        float speedSq = (float) (speed * speed);
        scaleFloatProp(springConfig, "getStiffnessX", "setStiffnessX", speedSq, 10.0f);
        scaleFloatProp(springConfig, "getStiffnessY", "setStiffnessY", speedSq, 10.0f);
        scaleFloatProp(springConfig, "getRectStiffness", "setRectStiffness", speedSq, 10.0f);

        float dampScale = (float) (1.0 - 0.13 * bounce);
        scaleFloatProp(springConfig, "getDampingX", "setDampingX", dampScale, 0.76f);
        scaleFloatProp(springConfig, "getDampingY", "setDampingY", dampScale, 0.76f);
        scaleFloatProp(springConfig, "getRectDamping", "setRectDamping", dampScale, 0.76f);
    }

    private static void tuneCpiGenieSpringConfig(Object springConfig, double closeResponse) {
        if (!Double.isFinite(closeResponse) || closeResponse <= 0.0) {
            return;
        }
        double frequency = (2.0 * Math.PI) / closeResponse;
        float rectStiffness = (float) (frequency * frequency);
        Refl.call(springConfig, "setRectStiffness", Math.max(50.0f, rectStiffness));
        Refl.call(springConfig, "setRectDamping", 1.0f);

        double speedRatio = 0.336 / closeResponse;
        float speedSq = (float) (speedRatio * speedRatio);
        if (Math.abs(speedSq - 1.0f) > 1e-3f) {
            scaleFloatProp(springConfig, "getStiffnessX", "setStiffnessX", speedSq, 10.0f);
            scaleFloatProp(springConfig, "getStiffnessY", "setStiffnessY", speedSq, 10.0f);
        }
    }

    private static void scaleFloatProp(
            Object target, String getter, String setter, float factor, float minVal) {
        float cur = getFloat(target, getter, Float.NaN);
        if (Float.isFinite(cur) && cur > 0.0f) {
            Refl.call(target, setter, Math.max(minVal, cur * factor));
        }
    }

    private static int installBackdropHook(ClassLoader classLoader) {
        capturedBlurViewClass = Refl.findClassQuiet(CAPTURED_BLUR_VIEW_CLASS, classLoader);
        Class<?> blurCls = Refl.findClassQuiet(BLUR_ANIMATOR_CLASS, classLoader);
        int blurHooks = 0;
        if (blurCls != null) {
            blurHooks = Refl.hookAllQuiet(blurCls, "optimizeBlurRadius",
                    SafeHook.after("BlurAnimator.optimizeBlurRadius.ba31k", param -> {
                        BackdropFrame current = backdropFrame;
                        if (current == null || !ModulePrefs.isModuleEnabled()) {
                            return;
                        }
                        long age = System.nanoTime() - current.time;
                        if (age < 0L || age > BACKDROP_VALID_NS) {
                            return;
                        }
                        Ba31kConfig ba31k = loadBa31kConfig();
                        if (ba31k == null || !ba31k.backdrop) {
                            return;
                        }
                        Object res = param.getResult();
                        if (!(res instanceof Integer nativeRadius) || nativeRadius <= 0) {
                            return;
                        }
                        int maxRadius = (param.args != null
                                && param.args.length > 1
                                && param.args[1] instanceof Integer maxR
                                && maxR > 0)
                                ? maxR
                                : nativeRadius;
                        int shaped = (int) (Math.min(nativeRadius, maxRadius) * current.amount);
                        param.setResult(Integer.valueOf(Math.max(0, shaped)));
                    }));
        }
        nativeBlurAnimatorPresent = blurHooks > 0;
        if (!nativeBlurAnimatorPresent) {
            Class<?> capturedMgrCls = Refl.findClassQuiet(CAPTURED_BLUR_MANAGER_CLASS, classLoader);
            if (capturedMgrCls != null) {
                blurHooks += Refl.hookAllQuiet(capturedMgrCls, "d",
                        SafeHook.after("CapturedBlurManager.d", param -> {
                            if (param.thisObject != null
                                    && param.args != null
                                    && param.args.length > 0
                                    && param.args[0] != null) {
                                Object vm = Refl.getQuiet(param.thisObject, "e");
                                if (vm != null) {
                                    bindCapturedBlurVm(vm, param.args[0].hashCode());
                                }
                            }
                        }));
            }
            blurHooks += Refl.hookAllQuiet(android.app.Activity.class, "onWindowFocusChanged",
                    SafeHook.after("Activity.onWindowFocusChanged.blurSafety", param -> {
                        if (param.args != null
                                && param.args.length > 0
                                && Boolean.TRUE.equals(param.args[0])
                                && weOwnCapturedBlur
                                && lastTransitionWasOpening) {
                            MAIN_HANDLER.removeCallbacks(FOCUS_CLEAR_WATCHDOG);
                            MAIN_HANDLER.postDelayed(FOCUS_CLEAR_WATCHDOG, 250L);
                        }
                    }));
        }
        return blurHooks;
    }

    private static void onBeforePlayerApply(Object player, float rawProgress) {
        if (player == null
                || !ModulePrefs.isModuleEnabled()
                || !ValueAnimator.areAnimatorsEnabled()) {
            clearPlayerPoseAndState(player);
            return;
        }
        PlayerGenieSession existingSession = SESSIONS.get(player);
        // Allow moving() ONLY when it caught an already-active 3D open/close transition mid-flight
        // (e.g. quick nav-bar swipe before open finishes). Fresh swipes from a settled app
        // (Recent Apps / QuickSwitch / Overview) have caughtActiveTransition == false and stay native 2D.
        boolean movingCaught3D = Boolean.TRUE.equals(IN_MOVING.get())
                && existingSession != null
                && existingSession.caughtActiveTransition;
        if ((rawProgress < 0.0f || Boolean.TRUE.equals(IN_MOVING.get())) && !movingCaught3D) {
            clearPlayerPoseAndState(player);
            return;
        }
        GenieConfig genie = loadGenieConfig();
        Ba31kConfig ba31k = loadBa31kConfig();
        if (existingSession != null && existingSession.isTaskLaunch) {
            clearPlayerPoseAndState(player);
            return;
        }
        boolean keepCapturedAfterRemoteFinish = existingSession != null
                && existingSession.remoteFinishedWhileClosing
                && hasValidBitmap(existingSession);
        if (!genie.enabled && ba31k == null && !keepCapturedAfterRemoteFinish) {
            clearPlayerPoseAndState(player);
            return;
        }

        boolean isMultiTargets = Boolean.TRUE.equals(Refl.get(player, "isMultiTargets"));
        boolean isWidget = Boolean.TRUE.equals(Refl.get(player, "isWidget"));
        Object input = Refl.get(player, "inputData");
        Object output = Refl.get(player, "outputData");
        if (isMultiTargets || output == null) {
            clearPlayerPoseAndState(player);
            return;
        }

        boolean opening = (input != null)
                ? getBool(input, "isForward", true)
                : Boolean.TRUE.equals(Refl.get(player, "isForward"));
        boolean isRecents = ((input != null) && getBoolQuiet(input, "isRecents", false))
                || isRecentsTargetPlayer(player);
        if (isRecents) {
            clearPlayerPoseAndState(player);
            return;
        }
        boolean parallelClosingFallback = !opening && !isWidget && keepCapturedAfterRemoteFinish;
        boolean allowed = (ba31k != null)
                ? (!isWidget && (opening ? ba31k.opening : ba31k.closing))
                : (genie.enabled && (opening ? genie.opening : genie.closing));
        if (!allowed && !parallelClosingFallback) {
            clearPlayerPoseAndState(player);
            return;
        }

        float rotation = getFloat(output, "getRotation", 0.0f);
        boolean isFixedOrientation = Boolean.TRUE.equals(Refl.get(player, "isFixedOrientation"));
        if (rotation != 0.0f || isFixedOrientation) {
            clearPlayerPoseAndState(player);
            return;
        }

        int[] screenSize = (int[]) Refl.get(player, "screenSize");
        if (screenSize == null
                || screenSize.length < 2
                || screenSize[0] <= 0
                || screenSize[1] <= 0
                || screenSize[0] >= screenSize[1]) {
            clearPlayerPoseAndState(player);
            return;
        }
        int boundsW = screenSize[0];
        int boundsH = screenSize[1];

        RectF rawRect = (RectF) Refl.call(output, "getCurrentRectF");
        if (rawRect == null || rawRect.isEmpty()) {
            clearPlayerPoseAndState(player);
            return;
        }
        PlayerGenieSession session = getOrCreateSession(player);
        RectF rect = session.reusableRect;
        rect.set(rawRect);
        RectF fullRect = session.reusableFullRect;
        fullRect.set(0.0f, 0.0f, boundsW, boundsH);
        RectF iconRect = resolveIconRect(
                player, input, opening, boundsW, boundsH, isWidget, session.reusableIconRect);

        // 1. Curved Trajectory (CPI Genie mode) — never fight live finger tracking during caught moving()
        if (allowed
                && !movingCaught3D
                && ba31k == null
                && genie.enabled
                && genie.trajectory
                && !isWidget
                && iconRect != null
                && !iconRect.isEmpty()
                && fullRect.height() > iconRect.height()) {
            float trajProgress =
                    (rect.height() - iconRect.height()) / (fullRect.height() - iconRect.height());
            AppGenieTrajectory.Position sample =
                    session.trajectory.sample(trajProgress, opening);
            if (sample != null) {
                float targetX =
                        iconRect.centerX() + (fullRect.centerX() - iconRect.centerX()) * sample.x;
                float targetY =
                        iconRect.centerY() + (fullRect.centerY() - iconRect.centerY()) * sample.y;
                float dx = (targetX - rect.centerX()) * sample.blend;
                float dy = (targetY - rect.centerY()) * sample.blend;
                rect.offset(dx, dy);
                Refl.call(output, "setCurrentRectF", new RectF(rect));
                Refl.call(output, "setX", rect.left);
                Refl.call(output, "setY", rect.top);
            }
        }

        // 2. Normalized CPI Genie Coordinates
        boolean hasSource = (iconRect != null && !iconRect.isEmpty());
        float rawAnchor = (hasSource && iconRect.height() > 0.0f)
                ? (iconRect.height() / (float) boundsH)
                : Float.NaN;
        float maxAnchor = isWidget ? 0.65f : 0.30f;
        float anchor = (!Float.isNaN(rawAnchor) && rawAnchor >= 0.015f && rawAnchor <= maxAnchor)
                ? rawAnchor
                : 0.065f;
        float ratio = rect.height() / (float) boundsH;
        float progress = clamp((ratio - anchor) / (1.0f - anchor), 0.0f, 1.0f);
        float remaining = Math.max(1.0f - ratio, 0.2f);

        float srcX = hasSource ? iconRect.centerX() : rect.centerX();
        float srcY = hasSource ? iconRect.centerY() : rect.centerY();
        float denomScale = hasSource ? 1.0f : remaining;
        float fromX = 2.0f * (srcX - boundsW * 0.5f) / (boundsW * denomScale);
        float fromY = 2.0f * (srcY - boundsH * 0.5f) / (boundsH * denomScale);
        if (!Float.isFinite(ratio) || !Float.isFinite(fromX) || !Float.isFinite(fromY)) {
            clearPlayerPoseAndState(player);
            return;
        }

        float iconWidthF = (hasSource && iconRect.width() > 0.0f
                ? iconRect.width()
                : (anchor * boundsH)) / (float) boundsW;
        boolean springActive = false;
        Object springObj = Refl.get(player, "springAnimPlayer");
        if (springObj != null) {
            springActive = !Boolean.TRUE.equals(Refl.get(springObj, "isPaused"))
                    && !Boolean.TRUE.equals(Refl.get(springObj, "isCanceled"));
        }
        boolean swipe = !opening && (session.swipe || springActive);
        long time = System.nanoTime();

        boolean backdropEnabled = allowed && !isWidget && isTopPlayerOnStack(player)
                && ((ba31k != null && ba31k.backdrop)
                        || (ba31k == null && genie.enabled && ModulePrefs.getBoolean(
                                ModulePrefs.KEY_BA31K_APP_BLUR,
                                ModulePrefs.DEF_BA31K_APP_BLUR)));
        double backdropAmount = 0.0;
        if (backdropEnabled) {
            backdropAmount = Ba31kGenieMotion.backdrop(progress, opening);
            backdropFrame = new BackdropFrame(backdropAmount, time);
        }

        // 3. Droplet Corner Radius — let MovingCalculator's diffReducer own radius while caught-dragging
        float droplet = 0.0f;
        if (allowed && !movingCaught3D) {
            if (ba31k != null) {
                droplet = Ba31kGenieMotion.droplet(progress, opening, ba31k.droplet);
            } else if (genie.droplet && !isWidget) {
                droplet = computeGenieDroplet(session, progress, opening, time, genie);
            }
            if (opening && progress > 0.72f) {
                float u = clamp((progress - 0.72f) / 0.22f, 0.0f, 1.0f);
                float cornerTaper = 1.0f - (u * u * (3.0f - 2.0f * u));
                droplet *= cornerTaper;
            }
        }

        double activeStrength = allowed ? ((ba31k != null) ? ba31k.strength : genie.strength) : 0.0;
        if (activeStrength == 0.0 && droplet == 0.0f && !parallelClosingFallback) {
            clearPlayerPoseAndState(player);
            return;
        }

        Rect crop = (Rect) Refl.call(output, "getCropRect");
        float currentRadius = getFloat(output, "getRadius", 0.0f);
        if (droplet > 0.0f && crop != null && !crop.isEmpty()) {
            float limit = Math.min(crop.width(), crop.height()) * 0.5f;
            if (Float.isFinite(currentRadius) && currentRadius >= 0.0f && currentRadius < limit) {
                currentRadius = currentRadius + (limit - currentRadius) * droplet;
                Refl.call(output, "setRadius", currentRadius);
            }
        }

        // 4. Coupled Row-Spring Window Deformation
        double minimized = 1.0 - (double) progress;
        double iconWidth = (double) iconWidthF;
        double iconLeft = ((double) fromX + 1.0 - iconWidth) * 0.5;
        float rowF = (ba31k == null && !opening && !hasSource)
                ? (fromY + 0.24f * Math.max(1.0f - Math.abs(fromY), 0.0f))
                : fromY;
        double row = (double) rowF;

        double fullEdge = minimized / 0.13;
        double iconEdge = (1.0 - minimized) / (swipe ? 0.24 : 0.13);
        double edge = clamp(Math.min(fullEdge, iconEdge), 0.0, 1.0);
        double intensity = genie.strength
                * edge
                * edge
                * (3.0 - 2.0 * edge)
                * (isWidget ? 0.55 : 1.0);

        AppWindowDeformation pose = null;
        AppWindowDeformation visible = null;
        if (movingCaught3D) {
            // Smoothly relax the caught 3D perspective toward flat identity while tracking the
            // user's finger 1:1 (eliminates spring direction flip-flop & tremor), and keep both
            // motion springs aligned to live minimized position for a zero-whip handoff on release.
            double dtSec = (session.lastCaughtMoveNs > 0L)
                    ? clamp((time - session.lastCaughtMoveNs) * 1e-9, 0.0, 0.05)
                    : FramePacingPolicy.getNominalFrameDtSec();
            session.lastCaughtMoveNs = time;
            float remain = (float) Math.exp(-dtSec / 0.024);
            pose = AppWindowDeformation.lerpToIdentity(session.lastDeformation, remain);
            session.genieMotion.syncToPosition(minimized, time);
            session.ba31kMotion.syncToPosition(minimized, time);
        } else if (allowed && activeStrength != 0.0) {
            double nominalDt = FramePacingPolicy.getNominalFrameDtSec();
            if (ba31k != null) {
                double response = (opening ? 0.240 : 0.336)
                        / Math.sqrt(ba31k.stiffness)
                        / ba31k.speed(opening);
                double damping = ba31k.damping + (swipe ? 0.10 : 0.0);
                pose = session.ba31kMotion.sample(
                        1.0 - minimized,
                        iconLeft,
                        iconWidth,
                        row,
                        ba31k.strength,
                        response,
                        damping,
                        ba31k.initialVelocity,
                        opening,
                        time,
                        nominalDt);
            } else {
                AppWindowDeformation candidate = session.genieMotion.update(
                        minimized,
                        iconLeft,
                        iconWidth,
                        row,
                        intensity,
                        opening,
                        genie.openResponse,
                        genie.closeResponse,
                        swipe ? 1.1 : 1.0,
                        time,
                        nominalDt);
                if (candidate != null && candidate.isVisible(rect.width(), rect.height())) {
                    visible = candidate;
                }
            }
        }

        float nativeAlpha = getFloat(output, "getWindowAlpha", 1.0f);
        float bgAlpha = getFloat(output, "getBgAlpha", 1.0f);
        float fgAlpha = getFloat(output, "getFgAlpha", 0.0f);

        AppWindowDeformation deformation = (pose != null) ? pose : visible;
        boolean handoffToLiveLeash = opening && !movingCaught3D && progress >= 0.985f;
        boolean settledAtIcon = !opening && progress <= 0.005f && nativeAlpha <= 0.01f;
        if (!nativeBlurAnimatorPresent) {
            if (!backdropEnabled) {
                clearOneUi7BackdropBlur();
            } else if (!opening && settledAtIcon) {
                lastTransitionWasOpening = false;
                clearOneUi7BackdropBlur();
            } else {
                float p = clamp(progress, 0.0f, 1.0f);
                double monoBlur = p * p * (3.0f - 2.0f * p);
                updateOneUi7BackdropBlur(player, monoBlur, opening);
            }
        }
        if (handoffToLiveLeash) {
            // Seamlessly hand back to the live interactive SurfaceControl leash on the final
            // frames of app launch when 3D deformation has settled back to full-screen identity.
            deformation = null;
        } else if (deformation == null
                && !settledAtIcon
                && (movingCaught3D
                        || (session.using3DActive && progress < 0.985f)
                        || (!opening
                                && session.remoteFinishedWhileClosing
                                && hasValidBitmap(session)))) {
            // Keep ContainerView continuously rendering across mid-flight reversal crossing frames
            // and after earlyFinishRemoteTransitionOnly() detaches the closing app's WMShell leash
            // so the closing app finishes smoothly in parallel while another app launches.
            deformation = AppWindowDeformation.IDENTITY;
        }
        session.lastDeformation = deformation;

        if (allowed && ba31k != null && deformation != null && minimized > 0.20) {
            fgAlpha = GenieIconProjection.SharedProjection.computeIconAlpha(
                    1.0 - minimized, nativeAlpha, fgAlpha);
        }
        boolean suppressFolderGhost = !opening && isAnyOpenFolderVisible();
        session.suppressFolderGhost = suppressFolderGhost;
        if (suppressFolderGhost) {
            fgAlpha = 0.0f;
            bgAlpha = 0.0f;
        }

        Rect safeCrop = session.reusableCrop;
        if (crop != null) {
            safeCrop.set(crop);
        } else {
            safeCrop.set(0, 0, boundsW, boundsH);
        }

        // 5. Stage 3D Projective Rendering on ContainerView (before topWindowUpdater runs)
        if (session.lastOpeningKnown && session.lastOpening != opening) {
            session.resetPhaseState();
            if (hasValidBitmap(session)) {
                session.markRefreshCapture();
            }
        }
        session.lastOpeningKnown = true;
        session.lastOpening = opening;

        boolean using3DContainer = false;
        DrawPose stagedPose = null;
        View containerView = (!isWidget && !isMultiTargets)
                ? asView(Refl.call(player, "getContainerView"))
                : null;
        if (containerView != null) {
            if (!opening) {
                CLOSING_CONTAINERS.put(containerView, Boolean.TRUE);
            } else {
                CLOSING_CONTAINERS.remove(containerView);
            }
        }

        if (deformation != null
                && containerView != null
                && containerView.isAttachedToWindow()) {
            if (!movingCaught3D || !hasValidBitmap(session)) {
                ensureAppWindowCaptured(
                        player,
                        session,
                        containerView,
                        opening,
                        progress,
                        nativeAlpha,
                        boundsW,
                        boundsH,
                        time);
            }
            Bitmap appBmp = session.appBitmap;
            boolean hasCapturedBmp = (appBmp != null && !appBmp.isRecycled());
            boolean hasUsableBmp = opening
                    ? (hasCapturedBmp && session.bitmapQuality >= CONTENT_UNIFORM)
                    : hasCapturedBmp;

            float targetW = getFloat(output, "getBgWidth", containerView.getWidth());
            float targetH = getFloat(output, "getBgHeight", containerView.getHeight());
            if (targetW <= 0.0f) {
                targetW = boundsW;
            }
            if (targetH <= 0.0f) {
                targetH = boundsH;
            }

            // Always stay in the complete 3D Genie container (never drop to 2D Live-Leash fallback).
            // When the real app Bitmap is unavailable or capture fails, render a solid dark-gray/black
            // placeholder Bitmap inside the 3D container and smoothly cross-fade once real content arrives.
            Matrix poseMatrix = session.reusableMatrix;
            if (deformation.writeProjectiveMatrix(
                    poseMatrix, 0.0f, 0.0f, targetW, targetH, SCRATCH_16.get())) {
                float scale = getFloat(output, "getScale", 1.0f);
                float containerScale = getFloat(output, "getContainerScale", 1.0f);
                float viewRadius = (containerScale > 1e-4f)
                        ? ((scale / containerScale) * currentRadius)
                        : currentRadius;
                View bgView = asView(Refl.call(containerView, "getBackgroundView"));
                View fgView = asView(Refl.call(containerView, "getForegroundView"));
                Bitmap stagedPlaceholderBmp = null;
                float stagedPlaceholderAlpha = 0.0f;
                float stagedWinAlpha;

                if (!hasUsableBmp) {
                    stagedWinAlpha = 0.0f;
                    if (nativeAlpha > 0.004f) {
                        stagedPlaceholderBmp = getPlaceholderBitmap();
                        stagedPlaceholderAlpha = nativeAlpha;
                        session.placeholderShown = true;
                    }
                } else if (session.lateBitmapReveal) {
                    float revealT = clamp(
                            (time - session.bitmapFirstReadyNs) / (float) CONTENT_CROSSFADE_NS,
                            0.0f,
                            1.0f);
                    float smoothReveal = revealT * revealT * (3.0f - (2.0f * revealT));
                    stagedWinAlpha = nativeAlpha * smoothReveal;
                    if (revealT >= 0.999f) {
                        session.lateBitmapReveal = false;
                        stagedPlaceholderAlpha = 0.0f;
                    } else {
                        // Exact Porter-Duff SRC_OVER underlay alpha so placeholder + real content
                        // maintain exact combined opacity == nativeAlpha with zero wallpaper bleed.
                        float denom = 1.0f - stagedWinAlpha;
                        stagedPlaceholderAlpha = (denom > 1e-4f)
                                ? clamp((nativeAlpha - stagedWinAlpha) / denom, 0.0f, 1.0f)
                                : 0.0f;
                        if (stagedPlaceholderAlpha > 0.004f) {
                            stagedPlaceholderBmp = getPlaceholderBitmap();
                        }
                    }
                } else {
                    stagedWinAlpha = nativeAlpha;
                }

                stagedPose = session.reusablePose;
                stagedPose.update(
                        time,
                        bgView,
                        fgView,
                        hasUsableBmp ? appBmp : null,
                        stagedPlaceholderBmp,
                        hasUsableBmp && session.bitmapOpaque,
                        opening,
                        progress,
                        targetW,
                        targetH,
                        stagedPlaceholderAlpha,
                        stagedWinAlpha,
                        bgAlpha,
                        fgAlpha,
                        viewRadius);
                View prevBound = (session.boundPoseContainer != null)
                        ? session.boundPoseContainer.get()
                        : null;
                if (prevBound != containerView) {
                    if (prevBound != null) {
                        clearContainerPose(prevBound);
                    }
                    VIEW_POSES.put(containerView, stagedPose);
                    session.boundPoseContainer = new WeakReference<>(containerView);
                }
                View prevClipDisabled = (session.clipDisabledContainer != null)
                        ? session.clipDisabledContainer.get()
                        : null;
                if (prevClipDisabled != containerView
                        || containerView.getClipToOutline()
                        || (bgView != null && bgView.getClipToOutline())) {
                    disableContainerOutlineClipping(containerView, bgView);
                    session.clipDisabledContainer = new WeakReference<>(containerView);
                }
                containerView.invalidate();
                using3DContainer = true;
            }
        }

        session.using3DActive = using3DContainer;
        if (!using3DContainer) {
            clearPlayerContainerPose(player);
            session.boundPoseContainer = null;
            session.clipDisabledContainer = null;
            if (!isWidget && nativeAlpha >= 0.98f && fgAlpha <= 0.02f) {
                Refl.call(output, "setBgAlpha", 0.0f);
            }
        }

        Frame frame = session.reusableFrame;
        frame.set(
                player,
                session,
                safeCrop,
                rect,
                minimized,
                progress,
                opening,
                isWidget,
                time,
                ba31k,
                nativeAlpha,
                bgAlpha,
                fgAlpha,
                deformation,
                using3DContainer,
                stagedPose);
        CURRENT_FRAME.set(frame);

        if (deformation != null) {
            long frameCount = (opening ? OPEN_FRAMES : CLOSE_FRAMES).incrementAndGet();
            if (frameCount == 1L) {
                XLog.i("OneUiGenieTransitionHooks active: engine="
                        + (ba31k != null ? "ba31k" : "cpi-0.3.20")
                        + " opening="
                        + opening
                        + " 3dContainer="
                        + using3DContainer);
            }
        }
    }

    private static void onAfterApplyBackground(Object player) {
        Frame current = CURRENT_FRAME.get();
        if (current == null || current.player != player) {
            return;
        }
        Object container = Refl.call(player, "getContainerView");
        View containerView = asView(container);
        if (containerView == null) {
            return;
        }
        if (!current.using3DContainerRender || current.stagedPose == null) {
            if (!current.widget
                    && current.nativeAlpha >= 0.98f
                    && current.fgAlpha <= 0.02f) {
                View bgView = asView(Refl.call(containerView, "getBackgroundView"));
                if (bgView != null) {
                    bgView.setAlpha(0.0f);
                }
            }
            return;
        }

        // Update staged DrawPose if containerView's post-bgResize dimensions, alpha, or radius changed.
        PlayerGenieSession session = SESSIONS.get(player);
        boolean suppressGhost = (session != null && session.suppressFolderGhost);
        DrawPose pose = current.stagedPose;
        View bgView = pose.bgView;
        if (bgView != null) {
            if (bgView.getTag() instanceof Float tagRadius) {
                pose.cornerRadius = tagRadius.floatValue();
            }
            pose.bgAlpha = suppressGhost ? 0.0f : bgView.getAlpha();
        }
        View fgView = pose.fgView;
        if (fgView != null) {
            if (suppressGhost) {
                pose.fgAlpha = 0.0f;
            } else {
                float rawFgAlpha = fgView.getAlpha();
                if (current.ba31k != null && current.deformation != null && current.minimized > 0.20) {
                    rawFgAlpha = GenieIconProjection.SharedProjection.computeIconAlpha(
                            1.0 - current.minimized, current.nativeAlpha, rawFgAlpha);
                }
                pose.fgAlpha = rawFgAlpha;
            }
        }
        int actualW = containerView.getWidth();
        int actualH = containerView.getHeight();
        if (actualW > 0
                && actualH > 0
                && current.deformation != null
                && (Math.abs(actualW - pose.stagedW) > 0.5f
                        || Math.abs(actualH - pose.stagedH) > 0.5f)) {
            current.deformation.writeProjectiveMatrix(
                    pose.matrix, 0.0f, 0.0f, actualW, actualH, SCRATCH_16.get());
            pose.stagedW = actualW;
            pose.stagedH = actualH;
        }
        if (containerView.getClipToOutline() || (bgView != null && bgView.getClipToOutline())) {
            disableContainerOutlineClipping(containerView, bgView);
        }
    }

    private static void onAfterApplyContainer(Object player) {
        if (player == null
                || !ModulePrefs.isModuleEnabled()
                || !ValueAnimator.areAnimatorsEnabled()) {
            return;
        }
        // Keep non-top closing players at their own containerAlpha instead of trackingData.screenAlpha
        // so launching App 2 (which pushes player2 to the top of playerStack and fades the Home screen
        // out via ContentsAnimator) never cuts off App 1's parallel close animation mid-flight.
        if (isPlayerForward(player, true) || isTopPlayerOnStack(player)) {
            return;
        }
        Object output = Refl.get(player, "outputData");
        if (output == null) {
            return;
        }
        float containerAlpha = clamp(getFloat(output, "getContainerAlpha", 1.0f), 0.0f, 1.0f);
        View containerView = asView(Refl.call(player, "getContainerView"));
        if (containerView != null) {
            containerView.setAlpha(containerAlpha);
        }
        View widgetView = asView(Refl.get(player, "containerWidgetView"));
        if (widgetView != null) {
            widgetView.setAlpha(containerAlpha);
        }
    }

    private static boolean isTopPlayerOnStack(Object player) {
        if (player == null) {
            return true;
        }
        Object stack = Refl.getQuiet(player, "playerStack");
        if (stack == null) { Object outer = Refl.get(player, "this$0"); Object cur = (outer != null) ? Refl.get(outer, "currentPlayer") : null; return cur == null || cur == player; }
        Object current = Refl.call(stack, "getCurrent");
        return current == null || current == player;
    }

    private static boolean hasValidBitmap(PlayerGenieSession session) {
        if (session == null) {
            return false;
        }
        Bitmap bmp = session.appBitmap;
        return bmp != null && !bmp.isRecycled();
    }

    private static void prepareDelegateForEarlyRemoteFinish(Object delegate) {
        if (delegate == null
                || !ModulePrefs.isModuleEnabled()
                || !ValueAnimator.areAnimatorsEnabled()) {
            return;
        }
        String delegateName = delegate.getClass().getName();
        if (delegateName.contains("TaskLaunch") || delegateName.contains("Recents")) {
            return;
        }
        Object player = Refl.call(delegate, "getCurrentRunningPlayer");
        if (player == null) {
            player = Refl.get(delegate, "appPlayer");
        }
        preparePlayerForEarlyRemoteFinish(player);
    }

    private static void preparePlayerForEarlyRemoteFinish(Object player) {
        if (player == null
                || !ModulePrefs.isModuleEnabled()
                || !ValueAnimator.areAnimatorsEnabled()) {
            return;
        }
        if (isPlayerForward(player, true)
                || Boolean.TRUE.equals(Refl.get(player, "isMultiTargets"))
                || Boolean.TRUE.equals(Refl.get(player, "isWidget"))
                || isRecentsTargetPlayer(player)) {
            return;
        }
        PlayerGenieSession existing = SESSIONS.get(player);
        if (existing != null && existing.isTaskLaunch) {
            return;
        }
        PlayerGenieSession session = getOrCreateSession(player);
        if (session.remoteFinishedWhileClosing && hasValidBitmap(session)) {
            return;
        }
        forceCaptureForRemoteFinish(player, session);
        session.remoteFinishedWhileClosing = true;
        if (hasValidBitmap(session)) {
            session.needsRefreshCapture = false;
            session.using3DActive = true;
        }
    }

    private static void forceCaptureForRemoteFinish(Object player, PlayerGenieSession session) {
        if (session == null || session.secureLayer || captureLayersMethod == null) {
            return;
        }
        Object target = findPrimaryRemoteTarget(player, false);
        if (target == null) {
            target = findPrimaryRemoteTarget(player, true);
        }
        if (target == null) {
            return;
        }
        Object leashObj = Refl.get(target, "leash");
        if (!(leashObj instanceof SurfaceControl leash) || !leash.isValid()) {
            return;
        }
        int taskId = extractTargetTaskId(target);
        int boundsW = 0;
        int boundsH = 0;
        int[] screenSize = (int[]) Refl.get(player, "screenSize");
        if (screenSize != null && screenSize.length >= 2) {
            boundsW = screenSize[0];
            boundsH = screenSize[1];
        }
        Object localBoundsObj = Refl.get(target, "localBounds");
        Object screenSpaceBoundsObj = Refl.get(target, "screenSpaceBounds");
        Rect localBounds = (localBoundsObj instanceof Rect r) ? r : null;
        Rect screenSpaceBounds = (screenSpaceBoundsObj instanceof Rect r) ? r : null;
        Rect bounds = (localBounds != null && !localBounds.isEmpty())
                ? new Rect(0, 0, localBounds.width(), localBounds.height())
                : (screenSpaceBounds != null && !screenSpaceBounds.isEmpty())
                        ? new Rect(
                                0,
                                0,
                                screenSpaceBounds.width(),
                                screenSpaceBounds.height())
                        : (boundsW > 0 && boundsH > 0)
                                ? new Rect(0, 0, boundsW, boundsH)
                                : null;
        if (bounds == null || bounds.isEmpty()) {
            return;
        }
        long nowNs = System.nanoTime();
        session.lastCaptureAttemptNs = nowNs;
        captureLeashIntoSession(
                session,
                leash,
                leash,
                taskId,
                bounds,
                false,
                1.0f,
                0.5f,
                nowNs,
                session.captureGen,
                null);
    }

    private static boolean isSameOpeningDelegateTarget(Object delegate, Object launchInfo) {
        Object intent = Refl.call(launchInfo, "getIntent");
        Object comp = (intent != null) ? Refl.call(intent, "getComponent") : null;
        Object user = Refl.call(launchInfo, "getUser");
        if (user != null
                && Boolean.TRUE.equals(
                        Refl.call(delegate, "isLaunchRelatedActivity", comp, user))) {
            return true;
        }
        int launchId = getInt(delegate, "getLaunchId", Integer.MIN_VALUE);
        int infoId = getInt(launchInfo, "getId", Integer.MIN_VALUE);
        return launchId != Integer.MIN_VALUE && launchId == infoId;
    }

    private static boolean isSameClosingDelegateTarget(Object delegate, Object launchInfo) {
        if (Boolean.TRUE.equals(Refl.call(delegate, "isPairAppTransition"))) {
            return false;
        }
        int infoId = getInt(launchInfo, "getId", Integer.MIN_VALUE);
        Object pair = Refl.call(delegate, "checkCookie", infoId);
        if (pair != null && Boolean.TRUE.equals(Refl.call(pair, "getFirst"))) {
            return true;
        }
        Object intent = Refl.call(launchInfo, "getIntent");
        Object comp = (intent != null) ? Refl.call(intent, "getComponent") : null;
        Object user = Refl.call(launchInfo, "getUser");
        return user != null
                && Boolean.TRUE.equals(
                        Refl.call(delegate, "isLaunchRelatedActivity", comp, user));
    }

    private static boolean isSameRemoteHandlerTarget(Object handler, Object event) {
        Object info = Refl.call(event, "getInfo");
        if (info == null) {
            return false;
        }
        int id = getInt(info, "getId", Integer.MIN_VALUE);
        Object intent = Refl.call(info, "getIntent");
        Object comp = (intent != null) ? Refl.call(intent, "getComponent") : null;
        Object user = Refl.call(info, "getUser");
        return user != null
                && Boolean.TRUE.equals(
                        Refl.call(handler, "isSameAppLaunchCase", id, comp, user));
    }

    private static void onPlayerTargetsOrPhaseChanged(Object player, PlayerGenieSession session) {
        if (player == null || session == null) {
            return;
        }
        if (session.isTaskLaunch || isRecentsTargetPlayer(player)) {
            session.isTaskLaunch = true;
            clearPlayerPoseAndState(player);
            return;
        }
        boolean opening = isPlayerForward(player, true);
        boolean hasBmp = (session.appBitmap != null && !session.appBitmap.isRecycled());
        if (!hasBmp) {
            boolean wasShowingPlaceholder = session.placeholderShown;
            session.resetCapture();
            session.placeholderShown = wasShowingPlaceholder;
            session.leashOwnerRecorded = false;
            return;
        }
        Object target = findPrimaryRemoteTarget(player, opening);
        int taskId = extractTargetTaskId(target);
        if (taskId != -1 && session.capturedTaskId != -1 && taskId != session.capturedTaskId) {
            session.resetCapture();
            session.leashOwnerRecorded = false;
            return;
        }
        // Keep the existing valid bitmap as a fallback for the same app so rapid
        // open -> close -> re-open reversals never drop out of 3D if a mid-flight
        // recapture temporarily returns null.
        session.markRefreshCapture();
    }

    private static boolean isRecentsTargetPlayer(Object player) {
        if (player == null) {
            return false;
        }
        Object orig = Refl.call(player, "getOriginalView");
        return isRecentsTargetObject(orig);
    }

    private static boolean isRecentsTargetObject(Object obj) {
        if (obj == null) {
            return false;
        }
        if (isRecentsClassName(obj.getClass().getName())) {
            return true;
        }
        if (obj instanceof View view) {
            ViewParent parent = view.getParent();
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

    private static boolean isPlayerRendering3D(Object player) {
        if (player == null) {
            return false;
        }
        View containerView = asView(Refl.call(player, "getContainerView"));
        if (containerView == null) {
            return false;
        }
        DrawPose pose = VIEW_POSES.get(containerView);
        if (pose == null) {
            return false;
        }
        return (System.nanoTime() - pose.time) <= POSE_NS;
    }

    private static boolean recordLeashHiddenOwner(Object player, boolean opening, boolean hidden) {
        if (player == null) {
            return false;
        }
        Object target = findPrimaryRemoteTarget(player, opening);
        if (target == null) {
            return false;
        }
        Object leashObj = Refl.get(target, "leash");
        if (!(leashObj instanceof SurfaceControl leash)) {
            return false;
        }
        synchronized (HIDDEN_LEASH_OWNERS) {
            if (hidden) {
                HIDDEN_LEASH_OWNERS.put(leash, player);
            } else if (HIDDEN_LEASH_OWNERS.get(leash) == player) {
                HIDDEN_LEASH_OWNERS.remove(leash);
            }
        }
        return true;
    }

    private static void releaseHiddenLeashOwnership(Object player) {
        if (player == null) {
            return;
        }
        synchronized (HIDDEN_LEASH_OWNERS) {
            Iterator<Map.Entry<SurfaceControl, Object>> it =
                    HIDDEN_LEASH_OWNERS.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getValue() == player) {
                    it.remove();
                }
            }
        }
    }

    private static boolean isPlayerForward(Object player, boolean fallback) {
        if (player == null) {
            return fallback;
        }
        Object fieldVal = Refl.get(player, "isForward");
        if (fieldVal instanceof Boolean b) {
            return b.booleanValue();
        }
        return getBool(player, "isForward", fallback);
    }

    private static void restoreHiddenLeashAlphaSafe(Object player, PlayerGenieSession session) {
        if (player == null) {
            return;
        }
        boolean shouldRestore = isPlayerForward(player, false);
        SurfaceControl candidateLeash = null;
        try {
            Object target = findPrimaryRemoteTarget(player, true);
            if (target != null) {
                Object leashObj = Refl.get(target, "leash");
                if (leashObj instanceof SurfaceControl leash) {
                    candidateLeash = leash;
                }
            }
            if (candidateLeash == null && session != null && session.capturedLeash != null) {
                candidateLeash = session.capturedLeash.get();
            }
            boolean ownsLeash = false;
            if (candidateLeash != null) {
                synchronized (HIDDEN_LEASH_OWNERS) {
                    if (HIDDEN_LEASH_OWNERS.get(candidateLeash) == player) {
                        ownsLeash = true;
                        HIDDEN_LEASH_OWNERS.remove(candidateLeash);
                    }
                }
            }
            releaseHiddenLeashOwnership(player);
            if (shouldRestore
                    && ownsLeash
                    && candidateLeash != null
                    && candidateLeash.isValid()) {
                SurfaceControl.Transaction tx = new SurfaceControl.Transaction();
                tx.setAlpha(candidateLeash, 1.0f);
                tx.apply();
                tx.close();
            }
        } catch (Throwable ignored) {
            releaseHiddenLeashOwnership(player);
        }
    }

    private static float computeCaptureScale(int width, int height) {
        int minDim = Math.min(width, height);
        if (minDim <= 0) {
            return CAPTURE_SCALE;
        }
        return clamp(CAPTURE_MAX_SHORT_SIDE_PX / (float) minDim, 0.32f, CAPTURE_SCALE);
    }

    private static float computeProbeScale(int width, int height) {
        int minDim = Math.min(width, height);
        if (minDim <= 0) {
            return PROBE_CAPTURE_SCALE;
        }
        return clamp(48.0f / (float) minDim, 0.025f, 0.10f);
    }

    private static void ensureAppWindowCaptured(
            Object player,
            PlayerGenieSession session,
            View containerView,
            boolean opening,
            float progress,
            float windowAlpha,
            int boundsW,
            int boundsH,
            long nowNs) {
        if (session.secureLayer || session.captureInFlight || captureLayersMethod == null) {
            return;
        }
        boolean hasBmp = (session.appBitmap != null && !session.appBitmap.isRecycled());
        if (session.remoteFinishedWhileClosing && hasBmp) {
            return;
        }

        // Fast-path: decide whether a capture/refresh is due BEFORE calling findPrimaryRemoteTarget()
        // so steady-state frames spend ~2ns here with zero reflection calls.
        if (opening) {
            if (!hasBmp) {
                if (progress >= 0.85f
                        || session.placeholderRetryCount >= OPEN_MAX_PLACEHOLDER_RETRIES) {
                    return;
                }
                long minRetryNs = (progress < 0.06f)
                        ? OPEN_EARLY_RETRY_MIN_NS
                        : PLACEHOLDER_RETRY_NS;
                if (session.lastCaptureAttemptNs != 0L
                        && (nowNs - session.lastCaptureAttemptNs) < minRetryNs) {
                    return;
                }
            } else {
                boolean upgradeUniform = session.bitmapQuality <= CONTENT_UNIFORM
                        && progress < 0.80f
                        && session.openRefreshCount < OPEN_MAX_UNIFORM_REFRESHES;
                boolean upgradeSplash = session.bitmapQuality == CONTENT_SPLASH
                        && progress < 0.80f
                        && session.openRefreshCount < OPEN_MAX_SPLASH_REFRESHES;
                if (!session.needsRefreshCapture && !upgradeUniform && !upgradeSplash) {
                    return;
                }
                long minRefreshNs = upgradeSplash
                        ? OPEN_SPLASH_REFRESH_NS
                        : OPEN_UNIFORM_REFRESH_NS;
                if (session.lastCaptureAttemptNs != 0L
                        && (nowNs - session.lastCaptureAttemptNs) < minRefreshNs) {
                    return;
                }
                if (FramePacingPolicy.isEnabled()) {
                    FramePacingPolicy.ensureInitialized();
                    if (!session.capturePacer.ready(
                            nowNs,
                            FramePacingPolicy.getCaptureFps(),
                            FramePacingPolicy.getCapturePacingHz())) {
                        return;
                    }
                }
            }
        } else {
            if (!hasBmp) {
                if (progress <= 0.15f
                        || session.placeholderRetryCount >= OPEN_MAX_PLACEHOLDER_RETRIES) {
                    return;
                }
                if (session.lastCaptureAttemptNs != 0L
                        && (nowNs - session.lastCaptureAttemptNs) < PLACEHOLDER_RETRY_NS) {
                    return;
                }
            } else {
                if (!session.needsRefreshCapture) {
                    return;
                }
                if (FramePacingPolicy.isEnabled()) {
                    FramePacingPolicy.ensureInitialized();
                    if (!session.capturePacer.ready(
                            nowNs,
                            FramePacingPolicy.getCaptureFps(),
                            FramePacingPolicy.getCapturePacingHz())) {
                        return;
                    }
                } else if (session.lastCaptureAttemptNs != 0L
                        && (nowNs - session.lastCaptureAttemptNs) < 32_000_000L) {
                    return;
                }
            }
        }

        Object target = findPrimaryRemoteTarget(player, opening);
        if (target == null) {
            return;
        }
        Object leashObj = Refl.get(target, "leash");
        if (!(leashObj instanceof SurfaceControl leash) || !leash.isValid()) {
            return;
        }
        int taskId = extractTargetTaskId(target);
        SurfaceControl prevLeash =
                (session.capturedLeash != null) ? session.capturedLeash.get() : null;
        if (prevLeash != null && prevLeash != leash) {
            if (taskId != -1 && session.capturedTaskId != -1 && taskId != session.capturedTaskId) {
                boolean wasShowingPlaceholder = session.placeholderShown;
                session.resetCapture();
                session.placeholderShown = wasShowingPlaceholder;
                hasBmp = false;
            } else {
                session.needsRefreshCapture = true;
            }
        }

        Object localBoundsObj = Refl.get(target, "localBounds");
        Object screenSpaceBoundsObj = Refl.get(target, "screenSpaceBounds");
        Rect localBounds = (localBoundsObj instanceof Rect r) ? r : null;
        Rect screenSpaceBounds = (screenSpaceBoundsObj instanceof Rect r) ? r : null;
        final Rect bounds = (localBounds != null && !localBounds.isEmpty())
                ? new Rect(0, 0, localBounds.width(), localBounds.height())
                : (screenSpaceBounds != null && !screenSpaceBounds.isEmpty())
                        ? new Rect(
                                0,
                                0,
                                screenSpaceBounds.width(),
                                screenSpaceBounds.height())
                        : new Rect(0, 0, boundsW, boundsH);

        session.lastCaptureAttemptNs = nowNs;

        // Run ALL App Open captures and mid-flight refreshes completely off the Main UI Thread
        // using a native ref-counted SurfaceControl clone so SurfaceFlinger IPC NEVER blocks
        // the launcher UI thread or drops frames. Only initial App Close capture stays sync
        // (single pure-GPU call with zero readback) so closing frame 0 has instant app content.
        boolean preferAsync = opening || hasBmp;
        if (preferAsync) {
            SurfaceControl leashCopy = cloneSurfaceControl(leash);
            if (leashCopy != null) {
                final int expectedGen = session.captureGen;
                final WeakReference<View> containerRef =
                        (containerView != null) ? new WeakReference<>(containerView) : null;
                final SurfaceControl origLeash = leash;
                final int capturedTaskId = taskId;
                final boolean isOpening = opening;
                final float scheduledWinAlpha = windowAlpha;
                final float scheduledProgress = progress;
                session.captureInFlight = true;
                getCaptureHandler().post(() -> {
                    try {
                        captureLeashIntoSession(
                                session,
                                leashCopy,
                                origLeash,
                                capturedTaskId,
                                bounds,
                                isOpening,
                                scheduledWinAlpha,
                                scheduledProgress,
                                System.nanoTime(),
                                expectedGen,
                                containerRef);
                    } finally {
                        if (session.captureGen == expectedGen) {
                            session.captureInFlight = false;
                        }
                        safeReleaseSurfaceControl(leashCopy);
                    }
                });
                return;
            }
        }

        captureLeashIntoSession(
                session,
                leash,
                leash,
                taskId,
                bounds,
                opening,
                windowAlpha,
                progress,
                nowNs,
                session.captureGen,
                null);
    }

    private static void captureLeashIntoSession(
            PlayerGenieSession session,
            SurfaceControl captureLeash,
            SurfaceControl origLeash,
            int taskId,
            Rect sourceCrop,
            boolean opening,
            float windowAlpha,
            float progress,
            long nowNs,
            int expectedGen,
            WeakReference<View> containerRef) {
        if (captureLayersMethod == null
                || asBitmapMethod == null
                || sourceCrop == null
                || sourceCrop.isEmpty()
                || captureLeash == null
                || !captureLeash.isValid()
                || session.captureGen != expectedGen) {
            return;
        }
        try {
            float fullScale = computeCaptureScale(sourceCrop.width(), sourceCrop.height());
            boolean hadValidBmp = hasValidBitmap(session);
            boolean useChildrenOnly = true;
            int quality = CONTENT_FULL_UI;
            boolean opaque = true;

            if (opening) {
                // Fast ~48px tiny probe (~16KB) runs off the UI thread and skips full-resolution
                // SurfaceFlinger composition whenever the app surface is still blank or unchanged.
                float probeScale = computeProbeScale(sourceCrop.width(), sourceCrop.height());
                Bitmap probeBmp =
                        captureBitmapOnce(session, captureLeash, sourceCrop, true, probeScale);
                if (session.secureLayer || session.captureGen != expectedGen) {
                    if (probeBmp != null && !probeBmp.isRecycled()) {
                        probeBmp.recycle();
                    }
                    return;
                }
                int analysis = CONTENT_EMPTY;
                if (probeBmp != null) {
                    try {
                        analysis = analyzeCapturedBitmap(probeBmp);
                    } finally {
                        if (!probeBmp.isRecycled()) {
                            probeBmp.recycle();
                        }
                    }
                }
                quality = analysis & ANALYSIS_QUALITY_MASK;

                if (quality == CONTENT_EMPTY
                        && !session.leashHidden
                        && captureLayersArgsMethod != null) {
                    Bitmap directProbe =
                            captureBitmapOnce(session, captureLeash, sourceCrop, false, probeScale);
                    if (session.secureLayer || session.captureGen != expectedGen) {
                        if (directProbe != null && !directProbe.isRecycled()) {
                            directProbe.recycle();
                        }
                        return;
                    }
                    if (directProbe != null) {
                        int directAnalysis;
                        try {
                            directAnalysis = analyzeCapturedBitmap(directProbe);
                        } finally {
                            if (!directProbe.isRecycled()) {
                                directProbe.recycle();
                            }
                        }
                        int directQuality = directAnalysis & ANALYSIS_QUALITY_MASK;
                        if (directQuality > quality) {
                            useChildrenOnly = false;
                            analysis = directAnalysis;
                            quality = directQuality;
                        }
                    }
                }

                if (quality == CONTENT_EMPTY || quality == CONTENT_BLANK_BLACK) {
                    if (!hadValidBmp) {
                        session.placeholderRetryCount++;
                    } else {
                        session.openRefreshCount++;
                    }
                    return;
                }
                if (hadValidBmp && quality < session.bitmapQuality) {
                    session.openRefreshCount++;
                    return;
                }
                if (hadValidBmp && quality == session.bitmapQuality && !session.needsRefreshCapture) {
                    // Blank/splash did not upgrade yet; avoid a redundant full-res capture.
                    session.openRefreshCount++;
                    return;
                }
                opaque = (analysis & ANALYSIS_OPAQUE_BIT) != 0;
            }

            if (session.captureGen != expectedGen || !captureLeash.isValid()) {
                return;
            }

            // Single full-resolution pure-GPU Hardware Bitmap capture (zero CPU pixel readback).
            Bitmap bmp = captureBitmapOnce(
                    session, captureLeash, sourceCrop, useChildrenOnly, fullScale);
            if (session.secureLayer || session.captureGen != expectedGen) {
                if (bmp != null && !bmp.isRecycled()) {
                    bmp.recycle();
                }
                return;
            }
            if (bmp == null
                    && !opening
                    && !session.leashHidden
                    && captureLayersArgsMethod != null) {
                bmp = captureBitmapOnce(session, captureLeash, sourceCrop, false, fullScale);
                if (session.secureLayer || session.captureGen != expectedGen) {
                    if (bmp != null && !bmp.isRecycled()) {
                        bmp.recycle();
                    }
                    return;
                }
            }
            if (bmp == null) {
                if (!hadValidBmp) {
                    session.placeholderRetryCount++;
                }
                return;
            }

            if (session.captureGen != expectedGen) {
                if (!bmp.isRecycled()) {
                    bmp.recycle();
                }
                return;
            }

            // Publish metadata before the volatile appBitmap write (JMM release barrier).
            long readyNs = System.nanoTime();
            session.bitmapScaleX = (float) bmp.getWidth() / (float) sourceCrop.width();
            session.bitmapScaleY = (float) bmp.getHeight() / (float) sourceCrop.height();
            session.bitmapQuality = quality;
            session.bitmapOpaque = opaque;
            session.capturedLeash = new WeakReference<>(origLeash);
            session.capturedTaskId = taskId;
            session.lastCaptureNs = readyNs;
            session.captureCount++;
            session.placeholderRetryCount = 0;

            if (!hadValidBmp) {
                session.bitmapFirstReadyNs = readyNs;
                session.lateBitmapReveal =
                        session.placeholderShown || (opening && windowAlpha > 0.15f);
            } else if (opening) {
                session.openRefreshCount++;
            }

            if (opening) {
                session.needsRefreshCapture = (quality < CONTENT_FULL_UI);
            } else {
                session.needsRefreshCapture = false;
            }
            session.appBitmap = bmp;

            if (containerRef != null) {
                View cv = containerRef.get();
                if (cv != null && cv.isAttachedToWindow()) {
                    cv.postInvalidateOnAnimation();
                }
            }
        } catch (Throwable t) {
            XLog.d("ScreenCaptureInternal.captureLayers skipped: " + t.getMessage());
        }
    }

    private static Bitmap captureBitmapOnce(
            PlayerGenieSession session,
            SurfaceControl leash,
            Rect sourceCrop,
            boolean childrenOnly,
            float scale) throws Throwable {
        Object screenshotBuffer = invokeCaptureLayers(leash, sourceCrop, childrenOnly, scale);
        if (screenshotBuffer == null) {
            return null;
        }
        if (containsSecureLayersMethod != null) {
            Object sec = containsSecureLayersMethod.invoke(screenshotBuffer);
            if (Boolean.TRUE.equals(sec)) {
                session.resetCapture();
                session.secureLayer = true;
                closeHardwareBufferSafe(screenshotBuffer);
                return null;
            }
        }
        Object bmpObj;
        try {
            bmpObj = asBitmapMethod.invoke(screenshotBuffer);
        } finally {
            closeHardwareBufferSafe(screenshotBuffer);
        }
        if (bmpObj instanceof Bitmap bmp
                && bmp.getWidth() > 0
                && bmp.getHeight() > 0
                && !bmp.isRecycled()) {
            return bmp;
        }
        return null;
    }

    private static Object invokeCaptureLayers(
            SurfaceControl leash, Rect sourceCrop, boolean childrenOnly, float scale)
            throws Throwable {
        if (captureLayersArgsMethod != null
                && layerArgsBuilderCtor != null
                && layerArgsSetSourceCropMethod != null
                && layerArgsSetFrameScaleMethod != null
                && layerArgsSetChildrenOnlyMethod != null
                && layerArgsBuildMethod != null) {
            try {
                Object builder = layerArgsBuilderCtor.newInstance(leash);
                layerArgsSetSourceCropMethod.invoke(builder, sourceCrop);
                layerArgsSetFrameScaleMethod.invoke(builder, scale);
                layerArgsSetChildrenOnlyMethod.invoke(builder, childrenOnly);
                Object args = layerArgsBuildMethod.invoke(builder);
                return captureLayersArgsMethod.invoke(null, args);
            } catch (ReflectiveOperationException | IllegalArgumentException e) {
                captureLayersArgsMethod = null;
            }
        }
        return captureLayersMethod.invoke(null, leash, sourceCrop, scale);
    }

    private static void closeHardwareBufferSafe(Object screenshotBuffer) {
        if (getHardwareBufferMethod == null || screenshotBuffer == null) {
            return;
        }
        try {
            Object hbObj = getHardwareBufferMethod.invoke(screenshotBuffer);
            if (hbObj instanceof android.hardware.HardwareBuffer hb && !hb.isClosed()) {
                hb.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private static int analyzeCapturedBitmap(Bitmap bmp) {
        if (bmp == null || bmp.isRecycled()) {
            return CONTENT_EMPTY;
        }
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w <= 0 || h <= 0) {
            return CONTENT_EMPTY;
        }
        Bitmap swCopy = null;
        try {
            Bitmap probe = bmp;
            if (bmp.getConfig() == Bitmap.Config.HARDWARE) {
                swCopy = bmp.copy(Bitmap.Config.ARGB_8888, false);
                if (swCopy == null) {
                    return CONTENT_FULL_UI | ANALYSIS_OPAQUE_BIT;
                }
                probe = swCopy;
            }
            int visibleCount = 0;
            int opaqueCount = 0;
            int outerVisible = 0;
            int minR = 255;
            int maxR = 0;
            int minG = 255;
            int maxG = 0;
            int minB = 255;
            int maxB = 0;
            int oMinR = 255;
            int oMaxR = 0;
            int oMinG = 255;
            int oMaxG = 0;
            int oMinB = 255;
            int oMaxB = 0;
            int maxChannel = 0;

            int cols = SAMPLE_GRID_X.length;
            int rows = SAMPLE_GRID_Y.length;
            for (int iy = 0; iy < rows; iy++) {
                int py = Math.min(h - 1, Math.max(0, (int) (h * SAMPLE_GRID_Y[iy])));
                boolean outerRow = (iy == 0 || iy == rows - 1);
                for (int ix = 0; ix < cols; ix++) {
                    int px = Math.min(w - 1, Math.max(0, (int) (w * SAMPLE_GRID_X[ix])));
                    int c = probe.getPixel(px, py);
                    int a = (c >>> 24) & 0xFF;
                    if (a < 24) {
                        continue;
                    }
                    visibleCount++;
                    if (a >= 240) {
                        opaqueCount++;
                    }
                    int r = (c >>> 16) & 0xFF;
                    int g = (c >>> 8) & 0xFF;
                    int b = c & 0xFF;
                    if (r < minR) minR = r;
                    if (r > maxR) maxR = r;
                    if (g < minG) minG = g;
                    if (g > maxG) maxG = g;
                    if (b < minB) minB = b;
                    if (b > maxB) maxB = b;
                    if (r > maxChannel) maxChannel = r;
                    if (g > maxChannel) maxChannel = g;
                    if (b > maxChannel) maxChannel = b;

                    if (outerRow || ix == 0 || ix == cols - 1) {
                        outerVisible++;
                        if (r < oMinR) oMinR = r;
                        if (r > oMaxR) oMaxR = r;
                        if (g < oMinG) oMinG = g;
                        if (g > oMaxG) oMaxG = g;
                        if (b < oMinB) oMinB = b;
                        if (b > oMaxB) oMaxB = b;
                    }
                }
            }

            if (visibleCount < 4) {
                return CONTENT_EMPTY;
            }
            int totalPoints = cols * rows;
            int opaqueBit = (opaqueCount >= (totalPoints - 3)) ? ANALYSIS_OPAQUE_BIT : 0;
            int totalSpread = (maxR - minR) + (maxG - minG) + (maxB - minB);
            if (totalSpread < 24) {
                return (maxChannel <= 10 ? CONTENT_BLANK_BLACK : CONTENT_UNIFORM) | opaqueBit;
            }
            int outerSpread = (outerVisible > 0)
                    ? ((oMaxR - oMinR) + (oMaxG - oMinG) + (oMaxB - oMinB))
                    : 0;
            int quality = (outerSpread < 18) ? CONTENT_SPLASH : CONTENT_FULL_UI;
            return quality | opaqueBit;
        } catch (Throwable ignored) {
            return CONTENT_FULL_UI | ANALYSIS_OPAQUE_BIT;
        } finally {
            if (swCopy != null && !swCopy.isRecycled()) {
                swCopy.recycle();
            }
        }
    }

    private static int extractTargetTaskId(Object target) {
        if (target == null) {
            return -1;
        }
        Object taskIdObj = Refl.get(target, "taskId");
        return (taskIdObj instanceof Number n) ? n.intValue() : -1;
    }

    private static boolean isExcludedSystemTarget(Object target) {
        if (target == null) {
            return true;
        }
        Object winConfig = Refl.get(target, "windowConfiguration");
        if (winConfig != null) {
            int activityType = getInt(winConfig, "getActivityType", -1);
            // 2 = ACTIVITY_TYPE_HOME, 3 = ACTIVITY_TYPE_RECENTS
            if (activityType == 2 || activityType == 3) {
                return true;
            }
        }
        return false;
    }

    private static Object findPrimaryRemoteTarget(Object player, boolean opening) {
        Object transitionTargets = Refl.get(player, "finalRemoteTargets");
        if (transitionTargets == null) {
            return null;
        }
        int targetMode = getInt(transitionTargets, "getTargetMode", opening ? 0 : 1);
        Object appearedObj = Refl.callQuiet(transitionTargets, "getAppearedApps");
        List<?> appeared = (appearedObj instanceof List<?> list) ? list : null;

        Object appsObj = Refl.call(transitionTargets, "getApps");
        if (appsObj instanceof Object[] apps && apps.length > 0) {
            Object found = selectRemoteTargetFromArray(apps, targetMode, appeared, opening, true);
            if (found != null) {
                return found;
            }
        }
        Object unfilteredObj = Refl.call(transitionTargets, "getUnfilteredApps");
        if (unfilteredObj instanceof Object[] unfiltered && unfiltered.length > 0) {
            return selectRemoteTargetFromArray(
                    unfiltered, targetMode, appeared, opening, !opening);
        }
        return null;
    }

    private static Object selectRemoteTargetFromArray(
            Object[] apps,
            int targetMode,
            List<?> appeared,
            boolean opening,
            boolean allowModeFallback) {
        Object modeMatch = null;
        Object nonHomeFallback = null;

        for (int i = apps.length - 1; i >= 0; i--) {
            Object candidate = apps[i];
            if (candidate == null || isExcludedSystemTarget(candidate)) {
                continue;
            }
            Object leashObj = Refl.get(candidate, "leash");
            if (!(leashObj instanceof SurfaceControl leash) || !leash.isValid()) {
                continue;
            }
            if (appeared != null && appeared.contains(candidate)) {
                return candidate;
            }
            Object modeObj = Refl.get(candidate, "mode");
            int mode = (modeObj instanceof Number n) ? n.intValue() : -1;
            if (mode == targetMode && modeMatch == null) {
                modeMatch = candidate;
            }
            if (allowModeFallback && nonHomeFallback == null && (!opening || mode != 1)) {
                nonHomeFallback = candidate;
            }
        }
        return (modeMatch != null) ? modeMatch : nonHomeFallback;
    }

    private static void disableContainerOutlineClipping(View containerView, View bgView) {
        synchronized (ORIG_CLIP_OUTLINE) {
            if (!ORIG_CLIP_OUTLINE.containsKey(containerView)) {
                ORIG_CLIP_OUTLINE.put(containerView, containerView.getClipToOutline());
            }
            if (bgView != null && !ORIG_CLIP_OUTLINE.containsKey(bgView)) {
                ORIG_CLIP_OUTLINE.put(bgView, bgView.getClipToOutline());
            }
        }
        if (containerView.getClipToOutline()) {
            containerView.setClipToOutline(false);
        }
        if (bgView != null && bgView.getClipToOutline()) {
            bgView.setClipToOutline(false);
        }
        setRenderNodeClipToBounds(containerView, false);
        if (containerView instanceof ViewGroup vg) {
            if (vg.getClipChildren()) {
                vg.setClipChildren(false);
            }
            if (vg.getClipToPadding()) {
                vg.setClipToPadding(false);
            }
        }
        ViewParent parent = containerView.getParent();
        if (parent instanceof ViewGroup parentGroup) {
            if (parentGroup.getClipChildren()) {
                parentGroup.setClipChildren(false);
            }
            if (parentGroup.getClipToPadding()) {
                parentGroup.setClipToPadding(false);
            }
        }
    }

    private static void setRenderNodeClipToBounds(View view, boolean clipToBounds) {
        if (view == null || viewRenderNodeField == null) {
            return;
        }
        try {
            Object rnObj = viewRenderNodeField.get(view);
            if (rnObj instanceof RenderNode rn) {
                rn.setClipToBounds(clipToBounds);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void clearPlayerPoseAndState(Object player) {
        if (player == null) {
            return;
        }
        if (isTopPlayerOnStack(player) && !lastTransitionWasOpening) {
            clearOneUi7BackdropBlur();
        }
        PlayerGenieSession session = SESSIONS.get(player);
        if (session != null) {
            session.using3DActive = false;
            session.boundPoseContainer = null;
            session.clipDisabledContainer = null;
        }
        clearPlayerContainerPose(player);
    }

    private static void clearPlayerContainerPose(Object player) {
        if (player == null) {
            return;
        }
        View containerView = asView(Refl.call(player, "getContainerView"));
        if (containerView != null) {
            clearContainerPose(containerView);
        }
        View widgetContainer = asView(Refl.get(player, "containerWidgetView"));
        if (widgetContainer != null) {
            clearContainerPose(widgetContainer);
        }
    }

    private static void clearContainerPose(View containerView) {
        if (containerView == null) {
            return;
        }
        DrawPose removed = VIEW_POSES.remove(containerView);
        if (removed != null && removed.session != null) {
            View bound = (removed.session.boundPoseContainer != null)
                    ? removed.session.boundPoseContainer.get()
                    : null;
            if (bound == containerView) {
                removed.session.boundPoseContainer = null;
            }
            View clipDisabled = (removed.session.clipDisabledContainer != null)
                    ? removed.session.clipDisabledContainer.get()
                    : null;
            if (clipDisabled == containerView) {
                removed.session.clipDisabledContainer = null;
            }
        }
        setRenderNodeClipToBounds(containerView, true);
        Boolean origContainerClip = ORIG_CLIP_OUTLINE.remove(containerView);
        if (origContainerClip != null) {
            containerView.setClipToOutline(origContainerClip.booleanValue());
        }
        View bgView = (removed != null && removed.bgView != null)
                ? removed.bgView
                : asView(Refl.call(containerView, "getBackgroundView"));
        if (bgView != null) {
            Boolean origBgClip = ORIG_CLIP_OUTLINE.remove(bgView);
            if (origBgClip != null) {
                bgView.setClipToOutline(origBgClip.booleanValue());
            }
        }
        if (removed != null) {
            containerView.invalidate();
        }
    }

    private static RectF resolveIconRect(
            Object player,
            Object input,
            boolean opening,
            int boundsW,
            int boundsH,
            boolean isWidget,
            RectF outRect) {
        boolean needTopWindowOnly =
                (input != null) && getBool(input, "getNeedTopWindowOnly", false);
        View originalView = asView(Refl.get(player, "originalView"));
        if (needTopWindowOnly || originalView == null) {
            return null;
        }

        // One UI Home does not swap finalStartRect / finalEndRect when reversing a player
        // in-place (playAppLaunchReverse / playAppLaunchForward), so always select the
        // icon-sized rect rather than assuming finalStartRect=open / finalEndRect=close.
        Rect startRect = asNonEmptyRect(Refl.get(player, "finalStartRect"));
        Rect endRect = asNonEmptyRect(Refl.get(player, "finalEndRect"));
        Rect chosen = pickIconSizedRect(startRect, endRect, boundsW, boundsH, isWidget);
        if (chosen != null) {
            outRect.set(chosen);
            if (!opening) {
                Object tracking = Refl.get(player, "trackingData");
                if (tracking != null) {
                    outRect.offset(
                            getFloat(tracking, "getOffsetX", 0.0f),
                            getFloat(tracking, "getOffsetY", 0.0f));
                }
            }
            return outRect;
        }

        if (input != null) {
            Object primaryInputRect = Refl.call(input, opening ? "getStartRect" : "getEndRect");
            if (primaryInputRect instanceof RectF rf
                    && !rf.isEmpty()
                    && isIconSizedRect(rf.width(), rf.height(), boundsW, boundsH, isWidget)) {
                outRect.set(rf);
                return outRect;
            }
            Object secondaryInputRect = Refl.call(input, opening ? "getEndRect" : "getStartRect");
            if (secondaryInputRect instanceof RectF rf
                    && !rf.isEmpty()
                    && isIconSizedRect(rf.width(), rf.height(), boundsW, boundsH, isWidget)) {
                outRect.set(rf);
                return outRect;
            }
        }

        if (originalView.isAttachedToWindow()
                && originalView.getWidth() > 0
                && originalView.getHeight() > 0) {
            int[] loc = new int[2];
            originalView.getLocationOnScreen(loc);
            outRect.set(
                    loc[0],
                    loc[1],
                    loc[0] + originalView.getWidth(),
                    loc[1] + originalView.getHeight());
            return outRect;
        }
        return null;
    }

    private static Rect asNonEmptyRect(Object obj) {
        return (obj instanceof Rect r && !r.isEmpty()) ? r : null;
    }

    private static boolean isIconSizedRect(
            float w, float h, int boundsW, int boundsH, boolean isWidget) {
        if (w <= 0.0f || h <= 0.0f || boundsW <= 0 || boundsH <= 0) {
            return false;
        }
        float maxH = boundsH * (isWidget ? 0.78f : 0.45f);
        float maxW = boundsW * (isWidget ? 0.95f : 0.65f);
        return h <= maxH && w <= maxW;
    }

    private static Rect pickIconSizedRect(
            Rect a, Rect b, int boundsW, int boundsH, boolean isWidget) {
        boolean aValid = a != null
                && isIconSizedRect(a.width(), a.height(), boundsW, boundsH, isWidget);
        boolean bValid = b != null
                && isIconSizedRect(b.width(), b.height(), boundsW, boundsH, isWidget);
        if (aValid && bValid) {
            long areaA = (long) a.width() * (long) a.height();
            long areaB = (long) b.width() * (long) b.height();
            return (areaA <= areaB) ? a : b;
        }
        if (aValid) {
            return a;
        }
        if (bValid) {
            return b;
        }
        return null;
    }

    private static float computeGenieDroplet(
            PlayerGenieSession session,
            float progress,
            boolean opening,
            long time,
            GenieConfig config) {
        float phase = opening ? progress : (1.0f - progress);
        if (phase <= 0.001f || phase >= 0.999f) {
            return 0.0f;
        }
        RadiusTiming previous = session.radiusTiming;
        RadiusTiming running;
        if (previous != null
                && previous.opening == opening
                && (time - previous.last) < 250_000_000L) {
            running = previous;
        } else {
            running = new RadiusTiming(opening, time, time);
            session.radiusTiming = running;
        }
        running.last = time;
        float elapsedMs = (time - running.start) * 0.000001f;
        float speed = (float) (opening
                ? (0.240 / config.openResponse)
                : (0.336 / config.closeResponse));
        return AppWindowDeformation.droplet(progress, opening, elapsedMs, speed);
    }

    private static PlayerGenieSession getOrCreateSession(Object player) {
        synchronized (SESSIONS) {
            PlayerGenieSession session = SESSIONS.get(player);
            if (session == null) {
                session = new PlayerGenieSession();
                SESSIONS.put(player, session);
            }
            return session;
        }
    }

    private static GenieConfig loadGenieConfig() {
        long ver = ModulePrefs.getVersion();
        GenieConfig cached = cachedGenieConfig;
        if (cached != null && cachedGenieVersion == ver) {
            return cached;
        }
        boolean enabled = ModulePrefs.getBoolean(
                ModulePrefs.KEY_GENIE_ENABLED, ModulePrefs.DEF_GENIE_ENABLED);
        boolean opening = ModulePrefs.getBoolean(
                ModulePrefs.KEY_GENIE_OPEN, ModulePrefs.DEF_GENIE_OPEN);
        boolean closing = ModulePrefs.getBoolean(
                ModulePrefs.KEY_GENIE_CLOSE, ModulePrefs.DEF_GENIE_CLOSE);
        double strength = clampInt(
                ModulePrefs.getInt(ModulePrefs.KEY_GENIE_STRENGTH, ModulePrefs.DEF_GENIE_STRENGTH),
                0,
                200) * 0.01;
        double openResponse = 0.240 / (clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_GENIE_OPEN_SPEED, ModulePrefs.DEF_GENIE_OPEN_SPEED),
                50,
                160) * 0.01);
        double closeResponse = 0.336 / (clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_GENIE_CLOSE_SPEED, ModulePrefs.DEF_GENIE_CLOSE_SPEED),
                50,
                160) * 0.01);
        boolean droplet = ModulePrefs.getBoolean(
                ModulePrefs.KEY_GENIE_DROPLET, ModulePrefs.DEF_GENIE_DROPLET);
        boolean trajectory = ModulePrefs.getBoolean(
                ModulePrefs.KEY_GENIE_TRAJECTORY, ModulePrefs.DEF_GENIE_TRAJECTORY);
        GenieConfig next = new GenieConfig(
                enabled,
                opening,
                closing,
                strength,
                openResponse,
                closeResponse,
                droplet,
                trajectory);
        cachedGenieConfig = next;
        cachedGenieVersion = ver;
        return next;
    }

    private static Ba31kConfig loadBa31kConfig() {
        long ver = ModulePrefs.getVersion();
        if (cachedBa31kVersion == ver) {
            return cachedBa31kConfig;
        }
        boolean enabled = ModulePrefs.getBoolean(
                ModulePrefs.KEY_BA31K_ENABLED, ModulePrefs.DEF_BA31K_ENABLED);
        if (!enabled) {
            lastBa31kConfig = null;
            cachedBa31kConfig = null;
            cachedBa31kVersion = ver;
            return null;
        }
        boolean open = ModulePrefs.getBoolean(
                ModulePrefs.KEY_BA31K_OPEN, ModulePrefs.DEF_BA31K_OPEN);
        boolean close = ModulePrefs.getBoolean(
                ModulePrefs.KEY_BA31K_CLOSE, ModulePrefs.DEF_BA31K_CLOSE);
        boolean genie = ModulePrefs.getBoolean(
                ModulePrefs.KEY_BA31K_GENIE, ModulePrefs.DEF_BA31K_GENIE);
        boolean dropletFlag = ModulePrefs.getBoolean(
                ModulePrefs.KEY_BA31K_DROPLET, ModulePrefs.DEF_BA31K_DROPLET);
        boolean appBlur = ModulePrefs.getBoolean(
                ModulePrefs.KEY_BA31K_APP_BLUR, ModulePrefs.DEF_BA31K_APP_BLUR);

        double genieStrength = genie
                ? (clampInt(
                        ModulePrefs.getInt(
                                ModulePrefs.KEY_BA31K_GENIE_STRENGTH,
                                ModulePrefs.DEF_BA31K_GENIE_STRENGTH),
                        0,
                        200) / 100.0)
                : 0.0;
        double dropletStrength = dropletFlag
                ? (clampInt(
                        ModulePrefs.getInt(
                                ModulePrefs.KEY_BA31K_DROPLET_STRENGTH,
                                ModulePrefs.DEF_BA31K_DROPLET_STRENGTH),
                        0,
                        100) / 100.0)
                : 0.0;

        double openSpeedRatio = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_BA31K_OPEN_SPEED, ModulePrefs.DEF_BA31K_OPEN_SPEED),
                50,
                200) / 100.0;
        double closeSpeedRatio = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_BA31K_CLOSE_SPEED, ModulePrefs.DEF_BA31K_CLOSE_SPEED),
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

        double openSpeed = clamp(openSpeedRatio * speedRatio / durationRatio, 0.35, 2.0);
        double closeSpeed = clamp(closeSpeedRatio * speedRatio / durationRatio, 0.35, 2.0);
        double bounce = clampInt(
                ModulePrefs.getInt(ModulePrefs.KEY_BA31K_BOUNCE, ModulePrefs.DEF_BA31K_BOUNCE),
                0,
                100) / 100.0;
        double stiffness = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_BA31K_STIFFNESS, ModulePrefs.DEF_BA31K_STIFFNESS),
                50,
                200) / 100.0;
        double damping = clampInt(
                ModulePrefs.getInt(ModulePrefs.KEY_BA31K_DAMPING, ModulePrefs.DEF_BA31K_DAMPING),
                65,
                100) / 100.0;
        double initialVelocity = clampInt(
                ModulePrefs.getInt(
                        ModulePrefs.KEY_BA31K_INITIAL_VELOCITY,
                        ModulePrefs.DEF_BA31K_INITIAL_VELOCITY),
                0,
                200) / 100.0;

        Ba31kConfig next = new Ba31kConfig(
                open,
                close,
                genieStrength,
                dropletStrength,
                openSpeed,
                closeSpeed,
                bounce,
                stiffness,
                damping,
                initialVelocity,
                appBlur);
        Ba31kConfig prev = lastBa31kConfig;
        if (prev == null || !next.sameParameters(prev)) {
            lastBa31kConfig = next;
        }
        cachedBa31kConfig = next;
        cachedBa31kVersion = ver;
        return next;
    }

    private static View asView(Object obj) {
        return (obj instanceof View v) ? v : null;
    }

    private static void bindCapturedBlurVm(Object vm, int ctxHash) {
        if (vm == null) {
            return;
        }
        capturedBlurVmRef = new WeakReference<>(vm);
        capturedBlurCtxHash = ctxHash;
        if (capturedBlurSetAlphaMethod == null) {
            try {
                Method m = vm.getClass().getDeclaredMethod("q", float.class, int.class);
                m.setAccessible(true);
                capturedBlurSetAlphaMethod = m;
            } catch (Throwable ignored) {
            }
        }
    }

    private static void ensureCapturedBlurFromRoot(View container) {
        if (capturedBlurViewRef != null && capturedBlurViewRef.get() != null
                && capturedBlurVmRef != null && capturedBlurVmRef.get() != null) {
            return;
        }
        View root = (container != null) ? container.getRootView() : null;
        if (!(root instanceof ViewGroup rootVg) || capturedBlurViewClass == null) {
            return;
        }
        int count = rootVg.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = rootVg.getChildAt(i);
            if (child == null) {
                continue;
            }
            if (capturedBlurViewClass.isInstance(child)) {
                capturedBlurViewRef = new WeakReference<>(child);
                Object vm = Refl.callQuiet(child, "getCapturedBlurViewModel");
                if (vm != null) {
                    bindCapturedBlurVm(vm, child.getContext().hashCode());
                }
                return;
            }
            if (child instanceof ViewGroup vg) {
                int subCount = vg.getChildCount();
                for (int j = 0; j < subCount; j++) {
                    View sub = vg.getChildAt(j);
                    if (sub != null && capturedBlurViewClass.isInstance(sub)) {
                        capturedBlurViewRef = new WeakReference<>(sub);
                        Object vm = Refl.callQuiet(sub, "getCapturedBlurViewModel");
                        if (vm != null) {
                            bindCapturedBlurVm(vm, sub.getContext().hashCode());
                        }
                        return;
                    }
                }
            }
        }
    }

    private static boolean applyWallpaperBlurAlpha(View container, float wpAlpha) {
        ensureCapturedBlurFromRoot(container);
        View blurView = (capturedBlurViewRef != null) ? capturedBlurViewRef.get() : null;
        Object vm = (capturedBlurVmRef != null) ? capturedBlurVmRef.get() : null;
        if (!weOwnCapturedBlur) {
            if (blurView != null && blurView.getAlpha() > 0.05f) {
                return false;
            }
            if (blurView == null && vm != null) {
                Object curObj = Refl.getQuiet(vm, "r");
                if (curObj instanceof Number n && n.floatValue() > 0.05f) {
                    return false;
                }
            }
            weOwnCapturedBlur = true;
        }
        if (Math.abs(wpAlpha - lastCapturedBlurAlpha) >= 0.015f || wpAlpha >= 0.99f) {
            if (vm != null && capturedBlurSetAlphaMethod != null) {
                try {
                    capturedBlurSetAlphaMethod.invoke(vm, wpAlpha, capturedBlurCtxHash);
                } catch (Throwable ignored) {
                }
            }
            if (blurView != null) {
                blurView.setAlpha(wpAlpha);
            }
            lastCapturedBlurAlpha = wpAlpha;
        }
        return true;
    }

    private static void preApplyCloseBlur(Object player) {
        if (nativeBlurAnimatorPresent || player == null) {
            return;
        }
        lastTransitionWasOpening = false;
        MAIN_HANDLER.removeCallbacks(FOCUS_CLEAR_WATCHDOG);
        MAIN_HANDLER.removeCallbacks(CLEAR_BLUR_WATCHDOG);
        MAIN_HANDLER.postDelayed(CLEAR_BLUR_WATCHDOG, 750L);

        View container = asView(Refl.call(player, "getContainerView"));
        if (container != null) {
            applyWallpaperBlurAlpha(container, 1.0f);
        }
    }

    private static void updateOneUi7BackdropBlur(
            Object player, double amount, boolean opening) {
        if (nativeBlurAnimatorPresent || player == null) {
            return;
        }
        lastTransitionWasOpening = opening;
        MAIN_HANDLER.removeCallbacks(FOCUS_CLEAR_WATCHDOG);
        if (amount <= 0.02) {
            if (!opening) {
                clearOneUi7BackdropBlur();
            }
            return;
        }
        View container = asView(Refl.call(player, "getContainerView"));
        if (container == null) {
            return;
        }
        MAIN_HANDLER.removeCallbacks(CLEAR_BLUR_WATCHDOG);
        if (!opening) {
            MAIN_HANDLER.postDelayed(CLEAR_BLUR_WATCHDOG, 750L);
        }
        applyWallpaperBlurAlpha(container, (float) clamp(amount, 0.0, 1.0));
    }

    private static void clearOneUi7BackdropBlur() {
        MAIN_HANDLER.removeCallbacks(CLEAR_BLUR_WATCHDOG);
        MAIN_HANDLER.removeCallbacks(FOCUS_CLEAR_WATCHDOG);
        lastTransitionWasOpening = false;
        if (weOwnCapturedBlur) {
            Object vm = (capturedBlurVmRef != null) ? capturedBlurVmRef.get() : null;
            if (vm != null && capturedBlurSetAlphaMethod != null) {
                try {
                    capturedBlurSetAlphaMethod.invoke(vm, 0.0f, capturedBlurCtxHash);
                } catch (Throwable ignored) {
                }
            }
            View blurView = (capturedBlurViewRef != null) ? capturedBlurViewRef.get() : null;
            if (blurView != null) {
                blurView.setAlpha(0.0f);
            }
            weOwnCapturedBlur = false;
            lastCapturedBlurAlpha = -1.0f;
        }
    }

    private static boolean isAnyOpenFolderVisible() {
        synchronized (OPEN_FOLDER_INSTANCES) {
            for (View v : OPEN_FOLDER_INSTANCES.keySet()) {
                if (v != null
                        && v.isAttachedToWindow()
                        && v.getVisibility() == View.VISIBLE
                        && v.getAlpha() > 0.05f) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean getBoolQuiet(Object obj, String method, boolean fallback) {
        Object res = Refl.callQuiet(obj, method);
        return (res instanceof Boolean b) ? b : fallback;
    }

    private static boolean getBool(Object obj, String method, boolean fallback) {
        Object res = Refl.call(obj, method);
        return (res instanceof Boolean b) ? b : fallback;
    }

    private static int getInt(Object obj, String method, int fallback) {
        Object res = Refl.call(obj, method);
        return (res instanceof Number n) ? n.intValue() : fallback;
    }

    private static float getFloat(Object obj, String method, float fallback) {
        Object res = Refl.call(obj, method);
        return (res instanceof Number n) ? n.floatValue() : fallback;
    }

    private static int clampInt(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    private static float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }

    private static double clamp(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }
}
