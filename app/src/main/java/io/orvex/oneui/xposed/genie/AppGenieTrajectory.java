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
package io.orvex.oneui.xposed.genie;

/**
 * Exact 1:1 Java port of CherryPick Icons 0.3.20-dev's {@code AppGenieTrajectory}.
 * Follows native resize progress, including a gesture reversed before reaching either endpoint.
 */
public final class AppGenieTrajectory {
    public static final class Position {
        public final float x;
        public final float y;
        public final float blend;

        public Position(float x, float y, float blend) {
            this.x = x;
            this.y = y;
            this.blend = blend;
        }
    }

    private float initial = Float.NaN;
    private boolean lastOpening;
    private boolean hasLastOpening;

    public void reset() {
        initial = Float.NaN;
        hasLastOpening = false;
    }

    public Position sample(float progress, boolean opening) {
        if (!Float.isFinite(progress) || progress < 0.0f || progress > 1.0f) {
            return null;
        }
        if (Float.isNaN(initial) || (hasLastOpening && opening != lastOpening)) {
            initial = progress;
        }
        lastOpening = opening;
        hasLastOpening = true;
        float distance = opening ? (1.0f - initial) : initial;
        float travel = opening ? (progress - initial) : (initial - progress);
        float release = smooth(travel / Math.max(0.01f, distance * 0.18f));
        float handoff = smooth((opening ? (1.0f - progress) : progress) / 0.28f);
        return new Position(curve(progress, 0.68f), curve(progress, 0.52f), release * handoff);
    }

    private static float smooth(float progress) {
        float t = Math.max(0.0f, Math.min(1.0f, progress));
        return t * t * (3.0f - 2.0f * t);
    }

    private static float curve(float progress, float power) {
        float join = 0.08f;
        if (progress >= join) {
            return (float) Math.pow(progress, power);
        }
        float t = progress / join;
        float value = (float) Math.pow(join, power);
        return value * ((3.0f - power) * t * t + (power - 2.0f) * t * t * t);
    }
}
