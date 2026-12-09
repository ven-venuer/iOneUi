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

import android.view.animation.PathInterpolator;

/**
 * Exact analytical spring {@link Interpolator} matching CherryPick Icons 0.3.20-dev's
 * {@code CustomRectFSpringAnim} critically-damped spring and ba31k's underdamped/overdamped
 * row-spring timeline so One UI 9's {@code ValueBaseCalculator} advances window bounds on
 * the exact same physical curve as ColorOS.
 */
public final class CpiSpringInterpolator extends PathInterpolator {
    private static final double SETTLE_OMEGA_T = 9.23;

    private final double response;
    private final double damping;
    private final double initialVelocity;
    private final double durationSec;
    private final double endNormalization;

    private CpiSpringInterpolator(
            double response, double damping, double initialVelocity, double durationSec) {
        super(0.0f, 0.0f, 1.0f, 1.0f);
        this.response = Math.max(0.05, response);
        this.damping = Math.max(0.25, damping);
        this.initialVelocity = initialVelocity;
        this.durationSec = Math.max(0.08, durationSec);
        double rawEnd = evaluateRaw(this.durationSec);
        this.endNormalization = (Math.abs(rawEnd) > 1e-6) ? (1.0 / rawEnd) : 1.0;
    }

    public static CpiSpringInterpolator forCpiGenie(double response) {
        double safeResponse = Math.max(0.05, response);
        double omega = (2.0 * Math.PI) / safeResponse;
        double durationSec = SETTLE_OMEGA_T / omega;
        return new CpiSpringInterpolator(safeResponse, 1.0, 1.0, durationSec);
    }

    public static CpiSpringInterpolator forBa31k(
            double response, double damping, double initialVelocity) {
        double safeResponse = Math.max(0.05, response);
        double safeDamping = Math.max(0.35, damping);
        double omega = (2.0 * Math.PI) / safeResponse;
        double decayFactor = Math.min(1.0, safeDamping);
        double durationSec = SETTLE_OMEGA_T / (omega * decayFactor);
        return new CpiSpringInterpolator(safeResponse, safeDamping, initialVelocity, durationSec);
    }

    public long getDurationMs() {
        return Math.max(120L, Math.round(durationSec * 1000.0));
    }

    @Override
    public float getInterpolation(float input) {
        if (input <= 0.0f) {
            return 0.0f;
        }
        if (input >= 1.0f) {
            return 1.0f;
        }
        double t = input * durationSec;
        double val = evaluateRaw(t) * endNormalization;
        if (!Double.isFinite(val)) {
            return input;
        }
        if (val < 0.0) {
            return 0.0f;
        }
        if (val > 1.0) {
            return 1.0f;
        }
        return (float) val;
    }

    private double evaluateRaw(double seconds) {
        double omega = (2.0 * Math.PI) / response;
        double displacement = -1.0; // start = 0.0, target = 1.0
        double v0 = (initialVelocity - 1.0) / response;

        if (Math.abs(damping - 1.0) < 1e-5) {
            double impulse = v0 + omega * displacement;
            double decay = Math.exp(-omega * seconds);
            return 1.0 + (displacement + impulse * seconds) * decay;
        }
        double decayRate = omega * damping;
        if (damping > 1.0) {
            double root = omega * Math.sqrt(damping * damping - 1.0);
            double slow = root - decayRate;
            double fast = -root - decayRate;
            double slowStart = (v0 - fast * displacement) / (slow - fast);
            double a = slowStart * Math.exp(slow * seconds);
            double b = (displacement - slowStart) * Math.exp(fast * seconds);
            return 1.0 + a + b;
        }
        double decay = Math.exp(-decayRate * seconds);
        double impulse = v0 + decayRate * displacement;
        double rate = omega * Math.sqrt(1.0 - damping * damping);
        double sine = (rate < 1e-6) ? seconds : (Math.sin(rate * seconds) / rate);
        double cosine = Math.cos(rate * seconds);
        double next = displacement * cosine + impulse * sine;
        return 1.0 + next * decay;
    }
}
