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

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Orvex Studio Telegram channel promotion: an animated welcome dialog shown once on the
 * very first launch, plus a reusable always-visible Telegram button.
 */
final class TelegramPromo {
    static final String CHANNEL_URL = "https://t.me/Orvex_Studio";
    private static final String TG_DEEP_LINK = "tg://resolve?domain=Orvex_Studio";
    private static final String PREFS = "orvex_promo";
    private static final String KEY_SEEN = "telegram_promo_seen";
    private static final int TG_BLUE = 0xFF2AABEE;
    private static final int TG_DARK = 0xFF1B6FD1;

    private TelegramPromo() {}

    private static boolean ar() {
        return "ar".equals(Locale.getDefault().getLanguage());
    }

    private static String s(String en, String arabic) {
        return ar() ? arabic : en;
    }

    private static int dp(Context c, int v) {
        return SettingsUiHelper.dp(c, v);
    }

    /** Opens the channel in the Telegram app, falling back to the browser. */
    static void openChannel(Context c) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(TG_DEEP_LINK));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return;
        } catch (Throwable ignored) {
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(CHANNEL_URL));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(c, CHANNEL_URL, Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ icon

    /** Telegram-style paper plane drawn with a Path so no image asset is needed. */
    static final class PlaneDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path wing = new Path();
        private final Path body = new Path();
        private final Path fold = new Path();
        private final int color;

        PlaneDrawable(int color) {
            this.color = color;
            wing.moveTo(92, 12); wing.lineTo(8, 45); wing.lineTo(34, 56); wing.close();
            body.moveTo(34, 56); body.lineTo(42, 88); body.lineTo(58, 66); body.close();
            fold.moveTo(34, 56); fold.lineTo(58, 66); fold.lineTo(92, 12); fold.close();
        }

        @Override
        public void draw(Canvas canvas) {
            int save = canvas.save();
            canvas.translate(getBounds().left, getBounds().top);
            canvas.scale(getBounds().width() / 100f, getBounds().height() / 100f);
            paint.setColor(color);
            canvas.drawPath(wing, paint);
            paint.setColor((color & 0x00FFFFFF) | 0xCC000000);
            canvas.drawPath(fold, paint);
            paint.setColor((color & 0x00FFFFFF) | 0x99000000);
            canvas.drawPath(body, paint);
            canvas.restoreToCount(save);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static View planeView(Context c, int sizeDp, int color) {
        View v = new View(c);
        v.setBackground(new PlaneDrawable(color));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    /** Round tonal Telegram icon button for toolbars. */
    static View createIconButton(Context c, int sizeDp) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(SettingsUiHelper.roundedRipple(c, 0x262AABEE, dp(c, sizeDp) / 2));
        f.setClickable(true);
        f.setContentDescription("Telegram");
        View plane = planeView(c, sizeDp / 2, TG_BLUE);
        int p = dp(c, sizeDp / 2);
        f.addView(plane, new FrameLayout.LayoutParams(p, p, Gravity.CENTER));
        f.setOnClickListener(v -> openChannel(c));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return f;
    }

    // ---------------------------------------------------------------- button

    /** A pill-shaped Telegram button with a gentle breathing animation. */
    static View createButton(Context c) {
        LinearLayout btn = new LinearLayout(c);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(c, 20), dp(c, 14), dp(c, 20), dp(c, 14));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, new int[] {TG_BLUE, TG_DARK});
        bg.setCornerRadius(dp(c, 28));
        btn.setBackground(bg);
        btn.setElevation(dp(c, 4));
        btn.setClickable(true);

        View icon = planeView(c, 22, Color.WHITE);
        ((LinearLayout.LayoutParams) icon.getLayoutParams()).rightMargin = dp(c, 10);
        btn.addView(icon);

        TextView label = new TextView(c);
        label.setText(s("Telegram  •  Orvex Studio", "تيليجرام  •  Orvex Studio"));
        label.setTextColor(Color.WHITE);
        label.setTextSize(16);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        btn.addView(label);

        btn.setOnClickListener(v -> openChannel(c));

        ObjectAnimator sx = ObjectAnimator.ofFloat(btn, View.SCALE_X, 1f, 1.03f);
        ObjectAnimator sy = ObjectAnimator.ofFloat(btn, View.SCALE_Y, 1f, 1.03f);
        for (ObjectAnimator a : new ObjectAnimator[] {sx, sy}) {
            a.setDuration(1100);
            a.setRepeatMode(ObjectAnimator.REVERSE);
            a.setRepeatCount(ObjectAnimator.INFINITE);
            a.setInterpolator(new AccelerateDecelerateInterpolator());
        }
        AnimatorSet pulse = new AnimatorSet();
        pulse.playTogether(sx, sy);
        btn.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { pulse.start(); }
            @Override public void onViewDetachedFromWindow(View v) { pulse.cancel(); }
        });
        return btn;
    }

    // ---------------------------------------------------------------- dialog

    /** Shows the animated welcome dialog only the first time the app is opened. */
    static void showIfFirstLaunch(Activity activity) {
        SharedPreferences p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (p.getBoolean(KEY_SEEN, false) || activity.isFinishing()) return;
        p.edit().putBoolean(KEY_SEEN, true).apply();
        activity.getWindow().getDecorView().postDelayed(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) showDialog(activity);
        }, 500);
    }

    private static void showDialog(Activity a) {
        final List<Animator> loops = new ArrayList<>();
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCancelable(true);

        FrameLayout host = new FrameLayout(a);
        host.setPadding(dp(a, 24), dp(a, 24), dp(a, 24), dp(a, 24));

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(a, 24), dp(a, 32), dp(a, 24), dp(a, 20));
        GradientDrawable cardBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF0F2027, 0xFF1B4F7A, 0xFF2AABEE});
        cardBg.setCornerRadius(dp(a, 32));
        card.setBackground(cardBg);
        host.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        // Icon with expanding rings
        FrameLayout iconBox = new FrameLayout(a);
        card.addView(iconBox, new LinearLayout.LayoutParams(dp(a, 120), dp(a, 120)));
        for (int i = 0; i < 2; i++) {
            View ring = new View(a);
            GradientDrawable rg = new GradientDrawable();
            rg.setShape(GradientDrawable.OVAL);
            rg.setStroke(dp(a, 2), 0xFFFFFFFF);
            ring.setBackground(rg);
            iconBox.addView(ring, new FrameLayout.LayoutParams(dp(a, 84), dp(a, 84), Gravity.CENTER));
            ObjectAnimator rx = ObjectAnimator.ofFloat(ring, View.SCALE_X, 1f, 1.45f);
            ObjectAnimator ry = ObjectAnimator.ofFloat(ring, View.SCALE_Y, 1f, 1.45f);
            ObjectAnimator ra = ObjectAnimator.ofFloat(ring, View.ALPHA, 0.7f, 0f);
            AnimatorSet set = new AnimatorSet();
            set.playTogether(rx, ry, ra);
            for (ObjectAnimator o : new ObjectAnimator[] {rx, ry, ra}) {
                o.setRepeatCount(ObjectAnimator.INFINITE);
                o.setDuration(1800);
                o.setStartDelay(i * 900L);
                o.setInterpolator(new DecelerateInterpolator());
            }
            loops.add(set);
        }
        FrameLayout disc = new FrameLayout(a);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(Color.WHITE);
        disc.setBackground(dg);
        disc.setElevation(dp(a, 6));
        iconBox.addView(disc, new FrameLayout.LayoutParams(dp(a, 84), dp(a, 84), Gravity.CENTER));
        View plane = planeView(a, 44, TG_BLUE);
        disc.addView(plane, new FrameLayout.LayoutParams(dp(a, 44), dp(a, 44), Gravity.CENTER));

        ObjectAnimator float1 = ObjectAnimator.ofFloat(disc, View.TRANSLATION_Y, -dp(a, 6), dp(a, 6));
        ObjectAnimator tilt = ObjectAnimator.ofFloat(plane, View.ROTATION, -8f, 8f);
        for (ObjectAnimator o : new ObjectAnimator[] {float1, tilt}) {
            o.setDuration(1600);
            o.setRepeatMode(ObjectAnimator.REVERSE);
            o.setRepeatCount(ObjectAnimator.INFINITE);
            o.setInterpolator(new AccelerateDecelerateInterpolator());
        }
        loops.add(float1);
        loops.add(tilt);

        TextView title = text(a, s("Join the Orvex Studio family", "انضم لعائلة Orvex Studio"),
                22, Color.WHITE, true);
        title.setPadding(0, dp(a, 12), 0, dp(a, 8));
        card.addView(title);

        TextView body = text(a, s(
                "Smoother animations are on the way. Be the first to get every new release.",
                "تحديثات وأنيميشن أنعم جاية في الطريق. كن أول واحد يوصله كل جديد."),
                14, 0xCCFFFFFF, false);
        card.addView(body);

        String[] perks = {
            s("⚡  Early builds & new animations first", "⚡  أحدث النسخ والأنيميشن قبل أي حد"),
            s("🛠  Fast fixes and direct support", "🛠  إصلاحات سريعة ودعم مباشر"),
            s("🎁  Exclusive presets & tweaks", "🎁  إعدادات وتعديلات حصرية")
        };
        List<View> staged = new ArrayList<>();
        LinearLayout perkBox = new LinearLayout(a);
        perkBox.setOrientation(LinearLayout.VERTICAL);
        perkBox.setPadding(0, dp(a, 16), 0, dp(a, 12));
        for (String perk : perks) {
            TextView t = text(a, perk, 14, Color.WHITE, false);
            t.setGravity(Gravity.START);
            t.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
            GradientDrawable tb = new GradientDrawable();
            tb.setColor(0x26FFFFFF);
            tb.setCornerRadius(dp(a, 14));
            t.setBackground(tb);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(a, 8);
            perkBox.addView(t, lp);
            staged.add(t);
            t.setAlpha(0f);
            t.setTranslationY(dp(a, 24));
        }
        card.addView(perkBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View join = createButton(a);
        ((TextView) ((LinearLayout) join).getChildAt(1))
                .setText(s("Join on Telegram", "انضم على تيليجرام"));
        join.setOnClickListener(v -> {
            openChannel(a);
            d.dismiss();
        });
        card.addView(join, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView later = text(a, s("Maybe later", "لاحقًا"), 13, 0x99FFFFFF, false);
        later.setPadding(dp(a, 16), dp(a, 14), dp(a, 16), dp(a, 4));
        later.setOnClickListener(v -> d.dismiss());
        card.addView(later);

        d.setContentView(host);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.65f);
        }

        // Entrance
        card.setAlpha(0f);
        card.setScaleX(0.8f);
        card.setScaleY(0.8f);
        card.setTranslationY(dp(a, 60));
        d.setOnShowListener(x -> {
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0)
                    .setDuration(520).setInterpolator(new OvershootInterpolator(1.1f)).start();
            for (int i = 0; i < staged.size(); i++) {
                staged.get(i).animate().alpha(1f).translationY(0)
                        .setStartDelay(350L + i * 140L).setDuration(380)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
            for (Animator an : loops) an.start();
        });
        d.setOnDismissListener(x -> {
            for (Animator an : loops) an.cancel();
        });
        d.show();
    }

    private static TextView text(Context c, String t, int sp, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
}
