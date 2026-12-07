/*
 * iOneUi - Xposed module for One UI animations
 * Copyright (C) 2026 Orvex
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
package io.orvex.oneui.settings;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.CompoundButton;

/**
 * Modern iOS-style toggle: pill track that cross-fades colour, a soft-shadowed thumb that
 * slides with a light overshoot and stretches while pressed. Drop-in CompoundButton.
 */
public final class ToggleSwitch extends CompoundButton {
    private static final int ON = 0xFF34C759;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArgbEvaluator evaluator = new ArgbEvaluator();
    private final int offColor;
    private final float density;
    private float progress;
    private float press;
    private ValueAnimator progressAnim;
    private ValueAnimator pressAnim;

    public ToggleSwitch(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        offColor = SettingsUiHelper.isDark(context) ? 0xFF39393D : 0xFFE5E5EA;
        setButtonDrawable(null);
        setBackground(null);
        setClickable(true);
        setFocusable(true);
        progress = isChecked() ? 1f : 0f;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(Math.round(52 * density), Math.round(32 * density));
    }

    @Override
    public void setChecked(boolean checked) {
        boolean changed = checked != isChecked();
        super.setChecked(checked);
        animateProgress(checked ? 1f : 0f, changed && isLaidOut() && isAttachedToWindow());
    }

    @Override
    public void toggle() {
        super.toggle();
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    @Override
    public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        if (!isLaidOut()) return;
        if (pressAnim != null) pressAnim.cancel();
        pressAnim = ValueAnimator.ofFloat(press, pressed ? 1f : 0f);
        pressAnim.setDuration(130);
        pressAnim.setInterpolator(new DecelerateInterpolator());
        pressAnim.addUpdateListener(a -> {
            press = (float) a.getAnimatedValue();
            invalidate();
        });
        pressAnim.start();
    }

    private void animateProgress(float target, boolean animate) {
        if (progressAnim != null) progressAnim.cancel();
        if (!animate) {
            progress = target;
            invalidate();
            return;
        }
        progressAnim = ValueAnimator.ofFloat(progress, target);
        progressAnim.setDuration(280);
        progressAnim.setInterpolator(new OvershootInterpolator(0.9f));
        progressAnim.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        progressAnim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (progressAnim != null) progressAnim.cancel();
        if (pressAnim != null) pressAnim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float clamped = Math.max(0f, Math.min(1f, progress));
        paint.setColor((int) evaluator.evaluate(clamped, offColor, ON));
        canvas.drawRoundRect(0, 0, w, h, h / 2f, h / 2f, paint);

        float pad = 2f * density;
        float thumbH = h - 2f * pad;
        float thumbW = thumbH + press * 5f * density;
        float left = pad + progress * (w - 2f * pad - thumbW);
        float top = pad;
        paint.setColor(0x26000000);
        canvas.drawRoundRect(left, top + density, left + thumbW, top + thumbH + density,
                thumbH / 2f, thumbH / 2f, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(left, top, left + thumbW, top + thumbH, thumbH / 2f, thumbH / 2f, paint);
    }
}
