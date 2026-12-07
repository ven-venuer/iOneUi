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
import java.util.Arrays;

/**
 * Exact Java port of CherryPick Icons 0.3.20-dev's {@code AppWindowDeformation},
 * providing both the 4x4/3x3 projective homography matrix (for hardware Canvas views)
 * and the 2D affine projection matrix (for One UI 9 SurfaceControl transactions).
 */
public final class AppWindowDeformation {
    public static final AppWindowDeformation IDENTITY =
            new AppWindowDeformation(0.0f, 0.0f, 1.0f, 1.0f, 0.5f, 0.5f);
    private static final ThreadLocal<float[]> AFFINE_SCRATCH_9 =
            ThreadLocal.withInitial(() -> new float[9]);

    public final float topOffset;
    public final float bottomOffset;
    public final float topWidth;
    public final float bottomWidth;
    public final float topCenter;
    public final float bottomCenter;

    public AppWindowDeformation(
            float topOffset,
            float bottomOffset,
            float topWidth,
            float bottomWidth,
            float topCenter,
            float bottomCenter) {
        this.topOffset = topOffset;
        this.bottomOffset = bottomOffset;
        this.topWidth = topWidth;
        this.bottomWidth = bottomWidth;
        this.topCenter = topCenter;
        this.bottomCenter = bottomCenter;
    }

    public boolean isVisible(float width, float height) {
        float maxVert = Math.max(Math.abs(topOffset), Math.abs(bottomOffset)) * height;
        if (maxVert >= 0.35f) {
            return true;
        }
        float maxHoriz = Math.max(
                Math.max(Math.abs(topCenter - 0.5f), Math.abs(bottomCenter - 0.5f)),
                Math.max(Math.abs(topWidth - 1.0f) * 0.5f, Math.abs(bottomWidth - 1.0f) * 0.5f));
        return maxHoriz * width >= 0.35f;
    }

    /** Smoothly relaxes {@code src} toward {@link #IDENTITY} by retention factor {@code remain} in [0..1]. */
    public static AppWindowDeformation lerpToIdentity(AppWindowDeformation src, float remain) {
        if (src == null || src == IDENTITY || !Float.isFinite(remain) || remain <= 0.004f) {
            return IDENTITY;
        }
        if (remain >= 0.999f) {
            return src;
        }
        float tOff = src.topOffset * remain;
        float bOff = src.bottomOffset * remain;
        float tW = 1.0f + ((src.topWidth - 1.0f) * remain);
        float bW = 1.0f + ((src.bottomWidth - 1.0f) * remain);
        float tC = 0.5f + ((src.topCenter - 0.5f) * remain);
        float bC = 0.5f + ((src.bottomCenter - 0.5f) * remain);
        if (Math.abs(tOff) < 1e-4f
                && Math.abs(bOff) < 1e-4f
                && Math.abs(tW - 1.0f) < 1e-4f
                && Math.abs(bW - 1.0f) < 1e-4f
                && Math.abs(tC - 0.5f) < 1e-4f
                && Math.abs(bC - 0.5f) < 1e-4f) {
            return IDENTITY;
        }
        return new AppWindowDeformation(tOff, bOff, tW, bW, tC, bC);
    }

    public void writeMatrix(float[] out, float left, float top, float width, float height) {
        float topFactor = 1.0f / topWidth;
        float bottomFactor = 1.0f / bottomWidth;
        float perspective = (bottomFactor - topFactor) / height;
        float topY = (top + topOffset * height) * topFactor;
        float bottomY = (top + height + bottomOffset * height) * bottomFactor;
        float centerX = left + 0.5f * width;
        float topX = (left + topCenter * width) * topFactor - centerX;
        float bottomX = (left + bottomCenter * width) * bottomFactor - centerX;
        float dx = (bottomX - topX) / height;
        float dy = (bottomY - topY) / height;
        Arrays.fill(out, 0.0f);
        out[0] = 1.0f;
        out[1] = dx;
        out[3] = topX - dx * top;
        out[5] = dy;
        out[7] = topY - dy * top;
        out[10] = 1.0f;
        out[13] = perspective;
        out[15] = topFactor - perspective * top;
    }

    public boolean writeCenteredMatrix(
            float[] out, float left, float top, float width, float height) {
        writeMatrix(out, left, top, width, height);
        float x = left + width * 0.5f;
        float y = top + height * 0.5f;
        float w = out[13] * y + out[15];
        if (!Float.isFinite(w) || w <= 0.0f) {
            return false;
        }
        float dx = (x + out[1] * y + out[3]) / w - x;
        float dy = (out[5] * y + out[7]) / w - y;
        out[1] -= dx * out[13];
        out[3] -= dx * out[15];
        out[5] -= dy * out[13];
        out[7] -= dy * out[15];
        return allFinite(out);
    }

    /**
     * Writes the exact 3x3 projective homography matrix (identical to the 16-float
     * {@link #writeMatrix} representation in Skia's {@code SkM44}) into {@code out}.
     */
    public boolean writeProjectiveMatrix(
            Matrix out, float left, float top, float width, float height, float[] scratch16) {
        if (width <= 0.0f || height <= 0.0f) {
            return false;
        }
        float[] buf = (scratch16 != null && scratch16.length >= 16) ? scratch16 : new float[16];
        writeMatrix(buf, left, top, width, height);
        if (!allFinite(buf)) {
            return false;
        }
        // Pack the 3x3 homography in-place into buf[0..8] to avoid allocating a float[9] per frame.
        buf[2] = buf[3];
        buf[3] = buf[4];
        buf[4] = buf[5];
        buf[5] = buf[7];
        buf[6] = buf[12];
        buf[7] = buf[13];
        buf[8] = buf[15];
        out.setValues(buf);
        return true;
    }

    /**
     * Writes the Euclidean 2D affine projection of this deformation in buffer crop coordinates
     * {@code [left, top, left + width, top + height]} for {@code SurfaceControl.Transaction.setMatrix}.
     * Preserves the exact top and bottom edge center displacements, horizontal shear/tilt,
     * vertical stretch, and Genie waist narrowing.
     */
    public boolean writeAffineMatrix(
            Matrix out, float left, float top, float width, float height) {
        if (width <= 0.0f || height <= 0.0f) {
            return false;
        }
        float minEdgeWidth = Math.max(0.2f, Math.min(topWidth, bottomWidth));
        float sx = Math.max(0.25f, 1.0f - 0.65f * (1.0f - minEdgeWidth));
        float rawSy = Math.max(0.25f, 1.0f + bottomOffset - topOffset);
        float sy = rawSy * (1.0f + 0.32f * (1.0f - sx));

        float centerX = left + 0.5f * width;
        float topEdgeX = left + topCenter * width;
        float bottomEdgeX = left + bottomCenter * width;
        float shx = (bottomEdgeX - topEdgeX) / height;

        // Anchor vertical stretch toward the trailing edge so the leading edge pulls into the icon.
        float vertPivotRatio = (Math.abs(bottomWidth - 1.0f) >= Math.abs(topWidth - 1.0f))
                ? 0.0f
                : 1.0f;
        float baseTopY = top + topOffset * height;
        float extraH = (sy - rawSy) * height;
        float topEdgeY = baseTopY - extraH * vertPivotRatio;

        float tx = topEdgeX - sx * centerX - shx * top;
        float ty = topEdgeY - sy * top;

        if (!Float.isFinite(sx)
                || !Float.isFinite(sy)
                || !Float.isFinite(shx)
                || !Float.isFinite(tx)
                || !Float.isFinite(ty)) {
            return false;
        }
        float[] v = AFFINE_SCRATCH_9.get();
        v[0] = sx;
        v[1] = shx;
        v[2] = tx;
        v[3] = 0.0f;
        v[4] = sy;
        v[5] = ty;
        v[6] = 0.0f;
        v[7] = 0.0f;
        v[8] = 1.0f;
        out.setValues(v);
        return true;
    }

    public static boolean allFinite(float[] arr) {
        for (float v : arr) {
            if (!Float.isFinite(v)) {
                return false;
            }
        }
        return true;
    }

    public static AppWindowDeformation merge(
            AppWindowDeformation base, AppWindowDeformation landing) {
        if (base == null) {
            return landing;
        }
        return new AppWindowDeformation(
                base.topOffset + landing.topOffset,
                base.bottomOffset + landing.bottomOffset,
                Math.max(0.2f, base.topWidth + landing.topWidth - 1.0f),
                Math.max(0.2f, base.bottomWidth + landing.bottomWidth - 1.0f),
                base.topCenter + landing.topCenter - 0.5f,
                base.bottomCenter + landing.bottomCenter - 0.5f);
    }

    public static float droplet(float progress, boolean opening, float elapsedMs, float speed) {
        float time = elapsedMs * speed;
        float phase = opening ? progress : (1.0f - progress);
        float hold = opening ? 60.0f : 120.0f;
        return smoothstep(phase / 0.065f)
                * smoothstep((1.0f - phase) / 0.20f)
                * (1.0f - smoothstep((time - hold) / 60.0f));
    }

    public static float smoothstep(float value) {
        float t = Math.max(0.0f, Math.min(1.0f, value));
        return t * t * (3.0f - 2.0f * t);
    }
}
