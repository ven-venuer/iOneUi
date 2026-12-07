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

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Lightweight, stroke- &amp; glow-immune icon color extractor and seamless launch/close backdrop.
 *
 * <p>Key design properties:
 * <ul>
 *   <li>Caches immutable per-icon analyzed assets ({@link IconAssets}) in a bounded LRU + weak
 *       drawable table so repeated opens/closes incur near-zero CPU and zero bitmap allocation.</li>
 *   <li>Perceptual integer-only edge scanning ({@code 64x64}) with plateau/glow depth detection
 *       separates outer strokes, bevels, and edge glows from the true icon surface color.</li>
 *   <li>Adaptive quintic edge feathering ({@code 192x192}) dissolves the measured rim/glow band
 *       cleanly to zero alpha <em>inside</em> the icon boundary so the extended fill reads as a
 *       continuous stretch of the icon itself.</li>
 *   <li>Smooth tuck-under lifecycle: before hiding on close (and before appearing on open), the
 *       backdrop contour retracts slightly smaller than the opaque icon so nothing ever pops or
 *       peeks outside the icon edges.</li>
 * </ul>
 */
final class SmartIconBackdrop {
    private static final int ANALYSIS_SIZE = 64;
    private static final int EXT_DEPTH = 32;
    private static final int FEATHER_SIZE = 192;
    private static final int RAY_COUNT = 48;
    private static final int CONTOUR_ALPHA_THRESH = 215;

    // Sample [9..55] along each edge (64px space) while filtering inner artwork via consensus.
    private static final int FLAT_START = 9;
    private static final int FLAT_END = 55;
    private static final int MAX_OPAQUE_ENTRY = 20;
    private static final int SCAN_DEPTH = 13;

    // Inward tuck fraction applied when retracting behind the icon before hiding (5.5% per side).
    private static final float TUCK_INSET_FRAC = 0.055f;

    private static final int SIDE_TOP = 0;
    private static final int SIDE_BOTTOM = 1;
    private static final int SIDE_LEFT = 2;
    private static final int SIDE_RIGHT = 3;

    private static final int MAX_CACHED_BITMAP_ICONS = 16;

    private static final float[] RAY_COS = new float[RAY_COUNT];
    private static final float[] RAY_SIN = new float[RAY_COUNT];

    private static final Map<Bitmap, IconAssets> BITMAP_ASSET_CACHE =
            new LinkedHashMap<Bitmap, IconAssets>(MAX_CACHED_BITMAP_ICONS + 2, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Bitmap, IconAssets> eldest) {
                    return size() > MAX_CACHED_BITMAP_ICONS;
                }
            };
    private static final WeakHashMap<Drawable, IconAssets> DRAWABLE_ASSET_CACHE =
            new WeakHashMap<>();

    static {
        for (int i = 0; i < RAY_COUNT; i++) {
            double theta = (2.0d * Math.PI * i) / RAY_COUNT;
            RAY_COS[i] = (float) Math.cos(theta);
            RAY_SIN[i] = (float) Math.sin(theta);
        }
    }

    private SmartIconBackdrop() {
    }

    /** Immutable precomputed per-icon bitmaps and silhouette shared safely across transitions. */
    private static final class IconAssets {
        final Bitmap centerTile;
        final Bitmap maskedCenterTile;
        final Bitmap topExt;
        final Bitmap bottomExt;
        final Bitmap leftExt;
        final Bitmap rightExt;
        final Bitmap featheredBitmap;
        final int topLeftColor;
        final int topRightColor;
        final int bottomLeftColor;
        final int bottomRightColor;
        final boolean transparentGlyph;
        final float boxL;
        final float boxT;
        final float boxR;
        final float boxB;
        final float[] contourUx;
        final float[] contourUy;

        IconAssets(
                Bitmap centerTile,
                Bitmap maskedCenterTile,
                Bitmap topExt,
                Bitmap bottomExt,
                Bitmap leftExt,
                Bitmap rightExt,
                Bitmap featheredBitmap,
                int topLeftColor,
                int topRightColor,
                int bottomLeftColor,
                int bottomRightColor,
                boolean transparentGlyph,
                float boxL,
                float boxT,
                float boxR,
                float boxB,
                float[] contourUx,
                float[] contourUy) {
            this.centerTile = centerTile;
            this.maskedCenterTile = maskedCenterTile;
            this.topExt = topExt;
            this.bottomExt = bottomExt;
            this.leftExt = leftExt;
            this.rightExt = rightExt;
            this.featheredBitmap = featheredBitmap;
            this.topLeftColor = topLeftColor;
            this.topRightColor = topRightColor;
            this.bottomLeftColor = bottomLeftColor;
            this.bottomRightColor = bottomRightColor;
            this.transparentGlyph = transparentGlyph;
            this.boxL = boxL;
            this.boxT = boxT;
            this.boxR = boxR;
            this.boxB = boxB;
            this.contourUx = contourUx;
            this.contourUy = contourUy;
        }
    }

    /** Holds per-transition backdrop/foreground drawables and live frame coordinates. */
    static final class Session {
        final Drawable sourceDrawable;
        final SeamlessBackdropDrawable backdropDrawable;
        final SeamlessForegroundDrawable foregroundDrawable;
        final boolean transparentGlyph;
        final float boxL;
        final float boxT;
        final float boxR;
        final float boxB;
        final float[] contourUx;
        final float[] contourUy;
        private final float[] tmpOutlinePts = new float[RAY_COUNT * 2];

        float iconLeft;
        float iconTop;
        float iconRight;
        float iconBottom;
        int cardW;
        int cardH;
        boolean centerPlacement;
        float stretch;
        float sideProgress;
        float tailProgress;
        float tuckProgress;
        float surroundAlpha;
        float maskedAlpha;
        float backingAlpha;
        float rawCardRadius = -1.0f;
        float safeOutlineRadius = -1.0f;
        int targetOutlineOffset;

        private float lastOutlineSide = -1.0f;
        private float lastOutlineTail = -1.0f;
        private float lastOutlineTuck = -1.0f;
        private float lastOutlineRadiusInput = -1.0f;
        private int lastOutlineW = -1;
        private int lastOutlineH = -1;

        Session(
                Drawable sourceDrawable,
                SeamlessBackdropDrawable backdropDrawable,
                SeamlessForegroundDrawable foregroundDrawable,
                IconAssets assets) {
            this.sourceDrawable = sourceDrawable;
            this.backdropDrawable = backdropDrawable;
            this.foregroundDrawable = foregroundDrawable;
            this.transparentGlyph = assets.transparentGlyph;
            this.boxL = assets.boxL;
            this.boxT = assets.boxT;
            this.boxR = assets.boxR;
            this.boxB = assets.boxB;
            this.contourUx = assets.contourUx;
            this.contourUy = assets.contourUy;
        }

        void setCardCornerRadius(float rawRadius) {
            if (!Float.isFinite(rawRadius) || rawRadius < 0.0f) {
                return;
            }
            if (Math.abs(rawRadius - this.rawCardRadius) > 0.5f) {
                this.rawCardRadius = rawRadius;
                this.backdropDrawable.setCardCornerRadius(rawRadius);
                recomputeSafeOutlineRadius();
            }
        }

        float clampOutlineRadius(float rawRadius) {
            setCardCornerRadius(rawRadius);
            if (transparentGlyph
                    || (sideProgress <= 0.002f && tailProgress <= 0.002f && tuckProgress <= 0.002f)) {
                return rawRadius;
            }
            if (safeOutlineRadius >= 0.0f) {
                return Math.min(rawRadius, safeOutlineRadius);
            }
            return rawRadius;
        }

        void updateGeometry(
                float left,
                float top,
                float right,
                float bottom,
                int cardW,
                int cardH,
                float windowAlpha,
                boolean centerPlacement) {
            this.iconLeft = left;
            this.iconTop = top;
            this.iconRight = right;
            this.iconBottom = bottom;
            this.cardW = cardW;
            this.cardH = cardH;
            this.centerPlacement = centerPlacement;

            int minDim = Math.min(cardW, cardH);
            int maxDim = Math.max(cardW, cardH);
            float ratio = minDim > 0 ? (maxDim / (float) minDim) : 1.0f;

            // Wide, continuous windowAlpha release ramp (0.06..0.44) so close retraction glides
            // smoothly with the closing card instead of snapping when windowAlpha nears zero.
            float winHold = smoothstep((windowAlpha - 0.06f) / 0.38f);
            float free = 1.0f - winHold;
            float winMelt = smoothstep((windowAlpha - 0.025f) / 0.14f);
            float tuckGate = 1.0f - smoothstep((windowAlpha - 0.02f) / 0.14f);

            if (transparentGlyph) {
                // Retract smoothly inside the glyph bounds as card approaches 1:1.
                this.sideProgress = (1.0f - smoothstep((ratio - 1.055f) / 0.215f)) * free;
                this.tailProgress = (1.0f - smoothstep((ratio - 1.045f) / 0.235f)) * free;
                this.tuckProgress = smoothstep((1.075f - ratio) / 0.055f) * tuckGate;
                this.stretch = Math.max(smoothstep((ratio - 1.11f) / 0.075f), winMelt);
                this.surroundAlpha = Math.max(winHold, smoothstep((ratio - 1.065f) / 0.155f));
                this.maskedAlpha = Math.max(
                        winHold,
                        Math.max(this.surroundAlpha, smoothstep((ratio - 1.014f) / 0.048f)));
                this.backingAlpha = Math.max(
                        smoothstep((windowAlpha - 0.01f) / 0.10f),
                        Math.max(this.surroundAlpha, this.maskedAlpha));
                this.targetOutlineOffset = 0;
            } else {
                // Smooth contour morph from full card -> icon silhouette as ratio shrinks.
                this.sideProgress = (1.0f - smoothstep((ratio - 1.050f) / 0.220f)) * free;
                this.tailProgress = (1.0f - smoothstep((ratio - 1.040f) / 0.240f)) * free;

                // Restore 100% sharp original icon BEFORE tucking & hiding the backdrop behind it,
                // and melt outer glow/stroke cleanly before extending past the icon on open.
                float baseMelt = smoothstep((ratio - 1.048f) / 0.058f);
                this.stretch = Math.max(baseMelt, winMelt);

                // Shrink backdrop contour slightly smaller than the opaque icon before fading out.
                this.tuckProgress = smoothstep((1.068f - ratio) / 0.052f) * tuckGate;

                this.surroundAlpha = 1.0f;
                this.maskedAlpha = 0.0f;

                // Fade backing to 0 ONLY once already tucked strictly inside the opaque icon
                // (ratio <= 1.035 -> tucked ~4%..5.5% smaller than icon, windowAlpha <= 0.01)
                // so nothing ever pops or peeks out even if rest bounds are 1% non-square.
                float winSolid = smoothstep((windowAlpha - 0.01f) / 0.10f);
                float tuckedFade = smoothstep((ratio - 1.010f) / 0.025f);
                this.backingAlpha = Math.max(winSolid, tuckedFade);
                this.targetOutlineOffset = 0;
            }

            if (this.rawCardRadius < 0.0f && minDim > 0) {
                this.rawCardRadius = minDim * 0.28f;
                this.backdropDrawable.setCardCornerRadius(this.rawCardRadius);
            }
            recomputeSafeOutlineRadius();

            foregroundDrawable.setMeltFraction(this.stretch);
            backdropDrawable.setLayerAndMorph(
                    this.surroundAlpha,
                    this.maskedAlpha,
                    this.sideProgress,
                    this.tailProgress,
                    this.tuckProgress,
                    centerPlacement);
            backdropDrawable.setIconFrame(left, top, right, bottom, cardW, cardH);
        }

        private void recomputeSafeOutlineRadius() {
            if (transparentGlyph
                    || cardW <= 0
                    || cardH <= 0
                    || (sideProgress <= 0.002f && tailProgress <= 0.002f && tuckProgress <= 0.002f)) {
                this.safeOutlineRadius = -1.0f;
                this.lastOutlineW = -1;
                return;
            }
            float effectiveR = rawCardRadius >= 0.0f ? rawCardRadius : (Math.min(cardW, cardH) * 0.28f);
            if (cardW == lastOutlineW
                    && cardH == lastOutlineH
                    && Math.abs(sideProgress - lastOutlineSide) < 0.004f
                    && Math.abs(tailProgress - lastOutlineTail) < 0.004f
                    && Math.abs(tuckProgress - lastOutlineTuck) < 0.004f
                    && Math.abs(effectiveR - lastOutlineRadiusInput) < 0.5f) {
                return;
            }
            lastOutlineW = cardW;
            lastOutlineH = cardH;
            lastOutlineSide = sideProgress;
            lastOutlineTail = tailProgress;
            lastOutlineTuck = tuckProgress;
            lastOutlineRadiusInput = effectiveR;

            if (!buildContourPoints(
                    0.0f,
                    0.0f,
                    (float) cardW,
                    (float) cardH,
                    iconLeft,
                    iconTop,
                    iconRight,
                    iconBottom,
                    boxL,
                    boxT,
                    boxR,
                    boxB,
                    sideProgress,
                    tailProgress,
                    tuckProgress,
                    centerPlacement,
                    effectiveR,
                    contourUx,
                    contourUy,
                    tmpOutlinePts)) {
                this.safeOutlineRadius = 0.0f;
                return;
            }

            float minLimit = Math.min(cardW, cardH) * 0.5f;
            for (int i = 0; i < RAY_COUNT; i++) {
                float px = tmpOutlinePts[i * 2];
                float py = tmpOutlinePts[(i * 2) + 1];
                float inX = Math.max(0.0f, Math.min(px, cardW - px));
                float inY = Math.max(0.0f, Math.min(py, cardH - py));
                float limit = inX + inY + (float) Math.sqrt(Math.max(0.0f, 2.0f * inX * inY));
                if (limit < minLimit) {
                    minLimit = limit;
                }
            }
            this.safeOutlineRadius = Math.max(0.0f, minLimit - 0.5f);
        }
    }

    /** Returns a cached or freshly analyzed {@link Session} for {@code iconDrawable}. */
    static Session createSession(Drawable iconDrawable) {
        if (iconDrawable == null) {
            return null;
        }
        IconAssets assets = getOrBuildAssets(iconDrawable);
        if (assets == null) {
            return null;
        }
        SeamlessBackdropDrawable backdrop = new SeamlessBackdropDrawable(assets);
        SeamlessForegroundDrawable foreground =
                new SeamlessForegroundDrawable(iconDrawable, assets.featheredBitmap);
        return new Session(iconDrawable, backdrop, foreground, assets);
    }

    private static IconAssets getOrBuildAssets(Drawable iconDrawable) {
        Bitmap keyBmp = null;
        if (iconDrawable instanceof BitmapDrawable) {
            Bitmap b = ((BitmapDrawable) iconDrawable).getBitmap();
            if (b != null && !b.isRecycled()) {
                keyBmp = b;
            }
        }

        if (keyBmp != null) {
            synchronized (BITMAP_ASSET_CACHE) {
                IconAssets cached = BITMAP_ASSET_CACHE.get(keyBmp);
                if (cached != null) {
                    return cached;
                }
            }
        } else {
            synchronized (DRAWABLE_ASSET_CACHE) {
                IconAssets cached = DRAWABLE_ASSET_CACHE.get(iconDrawable);
                if (cached != null) {
                    return cached;
                }
            }
        }

        IconAssets built = buildAssets(iconDrawable);
        if (built == null) {
            return null;
        }

        if (keyBmp != null) {
            synchronized (BITMAP_ASSET_CACHE) {
                BITMAP_ASSET_CACHE.put(keyBmp, built);
            }
        } else {
            synchronized (DRAWABLE_ASSET_CACHE) {
                DRAWABLE_ASSET_CACHE.put(iconDrawable, built);
            }
        }
        return built;
    }

    private static IconAssets buildAssets(Drawable iconDrawable) {
        Bitmap analysis = renderToBitmap(iconDrawable, ANALYSIS_SIZE);
        EdgeField field = analyzeEdgeField(analysis);

        Bitmap centerTile = buildCoonsCenterBitmap(field);
        Bitmap maskedCenterTile = field.transparentGlyph
                ? buildMaskedCenterBitmap(centerTile, analysis)
                : null;
        analysis.recycle();

        Bitmap topExt = buildVerticalExtension(field.topEdge, field.topMean, true);
        Bitmap bottomExt = buildVerticalExtension(field.bottomEdge, field.bottomMean, false);
        Bitmap leftExt = buildHorizontalExtension(field.leftEdge, field.leftMean, true);
        Bitmap rightExt = buildHorizontalExtension(field.rightEdge, field.rightMean, false);

        Bitmap featheredBitmap = null;
        if (!field.transparentGlyph) {
            Bitmap hiRes = renderToBitmap(iconDrawable, FEATHER_SIZE);
            featheredBitmap = buildFeatheredIconBitmap(hiRes, field);
            hiRes.recycle();
        }

        return new IconAssets(
                centerTile,
                maskedCenterTile,
                topExt,
                bottomExt,
                leftExt,
                rightExt,
                featheredBitmap,
                field.topLeftColor,
                field.topRightColor,
                field.bottomLeftColor,
                field.bottomRightColor,
                field.transparentGlyph,
                field.boxL,
                field.boxT,
                field.boxR,
                field.boxB,
                field.contourUx,
                field.contourUy);
    }

    private static Bitmap renderToBitmap(Drawable drawable, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Rect prevBounds = drawable.copyBounds();
        drawable.setBounds(0, 0, size, size);
        drawable.draw(canvas);
        drawable.setBounds(prevBounds);
        return out;
    }

    private static final class EdgeField {
        final int[] topEdge;
        final int[] bottomEdge;
        final int[] leftEdge;
        final int[] rightEdge;
        final int topMean;
        final int bottomMean;
        final int leftMean;
        final int rightMean;
        final int topLeftColor;
        final int topRightColor;
        final int bottomLeftColor;
        final int bottomRightColor;
        final boolean hasStrokeOrGlow;
        final float measuredRimFrac;
        final boolean transparentGlyph;
        final float boxL;
        final float boxT;
        final float boxR;
        final float boxB;
        final float[] contourUx;
        final float[] contourUy;
        final float[] contourR;

        EdgeField(
                int[] topEdge,
                int[] bottomEdge,
                int[] leftEdge,
                int[] rightEdge,
                boolean hasStrokeOrGlow,
                float measuredRimFrac,
                boolean transparentGlyph,
                float boxL,
                float boxT,
                float boxR,
                float boxB,
                float[] contourUx,
                float[] contourUy,
                float[] contourR) {
            this.topEdge = topEdge;
            this.bottomEdge = bottomEdge;
            this.leftEdge = leftEdge;
            this.rightEdge = rightEdge;
            this.hasStrokeOrGlow = hasStrokeOrGlow;
            this.measuredRimFrac = measuredRimFrac;
            this.transparentGlyph = transparentGlyph;
            this.boxL = boxL;
            this.boxT = boxT;
            this.boxR = boxR;
            this.boxB = boxB;
            this.contourUx = contourUx;
            this.contourUy = contourUy;
            this.contourR = contourR;

            this.topMean = averageColors(topEdge);
            this.bottomMean = averageColors(bottomEdge);
            this.leftMean = averageColors(leftEdge);
            this.rightMean = averageColors(rightEdge);

            this.topLeftColor = blendColor(topEdge[0], leftEdge[0], 0.5f);
            this.topRightColor = blendColor(topEdge[ANALYSIS_SIZE - 1], rightEdge[0], 0.5f);
            this.bottomLeftColor = blendColor(bottomEdge[0], leftEdge[ANALYSIS_SIZE - 1], 0.5f);
            this.bottomRightColor = blendColor(bottomEdge[ANALYSIS_SIZE - 1], rightEdge[ANALYSIS_SIZE - 1], 0.5f);
        }
    }

    private static final class SideScanResult {
        final int[] colors = new int[ANALYSIS_SIZE];
        int validCount;
        int strokeOrGlowCount;
        int rimDepthSum;
    }

    private static EdgeField analyzeEdgeField(Bitmap bmp) {
        int[] pixels = new int[ANALYSIS_SIZE * ANALYSIS_SIZE];
        bmp.getPixels(pixels, 0, ANALYSIS_SIZE, 0, 0, ANALYSIS_SIZE, ANALYSIS_SIZE);

        int[] scratchR = new int[SCAN_DEPTH];
        int[] scratchG = new int[SCAN_DEPTH];
        int[] scratchB = new int[SCAN_DEPTH];

        SideScanResult top = scanSide(pixels, SIDE_TOP, scratchR, scratchG, scratchB);
        SideScanResult bottom = scanSide(pixels, SIDE_BOTTOM, scratchR, scratchG, scratchB);
        SideScanResult left = scanSide(pixels, SIDE_LEFT, scratchR, scratchG, scratchB);
        SideScanResult right = scanSide(pixels, SIDE_RIGHT, scratchR, scratchG, scratchB);

        int maxPerSide = FLAT_END - FLAT_START;
        int totalValid = top.validCount + bottom.validCount + left.validCount + right.validCount;
        int totalPossible = maxPerSide * 4;
        float opaqueRatio = totalValid / (float) totalPossible;

        float[] contourUx = new float[RAY_COUNT];
        float[] contourUy = new float[RAY_COUNT];
        float[] contourR = new float[RAY_COUNT];
        float[] box = new float[] {0.055f, 0.055f, 0.945f, 0.945f};

        if (opaqueRatio < 0.35f) {
            fillDefaultSquareContour(contourUx, contourUy, contourR);
            int plateColor = pickGlyphPlateColor(pixels);
            int[] uniform = filledArray(ANALYSIS_SIZE, plateColor);
            return new EdgeField(
                    uniform, uniform, uniform, uniform,
                    false, 0.08f, true,
                    box[0], box[1], box[2], box[3],
                    contourUx, contourUy, contourR);
        }

        int globalFallback = averageValidSides(top, bottom, left, right);
        finalizeEdge(top, globalFallback);
        finalizeEdge(bottom, globalFallback);
        finalizeEdge(left, globalFallback);
        finalizeEdge(right, globalFallback);

        // Enforce smooth continuity at all 4 corners so Coons patch & extensions have zero creases.
        reconcileCorners(top.colors, bottom.colors, left.colors, right.colors);

        int totalStrokes = top.strokeOrGlowCount
                + bottom.strokeOrGlowCount
                + left.strokeOrGlowCount
                + right.strokeOrGlowCount;
        boolean hasStrokeOrGlow = totalValid > 0 && (totalStrokes / (float) totalValid) >= 0.16f;

        int totalRimDepth = top.rimDepthSum + bottom.rimDepthSum + left.rimDepthSum + right.rimDepthSum;
        float avgRimPx = totalValid > 0 ? (totalRimDepth / (float) totalValid) : 2.5f;
        float measuredRimFrac = Math.max(0.07f, Math.min(0.24f, avgRimPx / (ANALYSIS_SIZE * 0.5f)));

        measureIconContour(pixels, box, contourUx, contourUy, contourR);

        return new EdgeField(
                top.colors,
                bottom.colors,
                left.colors,
                right.colors,
                hasStrokeOrGlow,
                measuredRimFrac,
                false,
                box[0],
                box[1],
                box[2],
                box[3],
                contourUx,
                contourUy,
                contourR);
    }

    private static void fillDefaultSquareContour(float[] ux, float[] uy, float[] rOut) {
        for (int i = 0; i < RAY_COUNT; i++) {
            float dx = RAY_COS[i];
            float dy = RAY_SIN[i];
            float sx = Math.abs(dx) > 1e-4f ? (1.0f / Math.abs(dx)) : 1e6f;
            float sy = Math.abs(dy) > 1e-4f ? (1.0f / Math.abs(dy)) : 1e6f;
            float t = Math.min(sx, sy);
            ux[i] = Math.max(-1.0f, Math.min(1.0f, dx * t));
            uy[i] = Math.max(-1.0f, Math.min(1.0f, dy * t));
            rOut[i] = (float) Math.hypot(ux[i], uy[i]);
        }
    }

    /**
     * Measures the tight opaque bounding box and 48-ray normalized silhouette using a fast
     * binary-refinement raycast (36x fewer lookups than linear stepping).
     */
    private static void measureIconContour(
            int[] pixels, float[] outBox, float[] outUx, float[] outUy, float[] outR) {
        int minX = ANALYSIS_SIZE;
        int maxX = -1;
        int minY = ANALYSIS_SIZE;
        int maxY = -1;
        for (int y = 0; y < ANALYSIS_SIZE; y++) {
            int row = y * ANALYSIS_SIZE;
            for (int x = 0; x < ANALYSIS_SIZE; x++) {
                if ((pixels[row + x] >>> 24) >= CONTOUR_ALPHA_THRESH) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX <= minX + 4 || maxY <= minY + 4) {
            outBox[0] = 0.055f;
            outBox[1] = 0.055f;
            outBox[2] = 0.945f;
            outBox[3] = 0.945f;
            fillDefaultSquareContour(outUx, outUy, outR);
            return;
        }

        float bL = (minX + 0.5f) / ANALYSIS_SIZE;
        float bT = (minY + 0.5f) / ANALYSIS_SIZE;
        float bR = (maxX + 0.5f) / ANALYSIS_SIZE;
        float bB = (maxY + 0.5f) / ANALYSIS_SIZE;
        outBox[0] = bL;
        outBox[1] = bT;
        outBox[2] = bR;
        outBox[3] = bB;

        float cx = (bL + bR) * 0.5f * ANALYSIS_SIZE;
        float cy = (bT + bB) * 0.5f * ANALYSIS_SIZE;
        float hx = Math.max(4.0f, (bR - bL) * 0.5f * ANALYSIS_SIZE);
        float hy = Math.max(4.0f, (bB - bT) * 0.5f * ANALYSIS_SIZE);

        for (int k = 0; k < RAY_COUNT; k++) {
            float dx = RAY_COS[k];
            float dy = RAY_SIN[k];
            float dirPxLen = (float) Math.hypot(dx * hx, dy * hy);
            // Slightly tighter AA safety margin prevents outer anti-aliased fringes from peeking.
            float aaSafetyT = dirPxLen > 1.0f ? (0.45f / dirPxLen) : 0.01f;

            // Coarse inward probe (16 steps) to find outermost opaque bracket, then 7-step bisection.
            float sx = Math.abs(dx) > 1e-4f ? (1.0f / Math.abs(dx)) : 1.5f;
            float sy = Math.abs(dy) > 1e-4f ? (1.0f / Math.abs(dy)) : 1.5f;
            float maxT = Math.min(1.45f, Math.min(sx, sy) + 0.08f);

            float hi = maxT;
            float lo = 0.0f;
            boolean found = false;
            final int coarseSteps = 16;
            for (int s = coarseSteps; s >= 1; s--) {
                float t = (maxT * s) / coarseSteps;
                if (isOpaqueAt(pixels, cx + (dx * t * hx), cy + (dy * t * hy))) {
                    lo = t;
                    hi = (s < coarseSteps) ? ((maxT * (s + 1)) / coarseSteps) : maxT;
                    found = true;
                    break;
                }
            }

            float hitT;
            if (found) {
                for (int b = 0; b < 7; b++) {
                    float mid = (lo + hi) * 0.5f;
                    if (isOpaqueAt(pixels, cx + (dx * mid * hx), cy + (dy * mid * hy))) {
                        lo = mid;
                    } else {
                        hi = mid;
                    }
                }
                hitT = Math.max(0.05f, lo - aaSafetyT);
            } else {
                hitT = Math.max(0.05f, Math.min(sx, sy) - aaSafetyT);
            }

            float uxVal = Math.max(-1.0f, Math.min(1.0f, dx * hitT));
            float uyVal = Math.max(-1.0f, Math.min(1.0f, dy * hitT));
            outUx[k] = uxVal;
            outUy[k] = uyVal;
            outR[k] = (float) Math.hypot(uxVal, uyVal);
        }
    }

    private static boolean isOpaqueAt(int[] pixels, float fx, float fy) {
        int px = (int) fx;
        int py = (int) fy;
        return px >= 0
                && px < ANALYSIS_SIZE
                && py >= 0
                && py < ANALYSIS_SIZE
                && (pixels[(py * ANALYSIS_SIZE) + px] >>> 24) >= CONTOUR_ALPHA_THRESH;
    }

    private static SideScanResult scanSide(
            int[] pixels, int side, int[] scratchR, int[] scratchG, int[] scratchB) {
        SideScanResult res = new SideScanResult();
        boolean[] valid = new boolean[ANALYSIS_SIZE];
        int[] raw = new int[ANALYSIS_SIZE];
        int[] samples = new int[SCAN_DEPTH];
        int[] metaOut = new int[2]; // [0] = strokeOrGlow (0/1), [1] = rimDepthPx

        for (int pos = FLAT_START; pos < FLAT_END; pos++) {
            int entry = findOpaqueEntry(pixels, side, pos);
            if (entry < 0) {
                continue;
            }
            int count = collectInwardSamples(pixels, side, pos, entry, samples);
            if (count < 7) {
                continue;
            }
            int color = analyzeScanline(samples, count, scratchR, scratchG, scratchB, metaOut);
            raw[pos] = color;
            valid[pos] = true;
            res.validCount++;
            res.strokeOrGlowCount += metaOut[0];
            res.rimDepthSum += metaOut[1];
        }

        if (res.validCount == 0) {
            return res;
        }

        int[] smoothed = filterAndSmoothEdge(raw, valid, scratchR, scratchG, scratchB);
        System.arraycopy(smoothed, 0, res.colors, 0, ANALYSIS_SIZE);
        return res;
    }

    private static int findOpaqueEntry(int[] pixels, int side, int pos) {
        for (int d = 0; d < MAX_OPAQUE_ENTRY; d++) {
            int argb = pixelAt(pixels, side, pos, d);
            if ((argb >>> 24) >= 225) {
                return d;
            }
        }
        return -1;
    }

    private static int collectInwardSamples(
            int[] pixels, int side, int pos, int entry, int[] outSamples) {
        int collected = 0;
        for (int i = 0; i < SCAN_DEPTH; i++) {
            int d = entry + i;
            if (d >= ANALYSIS_SIZE / 2) {
                break;
            }
            int argb = pixelAt(pixels, side, pos, d);
            if ((argb >>> 24) < 180) {
                break;
            }
            outSamples[collected++] = argb;
        }
        return collected;
    }

    private static int pixelAt(int[] pixels, int side, int pos, int depth) {
        int x;
        int y;
        if (side == SIDE_TOP) {
            x = pos;
            y = depth;
        } else if (side == SIDE_BOTTOM) {
            x = pos;
            y = (ANALYSIS_SIZE - 1) - depth;
        } else if (side == SIDE_LEFT) {
            x = depth;
            y = pos;
        } else {
            x = (ANALYSIS_SIZE - 1) - depth;
            y = pos;
        }
        return pixels[(y * ANALYSIS_SIZE) + x];
    }

    /**
     * Separates true icon body color from outer strokes, glossy bevels, and wide edge glows by
     * inspecting inward color stability and locating the shallowest interior plateau.
     */
    private static int analyzeScanline(
            int[] samples,
            int count,
            int[] scratchR,
            int[] scratchG,
            int[] scratchB,
            int[] metaOut) {
        int outer = medianRgbRange(samples, 1, Math.min(count, 3), scratchR, scratchG, scratchB);
        int midStart = Math.min(3, count - 1);
        int midEnd = Math.min(count, 7);
        int mid = medianRgbRange(samples, midStart, midEnd, scratchR, scratchG, scratchB);
        int deepStart = Math.min(6, count - 1);
        int deep = medianRgbRange(samples, deepStart, count, scratchR, scratchG, scratchB);

        int outerMidDistSq = perceptualDistSq(outer, mid);
        int outerDeepDistSq = perceptualDistSq(outer, deep);
        int midDeepDistSq = perceptualDistSq(mid, deep);

        // Thresholds in perceptual squared-distance space (normalized ~ RGB^2):
        // 16^2 = 256 (clean flat/linear edge), 22^2 = 484 (thin rim/glow), 28^2 = 784 (strong glow/stroke).
        if (outerMidDistSq < 256 && outerDeepDistSq < 484) {
            metaOut[0] = 0;
            metaOut[1] = 2;
            return medianRgbRange(samples, 2, Math.min(count, 6), scratchR, scratchG, scratchB);
        }

        // Outer rim differs from interior: stroke, glass rim, bevel, or edge glow detected.
        metaOut[0] = 1;

        // Thin rim/stroke where mid plateau [3..7] already agrees closely with deep body [6..end].
        if (midDeepDistSq < 440) {
            metaOut[1] = 4;
            return mid;
        }

        // Soft / wide edge glow or thick border: find the shallowest 3-tap low-variance plateau
        // inside [3 .. count-3] so we land cleanly past the glow without drifting into center glyphs.
        int bestStart = Math.min(5, count - 3);
        int bestSpread = Integer.MAX_VALUE;
        int limit = count - 2;
        for (int i = 3; i < limit; i++) {
            int c0 = samples[i];
            int c1 = samples[i + 1];
            int c2 = samples[i + 2];
            int spread = perceptualDistSq(c0, c1)
                    + perceptualDistSq(c1, c2)
                    + (perceptualDistSq(c0, c2) >> 1);
            // Small depth bias prefers the earliest stable body band after the glow/stroke.
            int score = spread + ((i - 3) * 32);
            if (score < bestSpread) {
                bestSpread = score;
                bestStart = i;
            }
        }

        metaOut[1] = Math.min(9, bestStart + 1);
        int plateauEnd = Math.min(count, bestStart + 4);
        int plateau = medianRgbRange(samples, bestStart, plateauEnd, scratchR, scratchG, scratchB);

        // Cluster nearby interior samples around the detected plateau to eliminate residual glow tint.
        int sumR = 0;
        int sumG = 0;
        int sumB = 0;
        int hits = 0;
        for (int i = bestStart; i < count; i++) {
            int c = samples[i];
            if (perceptualDistSq(c, plateau) < 625) {
                sumR += Color.red(c);
                sumG += Color.green(c);
                sumB += Color.blue(c);
                hits++;
            }
        }
        return hits > 0 ? Color.rgb(sumR / hits, sumG / hits, sumB / hits) : plateau;
    }

    private static int[] filterAndSmoothEdge(
            int[] raw, boolean[] valid, int[] scratchR, int[] scratchG, int[] scratchB) {
        int[] med = new int[ANALYSIS_SIZE];
        boolean[] medValid = new boolean[ANALYSIS_SIZE];
        int[] win = new int[7];

        for (int i = FLAT_START; i < FLAT_END; i++) {
            int n = 0;
            for (int k = -3; k <= 3; k++) {
                int idx = i + k;
                if (idx >= FLAT_START && idx < FLAT_END && valid[idx]) {
                    win[n++] = raw[idx];
                }
            }
            if (n > 0) {
                med[i] = medianRgbRange(win, 0, n, scratchR, scratchG, scratchB);
                medValid[i] = true;
            }
        }

        suppressEdgeOutliers(med, medValid, scratchR, scratchG, scratchB);

        int[] filled = new int[ANALYSIS_SIZE];
        int firstIdx = -1;
        for (int i = 0; i < ANALYSIS_SIZE; i++) {
            if (medValid[i]) {
                firstIdx = i;
                break;
            }
        }
        if (firstIdx < 0) {
            return filledArray(ANALYSIS_SIZE, 0xFF202124);
        }

        for (int i = 0; i <= firstIdx; i++) {
            filled[i] = med[firstIdx];
        }
        int prevValid = firstIdx;
        for (int i = firstIdx + 1; i < ANALYSIS_SIZE; i++) {
            if (medValid[i]) {
                int span = i - prevValid;
                if (span > 1) {
                    for (int k = 1; k < span; k++) {
                        filled[prevValid + k] = blendColor(
                                filled[prevValid], med[i], k / (float) span);
                    }
                }
                filled[i] = med[i];
                prevValid = i;
            }
        }
        for (int i = prevValid + 1; i < ANALYSIS_SIZE; i++) {
            filled[i] = filled[prevValid];
        }

        return gaussianSmoothEdge(filled);
    }

    /**
     * Suppresses local inner-glyph slivers along an edge while preserving true smooth gradients,
     * using integer-only perceptual squared distances (zero Math.sqrt calls).
     */
    private static void suppressEdgeOutliers(
            int[] med, boolean[] medValid, int[] scratchR, int[] scratchG, int[] scratchB) {
        int validCount = 0;
        for (int i = FLAT_START; i < FLAT_END; i++) {
            if (medValid[i]) {
                validCount++;
            }
        }
        if (validCount < 4) {
            return;
        }

        int bestScore = -1;
        int bestIdx = -1;
        int bestHits = 0;
        for (int i = FLAT_START; i < FLAT_END; i++) {
            if (!medValid[i]) {
                continue;
            }
            int c = med[i];
            int score = 0;
            int hits = 0;
            for (int j = FLAT_START; j < FLAT_END; j++) {
                if (!medValid[j]) {
                    continue;
                }
                int dSq = perceptualDistSq(c, med[j]);
                if (dSq < 676) { // < 26^2
                    score += (dSq < 196) ? 3 : 2;
                    hits++;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                bestIdx = i;
                bestHits = hits;
            }
        }
        if (bestIdx < 0) {
            return;
        }

        int anchor = med[bestIdx];
        long sumR = 0;
        long sumG = 0;
        long sumB = 0;
        int domHits = 0;
        for (int i = FLAT_START; i < FLAT_END; i++) {
            if (!medValid[i]) {
                continue;
            }
            int c = med[i];
            if (perceptualDistSq(anchor, c) < 676) {
                sumR += Color.red(c);
                sumG += Color.green(c);
                sumB += Color.blue(c);
                domHits++;
            }
        }
        int domColor = domHits > 0
                ? Color.rgb((int) (sumR / domHits), (int) (sumG / domHits), (int) (sumB / domHits))
                : anchor;
        float domFraction = bestHits / (float) validCount;

        if (domFraction >= 0.66f) {
            for (int i = FLAT_START; i < FLAT_END; i++) {
                if (!medValid[i]) {
                    continue;
                }
                int c = med[i];
                int dSq = perceptualDistSq(c, domColor);
                if (dSq > 484) { // > 22^2
                    med[i] = blendColor(c, domColor, 0.94f);
                } else {
                    med[i] = blendColor(c, domColor, 0.35f);
                }
            }
            return;
        }

        // True multi-color gradient edge: apply a 9-tap local Hampel filter against narrow slivers.
        int[] nbrWin = new int[9];
        int[] adjusted = med.clone();
        for (int i = FLAT_START; i < FLAT_END; i++) {
            if (!medValid[i]) {
                continue;
            }
            int n = 0;
            for (int k = -4; k <= 4; k++) {
                int idx = i + k;
                if (idx >= FLAT_START && idx < FLAT_END && medValid[idx]) {
                    nbrWin[n++] = med[idx];
                }
            }
            if (n >= 5) {
                int localMed = medianRgbRange(nbrWin, 0, n, scratchR, scratchG, scratchB);
                if (perceptualDistSq(med[i], localMed) > 1156) { // > 34^2
                    adjusted[i] = localMed;
                }
            }
        }
        System.arraycopy(adjusted, FLAT_START, med, FLAT_START, FLAT_END - FLAT_START);
    }

    private static int[] gaussianSmoothEdge(int[] edge) {
        // 9-tap Gaussian kernel (sigma ~ 2.0) tuned for 64px edge resolution.
        final float[] weights = {
            0.036f, 0.072f, 0.120f, 0.165f, 0.184f,
            0.165f, 0.120f, 0.072f, 0.036f
        };
        int[] out = new int[ANALYSIS_SIZE];
        for (int i = 0; i < ANALYSIS_SIZE; i++) {
            float r = 0f;
            float g = 0f;
            float b = 0f;
            float wSum = 0f;
            for (int k = -4; k <= 4; k++) {
                int idx = Math.max(0, Math.min(ANALYSIS_SIZE - 1, i + k));
                float w = weights[k + 4];
                int px = edge[idx];
                r += Color.red(px) * w;
                g += Color.green(px) * w;
                b += Color.blue(px) * w;
                wSum += w;
            }
            out[i] = Color.rgb(
                    clampInt(Math.round(r / wSum)),
                    clampInt(Math.round(g / wSum)),
                    clampInt(Math.round(b / wSum)));
        }
        return out;
    }

    private static void finalizeEdge(SideScanResult res, int fallbackColor) {
        if (res.validCount == 0) {
            for (int i = 0; i < ANALYSIS_SIZE; i++) {
                res.colors[i] = fallbackColor;
            }
        }
    }

    private static void reconcileCorners(int[] top, int[] bottom, int[] left, int[] right) {
        final int band = 12;
        int tl = blendColor(top[band], left[band], 0.5f);
        int tr = blendColor(top[ANALYSIS_SIZE - 1 - band], right[band], 0.5f);
        int bl = blendColor(bottom[band], left[ANALYSIS_SIZE - 1 - band], 0.5f);
        int br = blendColor(bottom[ANALYSIS_SIZE - 1 - band], right[ANALYSIS_SIZE - 1 - band], 0.5f);

        for (int i = 0; i < band; i++) {
            float t = 1.0f - (i / (float) band);
            float w = smoothstep(t);
            top[i] = blendColor(top[i], tl, w);
            left[i] = blendColor(left[i], tl, w);
            top[ANALYSIS_SIZE - 1 - i] = blendColor(top[ANALYSIS_SIZE - 1 - i], tr, w);
            right[i] = blendColor(right[i], tr, w);
            bottom[i] = blendColor(bottom[i], bl, w);
            left[ANALYSIS_SIZE - 1 - i] = blendColor(left[ANALYSIS_SIZE - 1 - i], bl, w);
            bottom[ANALYSIS_SIZE - 1 - i] = blendColor(bottom[ANALYSIS_SIZE - 1 - i], br, w);
            right[ANALYSIS_SIZE - 1 - i] = blendColor(right[ANALYSIS_SIZE - 1 - i], br, w);
        }
    }

    /**
     * Generates a 2D Coons-patch bilinear blend across the icon frame so transparent squircle corners
     * sit seamlessly over the local edge gradient.
     */
    private static Bitmap buildCoonsCenterBitmap(EdgeField f) {
        int[] out = new int[ANALYSIS_SIZE * ANALYSIS_SIZE];
        int tl = f.topLeftColor;
        int tr = f.topRightColor;
        int bl = f.bottomLeftColor;
        int br = f.bottomRightColor;

        for (int y = 0; y < ANALYSIS_SIZE; y++) {
            float v = y / (float) (ANALYSIS_SIZE - 1);
            int cLeft = f.leftEdge[y];
            int cRight = f.rightEdge[y];
            for (int x = 0; x < ANALYSIS_SIZE; x++) {
                float u = x / (float) (ANALYSIS_SIZE - 1);
                int tb = blendColor(f.topEdge[x], f.bottomEdge[x], v);
                int lr = blendColor(cLeft, cRight, u);
                int topCorner = blendColor(tl, tr, u);
                int botCorner = blendColor(bl, br, u);
                int cornerBi = blendColor(topCorner, botCorner, v);

                int r = clampInt(Color.red(tb) + Color.red(lr) - Color.red(cornerBi));
                int g = clampInt(Color.green(tb) + Color.green(lr) - Color.green(cornerBi));
                int b = clampInt(Color.blue(tb) + Color.blue(lr) - Color.blue(cornerBi));
                out[(y * ANALYSIS_SIZE) + x] = Color.rgb(r, g, b);
            }
        }
        Bitmap bmp = Bitmap.createBitmap(ANALYSIS_SIZE, ANALYSIS_SIZE, Bitmap.Config.ARGB_8888);
        bmp.setPixels(out, 0, ANALYSIS_SIZE, 0, 0, ANALYSIS_SIZE, ANALYSIS_SIZE);
        return bmp;
    }

    /**
     * Clips the Coons interior backing strictly inside the 2px-eroded icon alpha silhouette so no
     * backdrop pixels can ever protrude outside transparent-glyph icons when closing down to 1:1.
     */
    private static Bitmap buildMaskedCenterBitmap(Bitmap centerTile, Bitmap iconAnalysis) {
        int[] coons = new int[ANALYSIS_SIZE * ANALYSIS_SIZE];
        int[] icon = new int[ANALYSIS_SIZE * ANALYSIS_SIZE];
        int[] out = new int[ANALYSIS_SIZE * ANALYSIS_SIZE];
        centerTile.getPixels(coons, 0, ANALYSIS_SIZE, 0, 0, ANALYSIS_SIZE, ANALYSIS_SIZE);
        iconAnalysis.getPixels(icon, 0, ANALYSIS_SIZE, 0, 0, ANALYSIS_SIZE, ANALYSIS_SIZE);

        for (int y = 0; y < ANALYSIS_SIZE; y++) {
            int yUp = Math.max(0, y - 1);
            int yDn = Math.min(ANALYSIS_SIZE - 1, y + 1);
            int yUp2 = Math.max(0, y - 2);
            int yDn2 = Math.min(ANALYSIS_SIZE - 1, y + 2);
            for (int x = 0; x < ANALYSIS_SIZE; x++) {
                int xLt = Math.max(0, x - 1);
                int xRt = Math.min(ANALYSIS_SIZE - 1, x + 1);
                int xLt2 = Math.max(0, x - 2);
                int xRt2 = Math.min(ANALYSIS_SIZE - 1, x + 2);
                int idx = (y * ANALYSIS_SIZE) + x;
                int minA = icon[idx] >>> 24;
                if (minA > 0) {
                    minA = Math.min(minA, icon[(yUp * ANALYSIS_SIZE) + x] >>> 24);
                    minA = Math.min(minA, icon[(yDn * ANALYSIS_SIZE) + x] >>> 24);
                    minA = Math.min(minA, icon[(y * ANALYSIS_SIZE) + xLt] >>> 24);
                    minA = Math.min(minA, icon[(y * ANALYSIS_SIZE) + xRt] >>> 24);
                    minA = Math.min(minA, icon[(yUp2 * ANALYSIS_SIZE) + x] >>> 24);
                    minA = Math.min(minA, icon[(yDn2 * ANALYSIS_SIZE) + x] >>> 24);
                    minA = Math.min(minA, icon[(y * ANALYSIS_SIZE) + xLt2] >>> 24);
                    minA = Math.min(minA, icon[(y * ANALYSIS_SIZE) + xRt2] >>> 24);
                }
                out[idx] = minA <= 0 ? 0 : ((coons[idx] & 0x00FFFFFF) | (minA << 24));
            }
        }
        Bitmap bmp = Bitmap.createBitmap(ANALYSIS_SIZE, ANALYSIS_SIZE, Bitmap.Config.ARGB_8888);
        bmp.setPixels(out, 0, ANALYSIS_SIZE, 0, 0, ANALYSIS_SIZE, ANALYSIS_SIZE);
        return bmp;
    }

    private static Bitmap buildVerticalExtension(int[] edge, int meanColor, boolean isTop) {
        int[] out = new int[ANALYSIS_SIZE * EXT_DEPTH];
        for (int y = 0; y < EXT_DEPTH; y++) {
            // Preserve exact 1:1 icon edge color near the join (first 12%), then gently relax outward.
            float t = isTop
                    ? (1.0f - (y / (float) (EXT_DEPTH - 1)))
                    : (y / (float) (EXT_DEPTH - 1));
            float relax = smoothstep((t - 0.12f) / 0.88f) * 0.65f;
            for (int x = 0; x < ANALYSIS_SIZE; x++) {
                out[(y * ANALYSIS_SIZE) + x] = blendColor(edge[x], meanColor, relax);
            }
        }
        Bitmap bmp = Bitmap.createBitmap(ANALYSIS_SIZE, EXT_DEPTH, Bitmap.Config.ARGB_8888);
        bmp.setPixels(out, 0, ANALYSIS_SIZE, 0, 0, ANALYSIS_SIZE, EXT_DEPTH);
        return bmp;
    }

    private static Bitmap buildHorizontalExtension(int[] edge, int meanColor, boolean isLeft) {
        int[] out = new int[EXT_DEPTH * ANALYSIS_SIZE];
        for (int y = 0; y < ANALYSIS_SIZE; y++) {
            for (int x = 0; x < EXT_DEPTH; x++) {
                float t = isLeft
                        ? (1.0f - (x / (float) (EXT_DEPTH - 1)))
                        : (x / (float) (EXT_DEPTH - 1));
                float relax = smoothstep((t - 0.12f) / 0.88f) * 0.65f;
                out[(y * EXT_DEPTH) + x] = blendColor(edge[y], meanColor, relax);
            }
        }
        Bitmap bmp = Bitmap.createBitmap(EXT_DEPTH, ANALYSIS_SIZE, Bitmap.Config.ARGB_8888);
        bmp.setPixels(out, 0, EXT_DEPTH, 0, 0, EXT_DEPTH, ANALYSIS_SIZE);
        return bmp;
    }

    /**
     * Dissolves the measured outer stroke/glow band cleanly to 0% alpha <em>inside</em> the icon
     * boundary ({@code outerFade = 0.980f}) using a C2-continuous quintic ramp so stretched icons
     * exhibit zero bright/dark edge ring while central artwork stays 100% opaque and crisp.
     */
    private static Bitmap buildFeatheredIconBitmap(Bitmap src, EdgeField field) {
        int[] pixels = new int[FEATHER_SIZE * FEATHER_SIZE];
        src.getPixels(pixels, 0, FEATHER_SIZE, 0, 0, FEATHER_SIZE, FEATHER_SIZE);

        float outerFade = 0.980f;
        float band = field.hasStrokeOrGlow
                ? Math.max(0.18f, field.measuredRimFrac * 1.45f)
                : Math.max(0.115f, field.measuredRimFrac * 1.25f);
        band = Math.min(0.28f, band);
        float innerKeep = Math.max(0.62f, outerFade - band);
        float invSpan = 1.0f / Math.max(0.02f, outerFade - innerKeep);

        float boxCx = (field.boxL + field.boxR) * 0.5f;
        float boxCy = (field.boxT + field.boxB) * 0.5f;
        float invBoxHx = 1.0f / Math.max(0.05f, (field.boxR - field.boxL) * 0.5f);
        float invBoxHy = 1.0f / Math.max(0.05f, (field.boxB - field.boxT) * 0.5f);

        float minRayR = 1.0f;
        for (int i = 0; i < RAY_COUNT; i++) {
            if (field.contourR[i] < minRayR) {
                minRayR = field.contourR[i];
            }
        }
        float safeInnerR = innerKeep * Math.max(0.35f, minRayR);
        float safeInnerSq = safeInnerR * safeInnerR;
        float radToIdx = (float) (RAY_COUNT / (2.0d * Math.PI));
        float twoPi = (float) (2.0d * Math.PI);
        float invSize = 1.0f / FEATHER_SIZE;

        for (int y = 0; y < FEATHER_SIZE; y++) {
            float by = (((y + 0.5f) * invSize) - boxCy) * invBoxHy;
            float bySq = by * by;
            int row = y * FEATHER_SIZE;
            for (int x = 0; x < FEATHER_SIZE; x++) {
                float bx = (((x + 0.5f) * invSize) - boxCx) * invBoxHx;
                float rSq = (bx * bx) + bySq;
                if (rSq <= safeInnerSq) {
                    continue;
                }
                int idx = row + x;
                int argb = pixels[idx];
                int a = (argb >>> 24);
                if (a == 0) {
                    continue;
                }
                float theta = (float) Math.atan2(by, bx);
                if (theta < 0.0f) {
                    theta += twoPi;
                }
                float fIdx = theta * radToIdx;
                int i0 = ((int) fIdx) % RAY_COUNT;
                int i1 = (i0 + 1) % RAY_COUNT;
                float frac = fIdx - (int) fIdx;
                float rBound = Math.max(0.20f, lerp(field.contourR[i0], field.contourR[i1], frac));
                float r = (float) Math.sqrt(rSq) / rBound;

                if (r <= innerKeep) {
                    continue;
                }
                if (r >= outerFade) {
                    pixels[idx] = argb & 0x00FFFFFF;
                } else {
                    float factor = 1.0f - smootherstep((r - innerKeep) * invSpan);
                    int newA = Math.max(0, Math.min(255, Math.round(a * factor)));
                    pixels[idx] = (argb & 0x00FFFFFF) | (newA << 24);
                }
            }
        }

        Bitmap out = Bitmap.createBitmap(FEATHER_SIZE, FEATHER_SIZE, Bitmap.Config.ARGB_8888);
        out.setPixels(pixels, 0, FEATHER_SIZE, 0, 0, FEATHER_SIZE, FEATHER_SIZE);
        return out;
    }

    private static int pickGlyphPlateColor(int[] pixels) {
        long lumSum = 0;
        int count = 0;
        for (int px : pixels) {
            int a = (px >>> 24);
            if (a > 120) {
                int r = Color.red(px);
                int g = Color.green(px);
                int b = Color.blue(px);
                lumSum += (299L * r + 587L * g + 114L * b) / 1000L;
                count++;
            }
        }
        int avgLum = count > 0 ? (int) (lumSum / count) : 128;
        return avgLum > 180 ? 0xFF1C1D22 : 0xFFF4F6FA;
    }

    private static int averageValidSides(
            SideScanResult top, SideScanResult bottom, SideScanResult left, SideScanResult right) {
        SideScanResult[] list = {top, bottom, left, right};
        int sumR = 0;
        int sumG = 0;
        int sumB = 0;
        int hits = 0;
        for (SideScanResult s : list) {
            if (s.validCount > 0) {
                int avg = averageColors(s.colors);
                sumR += Color.red(avg);
                sumG += Color.green(avg);
                sumB += Color.blue(avg);
                hits++;
            }
        }
        return hits > 0 ? Color.rgb(sumR / hits, sumG / hits, sumB / hits) : 0xFF202124;
    }

    private static int averageColors(int[] colors) {
        long r = 0;
        long g = 0;
        long b = 0;
        for (int c : colors) {
            r += Color.red(c);
            g += Color.green(c);
            b += Color.blue(c);
        }
        int n = Math.max(1, colors.length);
        return Color.rgb((int) (r / n), (int) (g / n), (int) (b / n));
    }

    private static int[] filledArray(int len, int color) {
        int[] arr = new int[len];
        for (int i = 0; i < len; i++) {
            arr[i] = color;
        }
        return arr;
    }

    /** Zero-allocation channel-wise median using reusable scratch buffers and insertion sort. */
    private static int medianRgbRange(
            int[] samples,
            int startInclusive,
            int endExclusive,
            int[] rs,
            int[] gs,
            int[] bs) {
        int n = endExclusive - startInclusive;
        if (n <= 1) {
            return samples[startInclusive];
        }
        for (int i = 0; i < n; i++) {
            int c = samples[startInclusive + i];
            rs[i] = (c >> 16) & 0xFF;
            gs[i] = (c >> 8) & 0xFF;
            bs[i] = c & 0xFF;
        }
        insertionSort(rs, n);
        insertionSort(gs, n);
        insertionSort(bs, n);
        int mid = n >> 1;
        return 0xFF000000 | (rs[mid] << 16) | (gs[mid] << 8) | bs[mid];
    }

    private static void insertionSort(int[] arr, int n) {
        for (int i = 1; i < n; i++) {
            int key = arr[i];
            int j = i - 1;
            while (j >= 0 && arr[j] > key) {
                arr[j + 1] = arr[j];
                j--;
            }
            arr[j + 1] = key;
        }
    }

    /**
     * Integer perceptual squared color distance (BT.601-weighted, normalized to standard RGB^2
     * scale: {@code (2*dr^2 + 4*dg^2 + 3*db^2) / 3}) with zero floating-point sqrt overhead.
     */
    private static int perceptualDistSq(int c1, int c2) {
        int dr = ((c1 >> 16) & 0xFF) - ((c2 >> 16) & 0xFF);
        int dg = ((c1 >> 8) & 0xFF) - ((c2 >> 8) & 0xFF);
        int db = (c1 & 0xFF) - (c2 & 0xFF);
        return ((2 * dr * dr) + (4 * dg * dg) + (3 * db * db)) / 3;
    }

    private static int blendColor(int c1, int c2, float t) {
        float u = Math.max(0f, Math.min(1f, t));
        float inv = 1.0f - u;
        int r = Math.round((((c1 >> 16) & 0xFF) * inv) + (((c2 >> 16) & 0xFF) * u));
        int g = Math.round((((c1 >> 8) & 0xFF) * inv) + (((c2 >> 8) & 0xFF) * u));
        int b = Math.round(((c1 & 0xFF) * inv) + ((c2 & 0xFF) * u));
        return 0xFF000000 | (clampInt(r) << 16) | (clampInt(g) << 8) | clampInt(b);
    }

    private static int clampInt(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static float smoothstep(float x) {
        float t = Math.max(0.0f, Math.min(1.0f, x));
        return t * t * (3.0f - (2.0f * t));
    }

    private static float smootherstep(float x) {
        float t = Math.max(0.0f, Math.min(1.0f, x));
        return t * t * t * ((t * ((t * 6.0f) - 15.0f)) + 10.0f);
    }

    private static float lerp(float a, float b, float t) {
        return a + ((b - a) * t);
    }

    private static float intersectRayUnitRoundRectT(float dx, float dy, float rNorm) {
        float r = Math.max(0.0f, Math.min(1.0f, rNorm));
        float c = 1.0f - r;
        float adx = Math.abs(dx);
        float ady = Math.abs(dy);
        float tx = adx > 1e-5f ? (1.0f / adx) : 1e6f;
        float ty = ady > 1e-5f ? (1.0f / ady) : 1e6f;
        float tBox = Math.min(tx, ty);
        float px = dx * tBox;
        float py = dy * tBox;
        if (Math.abs(px) <= c || Math.abs(py) <= c) {
            return tBox;
        }
        float cx = (dx >= 0.0f ? 1.0f : -1.0f) * c;
        float cy = (dy >= 0.0f ? 1.0f : -1.0f) * c;
        float b = (dx * cx) + (dy * cy);
        float cVal = (cx * cx) + (cy * cy) - (r * r);
        float disc = Math.max(0.0f, (b * b) - cVal);
        return b + (float) Math.sqrt(disc);
    }

    private static boolean buildContourPoints(
            float baseL,
            float baseT,
            float baseR,
            float baseB,
            float iL,
            float iT,
            float iR,
            float iB,
            float boxL,
            float boxT,
            float boxR,
            float boxB,
            float sideProgress,
            float tailProgress,
            float tuckProgress,
            boolean centerPlacement,
            float scaledCardR,
            float[] contourUx,
            float[] contourUy,
            float[] outXY) {
        float topProgress = centerPlacement ? tailProgress : sideProgress;
        float iconW = Math.max(1.0f, iR - iL);
        float iconH = Math.max(1.0f, iB - iT);

        float edgeL = baseL + iL + (iconW * boxL);
        float edgeT = baseT + iT + (iconH * boxT);
        float edgeR = baseL + iL + (iconW * boxR);
        float edgeB = baseT + iT + (iconH * boxB);

        // Shrink target icon box strictly inside the opaque icon as tuckProgress -> 1.0
        // so the backdrop is physically smaller than the icon before fading out.
        if (tuckProgress > 0.001f) {
            float insetX = Math.max(1.0f, (edgeR - edgeL) * TUCK_INSET_FRAC) * tuckProgress;
            float insetY = Math.max(1.0f, (edgeB - edgeT) * TUCK_INSET_FRAC) * tuckProgress;
            edgeL += insetX;
            edgeT += insetY;
            edgeR -= insetX;
            edgeB -= insetY;
        }

        float cL = lerp(baseL, edgeL, sideProgress);
        float cT = lerp(baseT, edgeT, topProgress);
        float cR = lerp(baseR, edgeR, sideProgress);
        float cB = lerp(baseB, edgeB, tailProgress);
        float cW = cR - cL;
        float cH = cB - cT;
        if (cW <= 1.0f || cH <= 1.0f) {
            return false;
        }

        float rrNorm = Math.max(0.0f, Math.min(1.0f, scaledCardR / (Math.min(cW, cH) * 0.5f)));
        float halfW = cW * 0.5f;
        float cx = (cL + cR) * 0.5f;
        float cornerH = Math.min(cH * 0.5f, halfW);

        for (int i = 0; i < RAY_COUNT; i++) {
            float tRr = intersectRayUnitRoundRectT(RAY_COS[i], RAY_SIN[i], rrNorm);
            float mx = lerp(RAY_COS[i] * tRr, contourUx[i], sideProgress);
            float my = lerp(RAY_SIN[i] * tRr, contourUy[i], sideProgress);
            boolean topHalf = (my < 0.0f) || (my == 0.0f && i >= (RAY_COUNT / 2));
            outXY[i * 2] = cx + (mx * halfW);
            outXY[(i * 2) + 1] = topHalf
                    ? (cT + (cornerH * (1.0f + my)))
                    : ((cB - cornerH) + (cornerH * my));
        }
        return true;
    }

    /**
     * Renders the card-wide Coons/extension backdrop clipped along the smooth morph from Samsung's
     * rounded window card into a tucked contour strictly smaller than the opaque icon.
     */
    static final class SeamlessBackdropDrawable extends Drawable {
        private final IconAssets assets;

        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF dstRect = new RectF();
        private final Path clipPath = new Path();
        private final float[] tmpClipPts = new float[RAY_COUNT * 2];

        private float iconLeft;
        private float iconTop;
        private float iconRight;
        private float iconBottom;
        private int frameCardW;
        private int frameCardH;
        private boolean hasIconFrame;
        private float surroundAlpha;
        private float maskedAlpha;
        private float sideProgress;
        private float tailProgress;
        private float tuckProgress;
        private boolean centerPlacement;
        private float cardCornerRadius = -1.0f;
        private int masterAlpha = 255;

        private boolean clipPathDirty = true;
        private boolean clipPathValid;
        private int lastBoundsL;
        private int lastBoundsT;
        private int lastBoundsR;
        private int lastBoundsB;

        SeamlessBackdropDrawable(IconAssets assets) {
            this.assets = assets;
            this.bmpPaint.setFilterBitmap(true);
            this.bmpPaint.setDither(true);
            this.maskPaint.setFilterBitmap(true);
            this.maskPaint.setDither(true);
        }

        void setCardCornerRadius(float cardCornerRadius) {
            if (Math.abs(cardCornerRadius - this.cardCornerRadius) > 0.5f) {
                this.cardCornerRadius = cardCornerRadius;
                this.clipPathDirty = true;
                if (sideProgress > 0.002f || tailProgress > 0.002f || tuckProgress > 0.002f) {
                    invalidateSelf();
                }
            }
        }

        void setLayerAndMorph(
                float surroundAlpha,
                float maskedAlpha,
                float sideProgress,
                float tailProgress,
                float tuckProgress,
                boolean centerPlacement) {
            float clampedSurround = Math.max(0.0f, Math.min(1.0f, surroundAlpha));
            float clampedMasked = Math.max(0.0f, Math.min(1.0f, maskedAlpha));
            float clampedSide = Math.max(0.0f, Math.min(1.0f, sideProgress));
            float clampedTail = Math.max(0.0f, Math.min(1.0f, tailProgress));
            float clampedTuck = Math.max(0.0f, Math.min(1.0f, tuckProgress));
            boolean morphChanged = Math.abs(clampedSide - this.sideProgress) > 0.003f
                    || Math.abs(clampedTail - this.tailProgress) > 0.003f
                    || Math.abs(clampedTuck - this.tuckProgress) > 0.003f
                    || this.centerPlacement != centerPlacement;
            boolean alphaChanged = Math.abs(clampedSurround - this.surroundAlpha) > 0.005f
                    || Math.abs(clampedMasked - this.maskedAlpha) > 0.005f;
            this.surroundAlpha = clampedSurround;
            this.maskedAlpha = clampedMasked;
            this.sideProgress = clampedSide;
            this.tailProgress = clampedTail;
            this.tuckProgress = clampedTuck;
            this.centerPlacement = centerPlacement;
            if (morphChanged) {
                this.clipPathDirty = true;
            }
            if (morphChanged || alphaChanged) {
                invalidateSelf();
            }
        }

        void setIconFrame(float left, float top, float right, float bottom, int cardW, int cardH) {
            boolean changed = !hasIconFrame
                    || this.frameCardW != cardW
                    || this.frameCardH != cardH
                    || Math.abs(this.iconLeft - left) > 0.05f
                    || Math.abs(this.iconTop - top) > 0.05f
                    || Math.abs(this.iconRight - right) > 0.05f
                    || Math.abs(this.iconBottom - bottom) > 0.05f;
            this.iconLeft = left;
            this.iconTop = top;
            this.iconRight = right;
            this.iconBottom = bottom;
            this.frameCardW = cardW;
            this.frameCardH = cardH;
            this.hasIconFrame = right > left && bottom > top && cardW > 0 && cardH > 0;
            if (changed) {
                this.clipPathDirty = true;
                invalidateSelf();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.isEmpty()) {
                return;
            }
            int aOut = Math.round(masterAlpha * surroundAlpha);
            int aMask = Math.round(masterAlpha * maskedAlpha);
            if (aOut <= 0 && aMask <= 0) {
                return;
            }

            float w = b.width();
            float h = b.height();
            if (!hasIconFrame) {
                dstRect.set(b.left, b.top, b.right, b.bottom);
                if (aOut > 0) {
                    bmpPaint.setAlpha(aOut);
                    canvas.drawBitmap(assets.centerTile, null, dstRect, bmpPaint);
                }
                if (aMask > 0 && assets.maskedCenterTile != null) {
                    maskPaint.setAlpha(aMask);
                    canvas.drawBitmap(assets.maskedCenterTile, null, dstRect, maskPaint);
                }
                return;
            }

            float sx = frameCardW > 0 ? (w / frameCardW) : 1.0f;
            float sy = frameCardH > 0 ? (h / frameCardH) : 1.0f;
            float iL = Math.max(0f, Math.min(w, iconLeft * sx));
            float iT = Math.max(0f, Math.min(h, iconTop * sy));
            float iR = Math.max(iL, Math.min(w, iconRight * sx));
            float iB = Math.max(iT, Math.min(h, iconBottom * sy));

            int saveCount = -1;
            if (sideProgress > 0.002f || tailProgress > 0.002f || tuckProgress > 0.002f) {
                if (clipPathDirty
                        || b.left != lastBoundsL
                        || b.top != lastBoundsT
                        || b.right != lastBoundsR
                        || b.bottom != lastBoundsB) {
                    lastBoundsL = b.left;
                    lastBoundsT = b.top;
                    lastBoundsR = b.right;
                    lastBoundsB = b.bottom;
                    clipPathDirty = false;
                    float scaledCardR = cardCornerRadius >= 0.0f
                            ? (cardCornerRadius * Math.min(sx, sy))
                            : (Math.min(w, h) * 0.28f);
                    clipPathValid = buildContourPoints(
                            b.left,
                            b.top,
                            b.right,
                            b.bottom,
                            iL,
                            iT,
                            iR,
                            iB,
                            assets.boxL,
                            assets.boxT,
                            assets.boxR,
                            assets.boxB,
                            sideProgress,
                            tailProgress,
                            tuckProgress,
                            centerPlacement,
                            scaledCardR,
                            assets.contourUx,
                            assets.contourUy,
                            tmpClipPts);
                    if (clipPathValid) {
                        clipPath.rewind();
                        for (int i = 0; i < RAY_COUNT; i++) {
                            float px = tmpClipPts[i * 2];
                            float py = tmpClipPts[(i * 2) + 1];
                            if (i == 0) {
                                clipPath.moveTo(px, py);
                            } else {
                                clipPath.lineTo(px, py);
                            }
                        }
                        clipPath.close();
                    }
                }
                if (!clipPathValid) {
                    return;
                }
                saveCount = canvas.save();
                canvas.clipPath(clipPath);
            }

            if (aOut > 0) {
                bmpPaint.setAlpha(aOut);
                cornerPaint.setAlpha(aOut);

                // 0.75px seam-guard overlap avoids GPU subpixel cracks along scaled boundaries.
                final float pad = 0.75f;

                if (iL > 0.5f && iT > 0.5f) {
                    cornerPaint.setColor(assets.topLeftColor);
                    canvas.drawRect(b.left, b.top, b.left + iL + pad, b.top + iT + pad, cornerPaint);
                }
                if (w - iR > 0.5f && iT > 0.5f) {
                    cornerPaint.setColor(assets.topRightColor);
                    canvas.drawRect(b.left + iR - pad, b.top, b.right, b.top + iT + pad, cornerPaint);
                }
                if (iL > 0.5f && h - iB > 0.5f) {
                    cornerPaint.setColor(assets.bottomLeftColor);
                    canvas.drawRect(b.left, b.top + iB - pad, b.left + iL + pad, b.bottom, cornerPaint);
                }
                if (w - iR > 0.5f && h - iB > 0.5f) {
                    cornerPaint.setColor(assets.bottomRightColor);
                    canvas.drawRect(b.left + iR - pad, b.top + iB - pad, b.right, b.bottom, cornerPaint);
                }

                if (iT > 0.5f) {
                    dstRect.set(b.left + iL - pad, b.top, b.left + iR + pad, b.top + iT + pad);
                    canvas.drawBitmap(assets.topExt, null, dstRect, bmpPaint);
                }
                if (h - iB > 0.5f) {
                    dstRect.set(b.left + iL - pad, b.top + iB - pad, b.left + iR + pad, b.bottom);
                    canvas.drawBitmap(assets.bottomExt, null, dstRect, bmpPaint);
                }
                if (iL > 0.5f) {
                    dstRect.set(b.left, b.top + iT - pad, b.left + iL + pad, b.top + iB + pad);
                    canvas.drawBitmap(assets.leftExt, null, dstRect, bmpPaint);
                }
                if (w - iR > 0.5f) {
                    dstRect.set(b.left + iR - pad, b.top + iT - pad, b.right, b.top + iB + pad);
                    canvas.drawBitmap(assets.rightExt, null, dstRect, bmpPaint);
                }

                dstRect.set(b.left + iL, b.top + iT, b.left + iR, b.top + iB);
                canvas.drawBitmap(assets.centerTile, null, dstRect, bmpPaint);
            }

            if (aMask > 0 && assets.maskedCenterTile != null) {
                maskPaint.setAlpha(aMask);
                dstRect.set(b.left + iL, b.top + iT, b.left + iR, b.top + iB);
                canvas.drawBitmap(assets.maskedCenterTile, null, dstRect, maskPaint);
            }

            if (saveCount >= 0) {
                canvas.restoreToCount(saveCount);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            this.masterAlpha = Math.max(0, Math.min(255, alpha));
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            bmpPaint.setColorFilter(colorFilter);
            maskPaint.setColorFilter(colorFilter);
            cornerPaint.setColorFilter(colorFilter);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Renders the crisp original icon at 1:1 rest and smoothly cross-melts any outer border,
     * stroke, or edge glow into {@link SeamlessBackdropDrawable} as the floating card elongates.
     */
    static final class SeamlessForegroundDrawable extends Drawable {
        private final Drawable sharpDrawable;
        private final Bitmap featheredBitmap;
        private final Paint featheredPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF dstRect = new RectF();
        private float meltFraction;
        private int masterAlpha = 255;

        SeamlessForegroundDrawable(Drawable sharpDrawable, Bitmap featheredBitmap) {
            this.sharpDrawable = sharpDrawable;
            this.featheredBitmap = featheredBitmap;
            this.featheredPaint.setFilterBitmap(true);
        }

        void setMeltFraction(float fraction) {
            float clamped = Math.max(0f, Math.min(1f, fraction));
            if (Math.abs(clamped - this.meltFraction) > 0.01f) {
                this.meltFraction = clamped;
                invalidateSelf();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.isEmpty()) {
                return;
            }
            if (featheredBitmap == null || meltFraction <= 0.01f) {
                sharpDrawable.setBounds(b);
                sharpDrawable.setAlpha(masterAlpha);
                sharpDrawable.draw(canvas);
                return;
            }
            if (meltFraction < 0.99f) {
                int sharpA = Math.round(masterAlpha * (1.0f - meltFraction));
                if (sharpA > 0) {
                    sharpDrawable.setBounds(b);
                    sharpDrawable.setAlpha(sharpA);
                    sharpDrawable.draw(canvas);
                }
            }
            dstRect.set(b.left, b.top, b.right, b.bottom);
            featheredPaint.setAlpha(masterAlpha);
            canvas.drawBitmap(featheredBitmap, null, dstRect, featheredPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            this.masterAlpha = alpha;
            sharpDrawable.setAlpha(alpha);
            featheredPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            sharpDrawable.setColorFilter(colorFilter);
            featheredPaint.setColorFilter(colorFilter);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
