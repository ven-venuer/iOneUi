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
package io.orvex.oneui.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.widget.SwitchCompat;
import java.util.List;
import java.util.function.Supplier;

/** Shared iOS-inspired programmatic UI builders for iOneUi settings activities. */
public final class SettingsUiHelper {

    public static final int ACCENT = 0xFF0A84FF;
    public static final int DESTRUCTIVE = 0xFFFF3B30;

    private SettingsUiHelper() {}

    public static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    public static boolean isDark(Context ctx) {
        int night = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    public static int bgColor(Context ctx) {
        return isDark(ctx) ? 0xFF000000 : 0xFFF2F2F7;
    }

    public static int cardColor(Context ctx) {
        return isDark(ctx) ? 0xFF1C1C1E : 0xFFFFFFFF;
    }

    public static int subtleFillColor(Context ctx) {
        return isDark(ctx) ? 0xFF2C2C2E : 0xFFE5E5EA;
    }

    public static int dividerColor(Context ctx) {
        return isDark(ctx) ? 0xFF38383A : 0xFFE5E5EA;
    }

    public static int textPrimary(Context ctx) {
        return isDark(ctx) ? 0xFFFFFFFF : 0xFF000000;
    }

    public static int textSecondary(Context ctx) {
        return isDark(ctx) ? 0xFF98989F : 0xFF6C6C70;
    }

    public static GradientDrawable createRoundedRect(int color, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static android.graphics.drawable.Drawable roundedRipple(Context ctx, int fillColor, int radiusPx) {
        int maskColor = isDark(ctx) ? 0x26FFFFFF : 0x1A000000;
        GradientDrawable content = createRoundedRect(fillColor, radiusPx);
        GradientDrawable mask = createRoundedRect(Color.WHITE, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(maskColor), content, mask);
    }

    public static void addSubpageHeader(
            LinearLayout parent, String title, String subtitle, View.OnClickListener onBack) {
        Context ctx = parent.getContext();
        LinearLayout topBar = new LinearLayout(ctx);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.setMargins(0, 0, 0, dp(ctx, 10));
        parent.addView(topBar, topLp);

        TextView backBtn = new TextView(ctx);
        backBtn.setText("\u2039  Back");
        backBtn.setTextSize(16f);
        backBtn.setTypeface(null, Typeface.BOLD);
        backBtn.setTextColor(ACCENT);
        backBtn.setPadding(dp(ctx, 12), dp(ctx, 7), dp(ctx, 14), dp(ctx, 7));
        backBtn.setBackground(roundedRipple(ctx, cardColor(ctx), dp(ctx, 16)));
        backBtn.setOnClickListener(onBack);
        topBar.addView(backBtn);

        TextView titleView = new TextView(ctx);
        titleView.setText(title);
        titleView.setTextSize(26f);
        titleView.setTypeface(null, Typeface.BOLD);
        titleView.setTextColor(textPrimary(ctx));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.setMargins(dp(ctx, 4), 0, 0, dp(ctx, 4));
        parent.addView(titleView, titleLp);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView subView = new TextView(ctx);
            subView.setText(subtitle);
            subView.setTextSize(13.5f);
            subView.setTextColor(textSecondary(ctx));
            subView.setLineSpacing(dp(ctx, 2), 1.0f);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.setMargins(dp(ctx, 4), 0, dp(ctx, 4), dp(ctx, 16));
            parent.addView(subView, subLp);
        }
    }

    public static LinearLayout createCard(LinearLayout parent, String headerTitle) {
        Context ctx = parent.getContext();
        if (headerTitle != null && !headerTitle.isEmpty()) {
            TextView header = new TextView(ctx);
            header.setText(headerTitle.toUpperCase());
            header.setTextSize(12f);
            header.setLetterSpacing(0.08f);
            header.setTypeface(null, Typeface.BOLD);
            header.setTextColor(ACCENT);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hLp.setMargins(dp(ctx, 12), dp(ctx, 10), dp(ctx, 14), dp(ctx, 8));
            parent.addView(header, hLp);
        }

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = createRoundedRect(cardColor(ctx), dp(ctx, 24));
        cardBg.setStroke(Math.max(1, dp(ctx, 1) / 2), dividerColor(ctx));
        card.setBackground(cardBg);
        card.setElevation(isDark(ctx) ? 0f : dp(ctx, 2));
        int pad = dp(ctx, 18);
        card.setPadding(pad, dp(ctx, 10), pad, dp(ctx, 10));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.setMargins(0, 0, 0, dp(ctx, 16));
        parent.addView(card, cLp);
        return card;
    }

    public static void addDivider(LinearLayout card) {
        Context ctx = card.getContext();
        View line = new View(ctx);
        line.setBackgroundColor(dividerColor(ctx));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1) / 2));
        lp.setMargins(0, dp(ctx, 4), 0, dp(ctx, 4));
        card.addView(line, lp);
    }

    private static void maybeAddDivider(LinearLayout card) {
        if (card.getChildCount() > 0) {
            addDivider(card);
        }
    }

    public static void addNavigationRow(
            LinearLayout card,
            String title,
            String subtitle,
            Supplier<String> badgeSupplier,
            View.OnClickListener onClick) {
        Context ctx = card.getContext();
        maybeAddDivider(card);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 4), dp(ctx, 10), dp(ctx, 4), dp(ctx, 10));
        row.setBackground(roundedRipple(ctx, Color.TRANSPARENT, dp(ctx, 14)));
        row.setOnClickListener(onClick);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(15.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setTextColor(textPrimary(ctx));
        textCol.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextSize(12.5f);
            tvSub.setTextColor(textSecondary(ctx));
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.setMargins(0, dp(ctx, 2), dp(ctx, 8), 0);
            textCol.addView(tvSub, subLp);
        }
        row.addView(textCol);

        TextView tvBadge = new TextView(ctx);
        tvBadge.setTextSize(13f);
        tvBadge.setTextColor(ACCENT);
        tvBadge.setTypeface(null, Typeface.BOLD);
        tvBadge.setPadding(dp(ctx, 6), 0, dp(ctx, 6), 0);
        row.addView(tvBadge);

        TextView chevron = new TextView(ctx);
        chevron.setText("\u203A");
        chevron.setTextSize(20f);
        chevron.setTextColor(textSecondary(ctx));
        row.addView(chevron);

        Runnable syncBadge = () -> {
            String badge = badgeSupplier != null ? badgeSupplier.get() : "";
            tvBadge.setText(badge);
            tvBadge.setVisibility(badge == null || badge.isEmpty() ? View.GONE : View.VISIBLE);
        };
        syncBadge.run();
        row.getViewTreeObserver().addOnWindowFocusChangeListener(hasFocus -> {
            if (hasFocus) {
                syncBadge.run();
            }
        });
        card.addView(row);
    }

    public static void addSwitch(
            LinearLayout card,
            SharedPreferences prefs,
            Runnable notifyFn,
            List<Runnable> refreshers,
            String title,
            String subtitle,
            String key,
            boolean def) {
        Context ctx = card.getContext();
        maybeAddDivider(card);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(ctx, 8), 0, dp(ctx, 8));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView label = new TextView(ctx);
        label.setText(title);
        label.setTextSize(15.5f);
        label.setTextColor(textPrimary(ctx));
        textCol.addView(label);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = new TextView(ctx);
            sub.setText(subtitle);
            sub.setTextSize(12.5f);
            sub.setTextColor(textSecondary(ctx));
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.setMargins(0, dp(ctx, 2), dp(ctx, 10), 0);
            textCol.addView(sub, sLp);
        }
        row.addView(textCol);

        ToggleSwitch sw = new ToggleSwitch(ctx);
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener((btn, isChecked) -> {
            prefs.edit().putBoolean(key, isChecked).apply();
            notifyFn.run();
        });
        row.setBackground(roundedRipple(ctx, Color.TRANSPARENT, dp(ctx, 14)));
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw);
        card.addView(row);

        refreshers.add(() -> sw.setChecked(prefs.getBoolean(key, def)));
    }

    public static void addSlider(
            LinearLayout card,
            SharedPreferences prefs,
            Runnable notifyFn,
            Runnable onPreviewChange,
            List<Runnable> refreshers,
            String title,
            String subtitle,
            String key,
            int def,
            int min,
            int max,
            String unit) {
        Context ctx = card.getContext();
        maybeAddDivider(card);

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(0, dp(ctx, 8), 0, dp(ctx, 8));

        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(ctx);
        label.setText(title);
        label.setTextSize(15f);
        label.setTextColor(textPrimary(ctx));
        label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topRow.addView(label);

        TextView valueLabel = new TextView(ctx);
        valueLabel.setTextSize(14f);
        valueLabel.setTypeface(null, Typeface.BOLD);
        valueLabel.setTextColor(ACCENT);
        topRow.addView(valueLabel);
        container.addView(topRow);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = new TextView(ctx);
            sub.setText(subtitle);
            sub.setTextSize(12f);
            sub.setTextColor(textSecondary(ctx));
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.setMargins(0, dp(ctx, 2), 0, dp(ctx, 4));
            container.addView(sub, sLp);
        }

        SeekBar seek = new SeekBar(ctx);
        seek.setMin(min);
        seek.setMax(max);
        int initial = clamp(prefs.getInt(key, def), min, max);
        seek.setProgress(initial);
        valueLabel.setText(formatValue(initial, unit));
        seek.setProgressTintList(ColorStateList.valueOf(ACCENT));
        seek.setThumbTintList(ColorStateList.valueOf(ACCENT));
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        skLp.setMargins(0, dp(ctx, 4), 0, 0);
        container.addView(seek, skLp);

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                valueLabel.setText(formatValue(progress, unit));
                if (fromUser) {
                    prefs.edit().putInt(key, progress).apply();
                    notifyFn.run();
                    if (onPreviewChange != null) {
                        onPreviewChange.run();
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {}
        });

        label.setOnLongClickListener(v -> {
            prefs.edit().putInt(key, def).apply();
            seek.setProgress(def);
            valueLabel.setText(formatValue(def, unit));
            notifyFn.run();
            if (onPreviewChange != null) {
                onPreviewChange.run();
            }
            return true;
        });

        card.addView(container);

        refreshers.add(() -> {
            int val = clamp(prefs.getInt(key, def), min, max);
            seek.setProgress(val);
            valueLabel.setText(formatValue(val, unit));
        });
    }

    public static void addSegmentedSelector(
            LinearLayout card,
            SharedPreferences prefs,
            Runnable notifyFn,
            Runnable onPreviewChange,
            List<Runnable> refreshers,
            String title,
            String key,
            int def,
            String[] labels) {
        Context ctx = card.getContext();
        maybeAddDivider(card);

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(0, dp(ctx, 8), 0, dp(ctx, 8));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(15f);
        tvTitle.setTextColor(textPrimary(ctx));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.setMargins(0, 0, 0, dp(ctx, 8));
        container.addView(tvTitle, tLp);

        LinearLayout track = new LinearLayout(ctx);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(createRoundedRect(subtleFillColor(ctx), dp(ctx, 12)));
        int pad = dp(ctx, 3);
        track.setPadding(pad, pad, pad, pad);

        final int[] selected = {clamp(prefs.getInt(key, def), 0, labels.length - 1)};
        Button[] buttons = new Button[labels.length];

        Runnable updateStyles = () -> {
            int sel = selected[0];
            for (int i = 0; i < buttons.length; i++) {
                boolean active = (i == sel);
                buttons[i].setBackground(createRoundedRect(
                        active ? ACCENT : Color.TRANSPARENT, dp(ctx, 9)));
                buttons[i].setTextColor(active ? Color.WHITE : textSecondary(ctx));
                buttons[i].setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            }
        };

        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Button btn = new Button(ctx);
            btn.setText(labels[i]);
            btn.setAllCaps(false);
            btn.setTextSize(13.5f);
            btn.setMinHeight(0);
            btn.setMinimumHeight(0);
            btn.setPadding(dp(ctx, 8), dp(ctx, 8), dp(ctx, 8), dp(ctx, 8));
            btn.setStateListAnimator(null);
            btn.setOnClickListener(v -> {
                selected[0] = idx;
                prefs.edit().putInt(key, idx).apply();
                updateStyles.run();
                notifyFn.run();
                if (onPreviewChange != null) {
                    onPreviewChange.run();
                }
            });
            buttons[i] = btn;
            track.addView(btn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        updateStyles.run();
        container.addView(track);
        card.addView(container);

        refreshers.add(() -> {
            selected[0] = clamp(prefs.getInt(key, def), 0, labels.length - 1);
            updateStyles.run();
        });
    }

    private static String formatValue(int val, String unit) {
        return unit != null && !unit.isEmpty() ? val + " " + unit : String.valueOf(val);
    }

    private static int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }
}
