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

import android.graphics.Matrix;
import android.graphics.Rect;

/**
 * Exact 1:1 Java port of CherryPick Icons 0.3.20-dev's {@code GenieIconProjection}
 * and {@code GenieTransitionLayers.SharedProjection}.
 */
public final class GenieIconProjection {
    public static final class SharedProjection {
        public final float[] perspective;
        public final float[] nativeMatrix;
        public final double openFraction;
        public final float nativeAlpha;

        public SharedProjection(
                float[] perspective,
                float[] nativeMatrix,
                double openFraction,
                float nativeAlpha) {
            this.perspective = perspective;
            this.nativeMatrix = nativeMatrix;
            this.openFraction = openFraction;
            this.nativeAlpha = nativeAlpha;
        }

        public float iconAlpha(float alpha) {
            return computeIconAlpha(openFraction, nativeAlpha, alpha);
        }

        public static float computeIconAlpha(
                double openFraction, float nativeAlpha, float alpha) {
            if (!Float.isFinite(nativeAlpha) || !Float.isFinite(alpha)) {
                return alpha;
            }
            double overlap = Ba31kGenieMotion.ease((openFraction - 0.16) / 0.29);
            double windowVisible = Ba31kGenieMotion.ease((nativeAlpha - 0.25) / 0.68);
            return (float) (alpha * (1.0 - overlap * windowVisible));
        }
    }

    public final float[] matrix = new float[16];
    private final ProjectiveIconTransform iconTransform = new ProjectiveIconTransform();
    private final float[] iconMatrix = new float[9];

    public boolean center(AppWindowDeformation deformation, Rect crop) {
        if (deformation == null || crop == null || crop.isEmpty()) {
            return false;
        }
        float left = crop.left;
        float top = crop.top;
        float width = crop.width();
        float height = crop.height();
        return deformation.writeCenteredMatrix(matrix, left, top, width, height)
                && ProjectiveIconTransform.bounded(matrix, left, top, width, height);
    }

    public boolean share(Matrix nativeIcon, SharedProjection window, Rect crop) {
        if (nativeIcon == null || window == null || crop == null || crop.isEmpty()) {
            return false;
        }
        nativeIcon.getValues(iconMatrix);
        if (!iconTransform.update(iconMatrix, window.nativeMatrix, window.perspective)
                || !ProjectiveIconTransform.bounded(
                        iconTransform.matrix,
                        crop.left,
                        crop.top,
                        crop.width(),
                        crop.height())) {
            return false;
        }
        System.arraycopy(iconTransform.matrix, 0, matrix, 0, 16);
        return true;
    }

    public Matrix asMatrix() {
        Matrix out = new Matrix();
        out.setValues(new float[] {
            matrix[0], matrix[1], matrix[3],
            matrix[4], matrix[5], matrix[7],
            matrix[12], matrix[13], matrix[15]
        });
        return out;
    }
}
