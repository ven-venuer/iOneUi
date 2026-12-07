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
 * Exact 1:1 Java port of ba31k's v1.5.2 {@code Ba31kGenieMotion} row-spring model
 * from CherryPick Icons / CPI-Kostubet-Edition.
 */
public final class Ba31kGenieMotion {
    private final Spring bounds = new Spring();
    private final Spring[] rows = new Spring[] { new Spring(), new Spring(), new Spring() };
    private long lastTime = Long.MIN_VALUE;
    private double nominalDirection = 0.0;
    private double destination = 0.0;
    private double furthest = 0.0;

    public synchronized void onSwipeRelease() {
        nominalDirection = 1.0;
        destination = 1.0;
        furthest = bounds.position;
    }

    /** Aligns all spring axes cleanly to live finger-drag position without velocity whip. */
    public synchronized void syncToPosition(double minimized, long now) {
        double clamped = clamp(minimized, 0.0, 1.0);
        bounds.reset(clamped);
        for (Spring spring : rows) {
            spring.reset(clamped);
        }
        lastTime = now;
        furthest = clamped;
    }

    public synchronized AppWindowDeformation sample(
            double openFraction,
            double iconLeft,
            double iconWidth,
            double iconRow,
            double strength,
            double response,
            double damping,
            double initialVelocity,
            boolean opening,
            long now) {
        return sample(
                openFraction,
                iconLeft,
                iconWidth,
                iconRow,
                strength,
                response,
                damping,
                initialVelocity,
                opening,
                now,
                1.0 / 120.0);
    }

    public synchronized AppWindowDeformation sample(
            double openFraction,
            double iconLeft,
            double iconWidth,
            double iconRow,
            double strength,
            double response,
            double damping,
            double initialVelocity,
            boolean opening,
            long now,
            double nominalFrameDt) {
        if (!Double.isFinite(openFraction)
                || !Double.isFinite(iconLeft)
                || !Double.isFinite(iconWidth)
                || !Double.isFinite(iconRow)
                || strength <= 0.0) {
            return null;
        }
        double minimized = 1.0 - clamp(openFraction, 0.0, 1.0);
        double elapsed = (lastTime == Long.MIN_VALUE)
                ? Double.POSITIVE_INFINITY
                : ((now - lastTime) * 1e-9);
        if (elapsed < 0.0) {
            return null;
        }
        boolean fresh = elapsed > 0.25;
        lastTime = now;
        double nominal = opening ? 0.0 : 1.0;
        if (fresh || nominal != nominalDirection) {
            nominalDirection = nominal;
            destination = nominal;
            furthest = minimized;
        } else {
            double direction = (destination == 0.0) ? -1.0 : 1.0;
            if ((minimized - furthest) * direction >= 0.0) {
                furthest = minimized;
            } else if (Math.abs(minimized - furthest) > 0.025
                    && minimized >= 0.02
                    && minimized <= 0.98) {
                destination = 1.0 - destination;
                furthest = minimized;
            }
        }
        if (fresh) {
            double start = (Math.abs(minimized - destination) < 0.002)
                    ? destination
                    : (1.0 - destination);
            bounds.reset(start);
            for (Spring spring : rows) {
                spring.reset(start);
                spring.velocity = (destination - start) * (initialVelocity - 1.0) / response;
            }
        }

        double safeNominal = (Double.isFinite(nominalFrameDt) && nominalFrameDt > 0.0)
                ? clamp(nominalFrameDt, 1.0 / 240.0, 1.0 / 24.0)
                : (1.0 / 120.0);
        double dt = fresh ? safeNominal : Math.min(elapsed, 0.05);
        double direction = (destination == 0.0) ? -1.0 : 1.0;
        boolean cropTrails = (minimized - bounds.position) * direction < -0.018
                && bounds.velocity * direction >= -0.001
                && Math.abs(minimized - destination) >= 0.001;
        double step = followCrop(minimized, direction, response, damping, dt, fresh);
        bounds.advance(destination, response, damping, step);
        if (cropTrails) {
            bounds.position = minimized;
        }
        double y = clamp(iconRow, -1.0, 1.0);
        double bias = (y < 0.0) ? (0.75 * y) : y;
        for (int index = 0; index < rows.length; index++) {
            Spring spring = rows[index];
            double row = index * 0.5;
            double weight = (bias >= 0.0) ? Math.sqrt(row) : (1.0 - Math.sqrt(1.0 - row));
            double ratio = 1.0 + 0.5 * direction * bias * (1.0 - 2.0 * weight);
            spring.advance(destination, response * ratio, damping, step);
        }

        double openFractionNow = 1.0 - minimized;
        double calibration = 0.86 - 0.42 * ease((openFractionNow - 0.34) / 0.55);
        double gain = strength
                * calibration
                * ease(minimized / 0.035)
                * ease(openFractionNow / 0.06);
        if (gain == 0.0) {
            return null;
        }

        double b = clamp(bounds.position, 0.0, 1.0);
        double minScale = clamp(iconWidth / 0.4, 0.05, 0.95);
        double counterScale = (1.0 - b + minScale * b) / (1.0 - b + 0.4 * minScale * b);
        double anchor = (clamp(iconLeft, 0.0, 1.0) - 0.5) * 0.6;
        double center = rows[1].position;
        double top = rows[0].position;
        double bottom = rows[2].position;
        double topInset = clamp(gain * 0.3 * counterScale * (top - b), -0.18, 0.18);
        double bottomInset = clamp(gain * 0.3 * counterScale * (bottom - b), -0.18, 0.18);
        double centerShift = (center - b) * anchor;
        double topShift = clamp(
                gain * (centerShift + counterScale * (top - center) * anchor), -0.24, 0.24);
        double bottomShift = clamp(
                gain * (centerShift + counterScale * (bottom - center) * anchor), -0.24, 0.24);
        double maxAbs = Math.max(
                Math.max(Math.abs(topInset), Math.abs(bottomInset)),
                Math.max(Math.abs(topShift), Math.abs(bottomShift)));
        if (maxAbs < 0.0002) {
            return null;
        }
        return new AppWindowDeformation(
                (float) topInset,
                (float) -bottomInset,
                (float) (1.0 - 2.0 * topInset),
                (float) (1.0 - 2.0 * bottomInset),
                (float) (0.5 + topShift),
                (float) (0.5 + bottomShift));
    }

    private double followCrop(
            double measured,
            double direction,
            double response,
            double damping,
            double dt,
            boolean fresh) {
        if (Math.abs(measured - destination) < 0.001 || bounds.velocity * direction < -0.001) {
            return dt;
        }
        double distance = (measured - bounds.position) * direction;
        if (distance <= 0.0) {
            return (distance > -0.018) ? 0.0 : dt;
        }
        double low = 0.0;
        double high = fresh ? (3.0 * response) : Math.max(0.10, 4.0 * dt);
        if ((bounds.evaluate(destination, response, damping, high) - measured) * direction < 0.0) {
            return dt;
        }
        for (int i = 0; i < 14; i++) {
            double at = (low + high) * 0.5;
            if ((bounds.evaluate(destination, response, damping, at) - measured) * direction < 0.0) {
                low = at;
            } else {
                high = at;
            }
        }
        return (low + high) * 0.5;
    }

    public static double ease(double value) {
        double t = clamp(value, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    public static float droplet(double fraction, boolean opening, double strength) {
        double phase = opening ? fraction : (1.0 - fraction);
        double hold = opening ? 0.12 : 0.17;
        return (float) (strength * ease(phase / 0.06) * (1.0 - ease((phase - hold) / 0.40)));
    }

    public static double backdrop(double openFraction, boolean opening) {
        double progress = opening ? openFraction : (1.0 - openFraction);
        double appear = opening ? 0.16 : 0.22;
        double disappear = opening ? 0.10 : 0.20;
        return ease(progress / appear) * ease((1.0 - progress) / disappear);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public static final class Spring {
        double position = 0.0;
        double velocity = 0.0;
        private double evaluatedVelocity = 0.0;

        void reset(double value) {
            position = value;
            velocity = 0.0;
        }

        double evaluate(double target, double response, double damping, double seconds) {
            double omega = (2.0 * Math.PI) / response;
            double displacement = position - target;
            double decayRate = omega * damping;
            if (damping > 1.0) {
                double root = omega * Math.sqrt(damping * damping - 1.0);
                double slow = root - decayRate;
                double fast = -root - decayRate;
                double slowStart = (velocity - fast * displacement) / (slow - fast);
                double a = slowStart * Math.exp(slow * seconds);
                double b = (displacement - slowStart) * Math.exp(fast * seconds);
                evaluatedVelocity = slow * a + fast * b;
                return target + a + b;
            }
            double decay = Math.exp(-decayRate * seconds);
            double impulse = velocity + decayRate * displacement;
            double rate = omega * Math.sqrt(1.0 - damping * damping);
            double sine = (rate < 1e-6) ? seconds : (Math.sin(rate * seconds) / rate);
            double cosine = Math.cos(rate * seconds);
            double next = displacement * cosine + impulse * sine;
            evaluatedVelocity =
                    (impulse * cosine - displacement * rate * rate * sine - decayRate * next)
                            * decay;
            return target + next * decay;
        }

        void advance(double target, double response, double damping, double seconds) {
            position = evaluate(target, response, damping, seconds);
            velocity = evaluatedVelocity;
        }
    }
}
