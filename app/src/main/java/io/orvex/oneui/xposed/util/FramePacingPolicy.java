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
package io.orvex.oneui.xposed.util;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Display;
import io.orvex.oneui.settings.ModulePrefs;
import io.orvex.oneui.xposed.XLog;

/**
 * Runtime display refresh-rate, power-saver, and thermal policy modeled on
 * CherryPick Icons (CPI-Kostubet-Edition)'s {@code PerformancePolicy}.
 *
 * <p>Limits heavy background/layer capture sampling while keeping native window
 * animations aligned with the active display refresh rate.
 */
public final class FramePacingPolicy {
    private static volatile float displayHz = 0.0f;
    private static volatile boolean powerSaveMode = false;
    private static volatile int thermalStatus = 0;

    private static DisplayManager displayManager;
    private static boolean watchingDisplay = false;
    private static boolean boundPower = false;

    private static final DisplayManager.DisplayListener DISPLAY_LISTENER =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                    if (displayId == Display.DEFAULT_DISPLAY) {
                        readRefreshRate();
                    }
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                    if (displayId == Display.DEFAULT_DISPLAY) {
                        displayHz = 0.0f;
                    }
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId == Display.DEFAULT_DISPLAY) {
                        readRefreshRate();
                    }
                }
            };

    private FramePacingPolicy() {
    }

    /** Ensures display, power-saver, and thermal listeners are registered inside a hooked process. */
    public static void ensureInitialized() {
        if (watchingDisplay && boundPower) {
            return;
        }
        Context ctx = resolveCurrentApplication();
        if (ctx != null) {
            init(ctx);
        }
    }

    /** Registers display, power-saver, and thermal tracking for the given context. */
    public static synchronized void init(Context context) {
        if (context == null) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        if (appCtx == null) {
            appCtx = context;
        }

        if (!watchingDisplay) {
            try {
                DisplayManager dm = appCtx.getSystemService(DisplayManager.class);
                if (dm != null) {
                    displayManager = dm;
                    dm.registerDisplayListener(DISPLAY_LISTENER, new Handler(Looper.getMainLooper()));
                    watchingDisplay = true;
                    readRefreshRate();
                }
            } catch (Throwable t) {
                XLog.d("FramePacingPolicy display tracking unavailable: " + t.getMessage());
            }
        }

        if (!boundPower) {
            boundPower = true;
            try {
                final PowerManager power = appCtx.getSystemService(PowerManager.class);
                if (power != null) {
                    powerSaveMode = power.isPowerSaveMode();
                    thermalStatus = power.getCurrentThermalStatus();
                    appCtx.registerReceiver(
                            new BroadcastReceiver() {
                                @Override
                                public void onReceive(Context c, Intent intent) {
                                    try {
                                        powerSaveMode = power.isPowerSaveMode();
                                    } catch (Throwable ignored) {
                                    }
                                }
                            },
                            new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                            Context.RECEIVER_NOT_EXPORTED);
                    power.addThermalStatusListener(
                            appCtx.getMainExecutor(),
                            nextStatus -> thermalStatus = nextStatus);
                }
            } catch (Throwable t) {
                XLog.d("FramePacingPolicy power/thermal tracking unavailable: " + t.getMessage());
            }
            XLog.i("FramePacingPolicy initialized: " + describe());
        }
    }

    private static void readRefreshRate() {
        try {
            DisplayManager dm = displayManager;
            Display d = (dm != null) ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
            float rate = (d != null) ? d.getRefreshRate() : 0.0f;
            displayHz = (!Float.isNaN(rate) && rate >= 1.0f && rate <= 240.0f) ? rate : 0.0f;
        } catch (Throwable ignored) {
            displayHz = 0.0f;
        }
    }

    private static Context resolveCurrentApplication() {
        try {
            return (Context) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication")
                    .invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isEnabled() {
        return ModulePrefs.isFramePacingEnabled();
    }

    public static boolean isHighRefreshPacingEnabled() {
        return isEnabled() && ModulePrefs.isHighRefreshPacingEnabled();
    }

    public static boolean isThermalThrottleEnabled() {
        return isEnabled() && ModulePrefs.isThermalPacingEnabled();
    }

    public static float getDisplayHz() {
        return displayHz;
    }

    public static int getRefreshLimit() {
        float hz = displayHz;
        return (hz > 0.0f) ? Math.max(1, Math.round(hz)) : 120;
    }

    /**
     * Returns the display refresh rate to pass to {@link FramePacer#ready(long, int, float)}
     * when high-refresh even-interval cadence (150-240 Hz) is active, or {@code 0f} otherwise.
     */
    public static float getCapturePacingHz() {
        return isHighRefreshPacingEnabled() ? displayHz : 0.0f;
    }

    /** Native display rate for window/icon animations ("Window animations follow the system rate"). */
    public static int getAnimationFps() {
        return getRefreshLimit();
    }

    /** Glass / rendering refresh limit capped at 120 FPS (exact CPI PerformancePolicy.glassFps). */
    public static int getGlassFps() {
        return Math.min(120, getRefreshLimit());
    }

    /**
     * Heavy SurfaceFlinger / layer capture rate, throttled to 30 FPS under severe thermal load
     * and 45 FPS in Power Saver mode (exact CPI PerformancePolicy.captureFps).
     */
    public static int getCaptureFps() {
        int base = getGlassFps();
        if (!isThermalThrottleEnabled()) {
            return Math.max(1, base);
        }
        int thermalCap;
        if (thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
            thermalCap = 30;
        } else if (powerSaveMode) {
            thermalCap = 45;
        } else {
            thermalCap = 120;
        }
        return Math.max(1, Math.min(base, thermalCap));
    }

    /** Nominal single-frame duration in seconds for fresh spring integration steps. */
    public static double getNominalFrameDtSec() {
        if (!isEnabled() || displayHz <= 0.0f) {
            return 1.0 / 120.0;
        }
        int hz = Math.max(24, Math.min(240, getRefreshLimit()));
        return 1.0 / (double) hz;
    }

    /** Display-aware frame cap (ms) for jank time dilation in AnimationSmoothnessHooks. */
    public static long getAdaptiveFrameCapMs(long fallbackCapMs) {
        if (!isEnabled() || displayHz <= 0.0f) {
            return fallbackCapMs;
        }
        return computeJankFrameCapMs(getRefreshLimit(), fallbackCapMs);
    }

    /** Pure calculation helper for display-aware jank frame cap (unit-testable). */
    public static long computeJankFrameCapMs(int refreshLimitHz, long fallbackCapMs) {
        if (refreshLimitHz <= 0) {
            return fallbackCapMs;
        }
        int hz = Math.max(24, Math.min(240, refreshLimitHz));
        double periodMs = 1000.0 / (double) hz;
        long adaptive = Math.max(7L, (long) Math.ceil(periodMs + 1.5));
        return Math.min(fallbackCapMs, adaptive);
    }

    public static String describe() {
        return "displayHz="
                + displayHz
                + ", refreshLimit="
                + getRefreshLimit()
                + ", enabled="
                + isEnabled()
                + ", highRefresh="
                + isHighRefreshPacingEnabled()
                + ", captureFps="
                + getCaptureFps()
                + ", saver="
                + powerSaveMode
                + ", thermal="
                + thermalStatus;
    }
}
