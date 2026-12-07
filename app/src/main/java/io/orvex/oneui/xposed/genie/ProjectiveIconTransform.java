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

import java.util.Arrays;

/**
 * Exact 1:1 Java port of CherryPick Icons 0.3.20-dev's {@code ProjectiveIconTransform}.
 * Computes {@code I^-1 * A * P * A^-1 * I}: the same world-space plane expressed
 * in each surface's local units.
 */
public final class ProjectiveIconTransform {
    private static final int[] INDICES = new int[] { 0, 1, 3, 4, 5, 7, 12, 13, 15 };

    public final float[] matrix = new float[16];
    private final double[] inverseApp = new double[9];
    private final double[] inverseIcon = new double[9];
    private final double[] app = new double[9];
    private final double[] icon = new double[9];
    private final double[] warp = new double[9];
    private final double[] first = new double[9];
    private final double[] world = new double[9];
    private final double[] local = new double[9];
    private final double[] output = new double[9];

    public boolean update(float[] iconMatrix, float[] appMatrix, float[] perspective) {
        if (iconMatrix == null
                || appMatrix == null
                || perspective == null
                || iconMatrix.length != 9
                || appMatrix.length != 9
                || perspective.length != 16) {
            return false;
        }
        for (int i = 0; i < 9; i++) {
            app[i] = appMatrix[i];
            icon[i] = iconMatrix[i];
        }
        if (!inverse(app, inverseApp) || !inverse(icon, inverseIcon)) {
            return false;
        }
        for (int i = 0; i < 9; i++) {
            warp[i] = perspective[INDICES[i]];
        }
        multiply(app, warp, first);
        multiply(first, inverseApp, world);
        multiply(inverseIcon, world, local);
        multiply(local, icon, output);
        for (double v : output) {
            if (!Double.isFinite(v)) {
                return false;
            }
        }
        Arrays.fill(matrix, 0.0f);
        matrix[10] = 1.0f;
        for (int i = 0; i < 9; i++) {
            matrix[INDICES[i]] = (float) output[i];
        }
        return true;
    }

    private static void multiply(double[] a, double[] b, double[] out) {
        for (int row = 0; row < 3; row++) {
            int r3 = row * 3;
            for (int col = 0; col < 3; col++) {
                out[r3 + col] =
                        a[r3] * b[col] + a[r3 + 1] * b[3 + col] + a[r3 + 2] * b[6 + col];
            }
        }
    }

    private static boolean inverse(double[] m, double[] out) {
        double a = m[0];
        double b = m[1];
        double c = m[2];
        double d = m[3];
        double e = m[4];
        double f = m[5];
        double g = m[6];
        double h = m[7];
        double i = m[8];
        double aa = e * i - f * h;
        double dd = f * g - d * i;
        double gg = d * h - e * g;
        double determinant = a * aa + b * dd + c * gg;
        if (!Double.isFinite(determinant) || Math.abs(determinant) < 1e-12) {
            return false;
        }
        out[0] = aa / determinant;
        out[1] = (c * h - b * i) / determinant;
        out[2] = (b * f - c * e) / determinant;
        out[3] = dd / determinant;
        out[4] = (a * i - c * g) / determinant;
        out[5] = (c * d - a * f) / determinant;
        out[6] = gg / determinant;
        out[7] = (b * g - a * h) / determinant;
        out[8] = (a * e - b * d) / determinant;
        for (double v : out) {
            if (!Double.isFinite(v)) {
                return false;
            }
        }
        return true;
    }

    /** An icon must not extrapolate a distant app plane into another workspace cell. */
    public static boolean bounded(
            float[] matrix, float left, float top, float width, float height) {
        if (matrix == null
                || matrix.length != 16
                || width <= 0.0f
                || height <= 0.0f
                || !AppWindowDeformation.allFinite(matrix)) {
            return false;
        }
        return valid(matrix, left, top, width, height)
                && valid(matrix, left + width, top, width, height)
                && valid(matrix, left, top + height, width, height)
                && valid(matrix, left + width, top + height, width, height)
                && valid(matrix, left + width * 0.5f, top + height * 0.5f, width, height);
    }

    private static boolean valid(
            float[] matrix, float x, float y, float width, float height) {
        float w = matrix[12] * x + matrix[13] * y + matrix[15];
        if (w < 0.15f) {
            return false;
        }
        float px = (matrix[0] * x + matrix[1] * y + matrix[3]) / w;
        float py = (matrix[4] * x + matrix[5] * y + matrix[7]) / w;
        return Float.isFinite(px)
                && Float.isFinite(py)
                && Math.abs(px - x) <= width * 0.6f
                && Math.abs(py - y) <= height * 0.6f;
    }
}
