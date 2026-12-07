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
 * Exact 1:1 Java port of CherryPick Icons 0.3.20-dev's {@code AppGenieMotion}
 * coupled 4-axis spring and projection equations.
 */
public final class AppGenieMotion {
    private final Axis bounds = new Axis();
    private final Axis[] rows = new Axis[] { new Axis(), new Axis(), new Axis() };
    private long lastFrame = 0L;
    private double lastTarget = Double.NaN;
    private double lastMeasured = Double.NaN;
    private double directionAnchor = Double.NaN;
    private boolean nominalOpening = false;

    private static final class Axis {
        double position = 0.0;
        double velocity = 0.0;
        double evaluatedVelocity = 0.0;

        double evaluate(double target, double frequency, double damping, double dt) {
            double displacement = position - target;
            if (damping == 1.0) {
                double impulse = velocity + frequency * displacement;
                double decay = Math.exp(-frequency * dt);
                evaluatedVelocity = (velocity - frequency * impulse * dt) * decay;
                return target + (displacement + impulse * dt) * decay;
            }
            double root = Math.sqrt(damping * damping - 1.0);
            double slow = (root - damping) * frequency;
            double fast = -(root + damping) * frequency;
            double slowStart = (velocity - fast * displacement) / (slow - fast);
            double slowPart = slowStart * Math.exp(slow * dt);
            double fastPart = (displacement - slowStart) * Math.exp(fast * dt);
            evaluatedVelocity = slow * slowPart + fast * fastPart;
            return target + slowPart + fastPart;
        }

        void advance(double target, double frequency, double damping, double dt) {
            position = evaluate(target, frequency, damping, dt);
            velocity = evaluatedVelocity;
        }

        void reset(double value) {
            position = value;
            velocity = 0.0;
        }

        void pin(double value) {
            position = value;
        }
    }

    public synchronized void onSwipeRelease() {
        nominalOpening = false;
        lastTarget = 1.0;
        directionAnchor = bounds.position;
    }

    /** Aligns all spring axes cleanly to live finger-drag position without velocity whip. */
    public synchronized void syncToPosition(double minimized, long frameTime) {
        double clamped = clamp(minimized, 0.0, 1.0);
        bounds.reset(clamped);
        for (Axis rowAxis : rows) {
            rowAxis.reset(clamped);
        }
        lastFrame = frameTime;
        lastMeasured = clamped;
        directionAnchor = clamped;
    }

    public synchronized AppWindowDeformation update(
            double minimized,
            double iconLeft,
            double iconWidth,
            double screenY,
            double intensity,
            boolean opening,
            double openResponse,
            double closeResponse,
            double damping,
            long frameTime) {
        return update(
                minimized,
                iconLeft,
                iconWidth,
                screenY,
                intensity,
                opening,
                openResponse,
                closeResponse,
                damping,
                frameTime,
                1.0 / 120.0);
    }

    public synchronized AppWindowDeformation update(
            double minimized,
            double iconLeft,
            double iconWidth,
            double screenY,
            double intensity,
            boolean opening,
            double openResponse,
            double closeResponse,
            double damping,
            long frameTime,
            double nominalFrameDt) {
        long elapsed = frameTime - lastFrame;
        boolean fresh = (lastFrame == 0L || elapsed > 250_000_000L);
        double safeNominal = (Double.isFinite(nominalFrameDt) && nominalFrameDt > 0.0)
                ? clamp(nominalFrameDt, 1.0 / 240.0, 1.0 / 24.0)
                : (1.0 / 120.0);
        double dt = fresh ? safeNominal : clamp(elapsed * 1e-9, 0.0, 0.05);
        double target = targetForBounds(minimized, opening, fresh);
        if (fresh) {
            double initial = (Math.abs(minimized - target) < 0.001) ? target : (1.0 - target);
            bounds.reset(initial);
            for (Axis rowAxis : rows) {
                rowAxis.reset(initial);
            }
        }
        if (fresh || target != lastTarget || minimized != lastMeasured || dt >= 0.003) {
            lastFrame = frameTime;
            lastTarget = target;
            lastMeasured = minimized;
            double frequency = (2.0 * Math.PI) / (target == 0.0 ? openResponse : closeResponse);
            double direction = (target == 0.0) ? -1.0 : 1.0;
            boolean trailingCrop = !fresh
                    && Math.abs(minimized - target) >= 0.001
                    && bounds.velocity * direction >= -0.001
                    && (minimized - bounds.position) * direction <= -0.02;
            double step = followBounds(minimized, target, direction, frequency, damping, dt, fresh);
            bounds.advance(target, frequency, damping, step);
            if (trailingCrop) {
                bounds.pin(minimized);
            }
            double y = clamp(screenY, -1.0, 1.0);
            double bias = (y < 0.0) ? (0.75 * y) : y;
            for (int index = 0; index < rows.length; index++) {
                Axis axis = rows[index];
                double row = index * 0.5;
                double weight = (bias >= 0.0) ? Math.sqrt(row) : (1.0 - Math.sqrt(1.0 - row));
                double responseRatio = 1.0 + 0.5 * bias * direction * (1.0 - 2.0 * weight);
                axis.advance(target, frequency / responseRatio, damping, step);
            }
        }
        return (intensity > 0.0) ? project(iconLeft, iconWidth, intensity) : null;
    }

    private double targetForBounds(double measured, boolean opening, boolean fresh) {
        if (fresh || opening != nominalOpening) {
            nominalOpening = opening;
            directionAnchor = measured;
            return opening ? 0.0 : 1.0;
        }
        if (lastTarget == 0.0) {
            directionAnchor = Math.min(directionAnchor, measured);
            if (measured - directionAnchor > 0.018 && measured > 0.025) {
                directionAnchor = measured;
                return 1.0;
            }
        } else {
            directionAnchor = Math.max(directionAnchor, measured);
            if (directionAnchor - measured > 0.018 && measured < 0.975) {
                directionAnchor = measured;
                return 0.0;
            }
        }
        return lastTarget;
    }

    private double followBounds(
            double measured,
            double target,
            double direction,
            double frequency,
            double damping,
            double dt,
            boolean fresh) {
        if (Math.abs(measured - target) < 0.001 || bounds.velocity * direction < -0.001) {
            return dt;
        }
        double distance = (measured - bounds.position) * direction;
        if (distance <= 0.0) {
            return (distance > -0.02) ? 0.0 : dt;
        }

        double high = fresh ? (24.0 / frequency) : Math.max(0.1, 4.0 * dt);
        if ((bounds.evaluate(target, frequency, damping, high) - measured) * direction < 0.0) {
            return dt;
        }
        double low = 0.0;
        double time = clamp(dt, low, high);
        for (int i = 0; i < 8; i++) {
            double error = (bounds.evaluate(target, frequency, damping, time) - measured) * direction;
            if (Math.abs(error) < 8e-5) {
                return time;
            }
            if (error < 0.0) {
                low = time;
            } else {
                high = time;
            }
            double velocity = bounds.evaluatedVelocity * direction;
            double candidate = (velocity > 0.0) ? (time - error / velocity) : Double.NaN;
            time = (candidate > low && candidate < high) ? candidate : ((low + high) * 0.5);
        }
        return time;
    }

    private AppWindowDeformation project(double iconLeft, double iconWidth, double intensity) {
        double progress = clamp(bounds.position, 0.0, 1.0);
        double remaining = 1.0 - progress;
        double minimized = clamp(iconWidth / 0.4, 0.05, 0.95) * progress;
        double scale = (remaining + minimized) / (remaining + 0.4 * minimized);
        double center = rows[1].position;
        double top = rows[0].position;
        double bottom = rows[2].position;
        double anchor = (clamp(iconLeft, 0.0, 1.0) - 0.5) * 0.6;
        double shift = (center - progress) * anchor;
        double topOffset = intensity * 0.3 * scale * (top - progress);
        double bottomOffset = -intensity * 0.3 * scale * (bottom - progress);
        double topCenter = intensity * (shift + (top - center) * scale * anchor);
        double bottomCenter = intensity * (shift + (bottom - center) * scale * anchor);
        double maxAbs = Math.max(
                Math.max(Math.abs(topOffset), Math.abs(bottomOffset)),
                Math.max(Math.abs(topCenter), Math.abs(bottomCenter)));
        if (maxAbs < 2e-5) {
            return null;
        }
        return new AppWindowDeformation(
                (float) topOffset,
                (float) bottomOffset,
                (float) Math.max(0.2, 1.0 - 2.0 * topOffset),
                (float) Math.max(0.2, 1.0 + 2.0 * bottomOffset),
                (float) (0.5 + topCenter),
                (float) (0.5 + bottomCenter));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
