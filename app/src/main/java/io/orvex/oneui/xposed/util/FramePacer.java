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

/**
 * Display-timestamp frame pacer ported from CherryPick Icons (CPI-Kostubet-Edition).
 *
 * <p>Uses nanosecond display timestamps with a 0.5 ms VSync jitter tolerance, avoiding
 * millisecond rounding that drops every other frame, preventing catch-up bursts after
 * pauses, and aligning high-refresh (150-240 Hz) sampling to even display frame multiples.
 */
public final class FramePacer {
    public static final long VSYNC_TOLERANCE_NS = 500_000L;
    private static final long ONE_SECOND_NS = 1_000_000_000L;

    private long next = 0L;
    private long period = 0L;
    private int lastFps = -1;
    private float lastRefreshHz = 0.0f;

    public void reset() {
        next = 0L;
    }

    public boolean ready(long timeNs, int fps) {
        return ready(timeNs, fps, 0.0f);
    }

    public boolean ready(long timeNs, int fps, float refreshHz) {
        if (fps != lastFps || Float.compare(refreshHz, lastRefreshHz) != 0) {
            period = intervalNs(fps, refreshHz);
            lastFps = fps;
            lastRefreshHz = refreshHz;
            next = 0L;
        }
        if (timeNs + VSYNC_TOLERANCE_NS < next) {
            return false;
        }
        next = (next == 0L || (timeNs - next) > period)
                ? (timeNs + period)
                : (next + period);
        return true;
    }

    public long currentPeriodNs() {
        return period;
    }

    public static long intervalNs(int fps, float refreshHz) {
        int cap = Math.max(1, Math.min(240, fps));
        if (Float.isNaN(refreshHz) || refreshHz < 150.0f || refreshHz > 240.0f) {
            return ONE_SECOND_NS / cap;
        }
        double steps = Math.max(1.0, Math.ceil(((double) refreshHz / (double) cap) - 0.001));
        return Math.round((1_000_000_000.0 * steps) / (double) refreshHz);
    }
}
