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

import android.animation.ObjectAnimator;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.view.Display;
import android.view.Gravity;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import io.orvex.oneui.R;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Launcher and LSPosed module settings screen for iOneUi with full real-time controls
 * for the lock screen unlock fly-in animation.
 */
public final class MainActivity extends AppCompatActivity {
    private SharedPreferences prefs;
    private int bgColor;
    private int cardColor;
    private int textColor;
    private int subTextColor;
    private int accentColor;
    private final List<Runnable> uiRefreshers = new ArrayList<>();

    private final SharedPreferences.OnSharedPreferenceChangeListener prefNotifier =
            (sharedPreferences, key) -> {
                try {
                    getContentResolver().notifyChange(SettingsProvider.URI, null);
                } catch (Throwable ignored) {
                }
            };

    private interface ValueFormatter {
        String format(int value);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        this.prefs = ModulePrefs.openStore(this);
        this.prefs.registerOnSharedPreferenceChangeListener(this.prefNotifier);
        boolean xposedPrefsActive = ModulePrefs.isWorldReadableAvailable(this);

        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        this.bgColor = night ? 0xFF000000 : 0xFFF2F2F7;
        this.cardColor = night ? 0xFF1C1C1E : 0xFFFFFFFF;
        this.textColor = night ? 0xFFFFFFFF : 0xFF111111;
        this.subTextColor = night ? 0x99EBEBF5 : 0x993C3C43;
        this.accentColor = 0xFF0A84FF;

        getWindow().setStatusBarColor(this.bgColor);
        getWindow().setNavigationBarColor(this.bgColor);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(32));

        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        heroLp.bottomMargin = dp(16);
        root.addView(buildHero(xposedPrefsActive), heroLp);

        View telegramButton = TelegramPromo.createButton(this);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tgLp.bottomMargin = dp(16);
        root.addView(telegramButton, tgLp);

        // Master Card
        LinearLayout generalCard = createCard(root, "General");
        addSwitch(
                generalCard,
                getString(R.string.enable_module_hooks),
                ModulePrefs.KEY_ENABLED,
                ModulePrefs.DEF_ENABLED);

        addSpacer(root, 16);

        // Lock Screen Unlock Animation Card
        LinearLayout unlockCard = createCard(root, "Lock Screen Unlock Animation");
        addSwitch(
                unlockCard,
                "Enable Home Screen Fly-In",
                ModulePrefs.KEY_UNLOCK_ENABLED,
                ModulePrefs.DEF_UNLOCK_ENABLED);
        addSwitch(
                unlockCard,
                "Animate Dock (Hotseat) & Search Bar",
                ModulePrefs.KEY_UNLOCK_INCLUDE_DOCK,
                ModulePrefs.DEF_UNLOCK_INCLUDE_DOCK);

        addSegmentedSelector(
                unlockCard,
                "Wave Direction Mode",
                ModulePrefs.KEY_UNLOCK_DIRECTION,
                ModulePrefs.DEF_UNLOCK_DIRECTION,
                new String[] {"Center Radial", "Bottom-Up", "Top-Down"});

        addSlider(
                unlockCard,
                "Duration",
                "Settling time for icons and widgets",
                ModulePrefs.KEY_UNLOCK_DURATION,
                150,
                1000,
                10,
                ModulePrefs.DEF_UNLOCK_DURATION,
                v -> v + " ms");

        addSlider(
                unlockCard,
                "Start Scale",
                "Initial zoom size of icons and widgets flying in",
                ModulePrefs.KEY_UNLOCK_SCALE,
                110,
                300,
                5,
                ModulePrefs.DEF_UNLOCK_SCALE,
                v -> String.format(Locale.US, "%.2f×", v / 100.0f));

        addSlider(
                unlockCard,
                "3D Radial Spread",
                "How far outward from the focal center items originate",
                ModulePrefs.KEY_UNLOCK_SPREAD,
                0,
                200,
                5,
                ModulePrefs.DEF_UNLOCK_SPREAD,
                v -> v + "%");

        addSlider(
                unlockCard,
                "Wave Stagger",
                "Delay between center icons and outer rings",
                ModulePrefs.KEY_UNLOCK_STAGGER,
                0,
                100,
                2,
                ModulePrefs.DEF_UNLOCK_STAGGER,
                v -> v + " ms");

        addSlider(
                unlockCard,
                "Widget Extra Delay",
                "Extra delay so large 2×2 widgets fly in after center icons",
                ModulePrefs.KEY_UNLOCK_WIDGET_DELAY,
                0,
                160,
                5,
                ModulePrefs.DEF_UNLOCK_WIDGET_DELAY,
                v -> v + " ms");

        addSlider(
                unlockCard,
                "Spring Bounciness",
                "Overshoot amount (12% matches smooth iOS / video curve)",
                ModulePrefs.KEY_UNLOCK_BOUNCE,
                0,
                100,
                2,
                ModulePrefs.DEF_UNLOCK_BOUNCE,
                v -> v + "%");

        addSlider(
                unlockCard,
                "Fade-In Speed",
                "How quickly items become fully opaque during flight",
                ModulePrefs.KEY_UNLOCK_FADE,
                50,
                400,
                10,
                ModulePrefs.DEF_UNLOCK_FADE,
                v -> v + "%");

        addSlider(
                unlockCard,
                "Focal Center X",
                "Horizontal origin of the radial wave (50% = center)",
                ModulePrefs.KEY_UNLOCK_ANCHOR_X,
                0,
                100,
                2,
                ModulePrefs.DEF_UNLOCK_ANCHOR_X,
                v -> v + "%");

        addSlider(
                unlockCard,
                "Focal Center Y",
                "Vertical origin of the radial wave (52% = icon grid center)",
                ModulePrefs.KEY_UNLOCK_ANCHOR_Y,
                0,
                100,
                2,
                ModulePrefs.DEF_UNLOCK_ANCHOR_Y,
                v -> v + "%");

        addSpacer(root, 16);

        // Unlock into Open App Card
        LinearLayout appCard = createCard(root, "Unlock Into Open App");
        addSwitch(
                appCard,
                "Enable Open App Zoom",
                ModulePrefs.KEY_APP_UNLOCK_ENABLED,
                ModulePrefs.DEF_APP_UNLOCK_ENABLED);

        addSlider(
                appCard,
                "App Start Scale",
                "Initial zoom size when unlocking directly into an open app",
                ModulePrefs.KEY_APP_ZOOM_SCALE,
                100,
                160,
                1,
                ModulePrefs.DEF_APP_ZOOM_SCALE,
                v -> v + "%");

        addSlider(
                appCard,
                "App Zoom Duration",
                "Duration of the open app zoom transition",
                ModulePrefs.KEY_APP_ZOOM_DURATION,
                150,
                800,
                10,
                ModulePrefs.DEF_APP_ZOOM_DURATION,
                v -> v + " ms");

        // App Open & Close
        LinearLayout transCard = createCard(root, "App Open & Close");
        SettingsUiHelper.addNavigationRow(
                transCard,
                "CPI Genie & ba31k App Motion",
                "CherryPick 0.3.20 coupled 3-row Genie deformation, droplet corners & ba31k engine",
                () -> {
                    if (prefs.getBoolean(
                            ModulePrefs.KEY_BA31K_ENABLED, ModulePrefs.DEF_BA31K_ENABLED)) {
                        return "ba31k";
                    }
                    return prefs.getBoolean(
                                    ModulePrefs.KEY_GENIE_ENABLED, ModulePrefs.DEF_GENIE_ENABLED)
                            ? prefs.getInt(
                                            ModulePrefs.KEY_GENIE_STRENGTH,
                                            ModulePrefs.DEF_GENIE_STRENGTH)
                                    + "%"
                            : "Off";
                },
                v -> startActivity(new android.content.Intent(this, GenieAnimationActivity.class)));
        SettingsUiHelper.addNavigationRow(
                transCard,
                "Home Icons & Wallpaper",
                "Sync Home screen icons and wallpaper zoom with App Open & Close",
                () -> {
                    if (!prefs.getBoolean(
                            ModulePrefs.KEY_HOME_WP_SYNC_ENABLED,
                            ModulePrefs.DEF_HOME_WP_SYNC_ENABLED)) {
                        return "Off";
                    }
                    boolean iconsOn = prefs.getBoolean(
                            ModulePrefs.KEY_HOME_ICON_ANIM_ENABLED,
                            ModulePrefs.DEF_HOME_ICON_ANIM_ENABLED);
                    boolean wpOn = prefs.getBoolean(
                            ModulePrefs.KEY_WALLPAPER_ANIM_ENABLED,
                            ModulePrefs.DEF_WALLPAPER_ANIM_ENABLED);
                    if (!iconsOn && !wpOn) {
                        return "Off";
                    }
                    if (iconsOn && wpOn) {
                        return prefs.getInt(
                                        ModulePrefs.KEY_HOME_ICON_SCALE,
                                        ModulePrefs.DEF_HOME_ICON_SCALE)
                                + "% / "
                                + prefs.getInt(
                                        ModulePrefs.KEY_WALLPAPER_ZOOM_SCALE,
                                        ModulePrefs.DEF_WALLPAPER_ZOOM_SCALE)
                                + "%";
                    }
                    return iconsOn
                            ? "Icons "
                                    + prefs.getInt(
                                            ModulePrefs.KEY_HOME_ICON_SCALE,
                                            ModulePrefs.DEF_HOME_ICON_SCALE)
                                    + "%"
                            : "WP "
                                    + prefs.getInt(
                                            ModulePrefs.KEY_WALLPAPER_ZOOM_SCALE,
                                            ModulePrefs.DEF_WALLPAPER_ZOOM_SCALE)
                                    + "%";
                },
                v -> startActivity(
                        new android.content.Intent(this, HomeWallpaperAnimActivity.class)));
        addSwitch(
                transCard,
                "Eliminate Transparency & Ghosting",
                ModulePrefs.KEY_APP_NO_TRANSPARENCY,
                ModulePrefs.DEF_APP_NO_TRANSPARENCY);
        addSwitch(
                transCard,
                "Unified Single-Piece Icon Morph",
                ModulePrefs.KEY_APP_SINGLE_PIECE,
                ModulePrefs.DEF_APP_SINGLE_PIECE);
        addSegmentedSelector(
                transCard,
                "Icon Animation Placement",
                ModulePrefs.KEY_APP_ICON_FIT_MODE,
                ModulePrefs.DEF_APP_ICON_FIT_MODE,
                new String[] {"Default", "Center", "Top"});

        // Animation stability under rapid interruption
        LinearLayout stabilityCard = createCard(root, "Animation Stability");
        addSwitch(
                stabilityCard,
                "Smooth Retarget on Interruption",
                ModulePrefs.KEY_ANIM_RETARGET,
                ModulePrefs.DEF_ANIM_RETARGET);
        addSwitch(
                stabilityCard,
                "Transition Watchdog",
                ModulePrefs.KEY_ANIM_WATCHDOG,
                ModulePrefs.DEF_ANIM_WATCHDOG);
        addSwitch(
                stabilityCard,
                "Limit Floating Players",
                ModulePrefs.KEY_ANIM_PLAYER_CAP,
                ModulePrefs.DEF_ANIM_PLAYER_CAP);
        addSwitch(
                stabilityCard,
                "Optimize Blur Pipeline",
                ModulePrefs.KEY_ANIM_BLUR_OPT,
                ModulePrefs.DEF_ANIM_BLUR_OPT);
        addSwitch(
                stabilityCard,
                "Time Dilation Under Jank",
                ModulePrefs.KEY_ANIM_TIME_DILATE,
                ModulePrefs.DEF_ANIM_TIME_DILATE);
        addSwitch(
                stabilityCard,
                "Coalesce Spring Updates",
                ModulePrefs.KEY_ANIM_SPRING_COALESCE,
                ModulePrefs.DEF_ANIM_SPRING_COALESCE);

        addSpacer(root, 16);

        // CPI-style Frame Pacing & Display Refresh Synchronization
        LinearLayout pacingCard = createCard(root, "Frame Pacing (CPI)");
        TextView displayInfo = createLabel(formatDisplaySummary(), 12, this.accentColor, true);
        displayInfo.setPadding(0, dp(2), 0, dp(6));
        pacingCard.addView(displayInfo);
        this.uiRefreshers.add(() -> displayInfo.setText(formatDisplaySummary()));
        addSwitch(
                pacingCard,
                "Enable Frame Pacing",
                "Uses display VSync timestamps to pace unlock animations, Genie captures, and jank clamping without millisecond rounding.",
                ModulePrefs.KEY_FRAME_PACING_ENABLED,
                ModulePrefs.DEF_FRAME_PACING_ENABLED);
        addSwitch(
                pacingCard,
                "Frame Pacing for 165 Hz",
                "Synchronises sampling with even display intervals on 150–240 Hz screens. Window animations follow the system rate.",
                ModulePrefs.KEY_HIGH_REFRESH_PACING,
                ModulePrefs.DEF_HIGH_REFRESH_PACING);
        addSwitch(
                pacingCard,
                "Thermal & Power-Saver Throttling",
                "Scales heavy transition captures to 45 FPS in Power Saver and 30 FPS under severe thermal load.",
                ModulePrefs.KEY_THERMAL_PACING,
                ModulePrefs.DEF_THERMAL_PACING);

        addSpacer(root, 16);

        // Dedicated control page for exiting apps not placed on Home screen
        LinearLayout noTargetCard = createCard(root, "App Exit (No Home Icon)");
        SettingsUiHelper.addNavigationRow(
                noTargetCard,
                "Center Shrink & Fade",
                "Shrink app straight to screen center with customizable fade",
                () -> prefs.getBoolean(
                                ModulePrefs.KEY_NO_TARGET_ENABLED,
                                ModulePrefs.DEF_NO_TARGET_ENABLED)
                        ? prefs.getInt(
                                        ModulePrefs.KEY_NO_TARGET_END_SCALE,
                                        ModulePrefs.DEF_NO_TARGET_END_SCALE)
                                + "%"
                        : "Off",
                v -> startActivity(new android.content.Intent(this, NoTargetCloseActivity.class)));

        // Reset Button
        Button resetBtn = new Button(this);
        resetBtn.setText("Reset to Video Defaults");
        resetBtn.setAllCaps(false);
        resetBtn.setTextColor(SettingsUiHelper.DESTRUCTIVE);
        GradientDrawable resetBg = new GradientDrawable();
        resetBg.setColor(this.cardColor);
        resetBg.setCornerRadius(dp(24));
        resetBg.setStroke(dp(1), 0x55FF3B30);
        resetBtn.setBackground(resetBg);
        resetBtn.setStateListAnimator(null);
        LinearLayout.LayoutParams resetLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        resetLp.topMargin = dp(20);
        resetBtn.setOnClickListener(v -> {
            this.prefs.edit().clear().apply();
            refreshAll();
        });
        root.addView(resetBtn, resetLp);

        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(this.bgColor);
        ScrollView scrollView = new ScrollView(this);
        scrollView.setClipToPadding(false);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scrollView.addView(root);
        container.addView(scrollView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        final TextView[] barTitle = new TextView[1];
        final View[] barLine = new View[1];
        LinearLayout topBar = buildTopBar(barTitle, barLine);
        container.addView(topBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP));

        container.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
            topBar.setPadding(0, bars.top, 0, 0);
            scrollView.setPadding(0, bars.top + dp(56), 0, bars.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        scrollView.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            float f = Math.max(0f, Math.min(1f, y / (float) dp(90)));
            topBar.setBackgroundColor(((int) (0xF0 * f) << 24) | (this.bgColor & 0x00FFFFFF));
            barTitle[0].setAlpha(f);
            barTitle[0].setTranslationY((1f - f) * dp(6));
            barLine[0].setAlpha(f);
        });
        setContentView(container);
        topBar.setAlpha(0f);
        topBar.animate().alpha(1f).setDuration(500).start();
        playEntrance(root);
        TelegramPromo.showIfFirstLaunch(this);

        refreshAll();
    }

    /** Slim sticky top bar: logo badge, title that fades in on scroll, Telegram icon button. */
    private LinearLayout buildTopBar(TextView[] titleOut, View[] lineOut) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), 0, dp(16), 0);

        TextView badge = new TextView(this);
        badge.setText("i");
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(19);
        badge.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        GradientDrawable bb = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[] {0xFF0A84FF, 0xFFBF5AF2});
        bb.setCornerRadius(dp(11));
        badge.setBackground(bb);
        row.addView(badge, new LinearLayout.LayoutParams(dp(34), dp(34)));

        TextView t = createLabel(getString(R.string.app_name), 18, this.textColor, true);
        t.setAlpha(0f);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = dp(10);
        row.addView(t, tLp);
        titleOut[0] = t;

        row.addView(TelegramPromo.createIconButton(this, 40));
        wrap.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));

        View line = new View(this);
        line.setBackgroundColor(SettingsUiHelper.dividerColor(this));
        line.setAlpha(0f);
        wrap.addView(line, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
        lineOut[0] = line;
        return wrap;
    }

    /** Gradient hero header with live status pill and softly drifting decorative orbs. */
    private View buildHero(boolean active) {
        FrameLayout hero = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF0A84FF, 0xFF5E5CE6, 0xFFBF5AF2});
        bg.setCornerRadius(dp(28));
        hero.setBackground(bg);
        hero.setClipToOutline(true);
        hero.setElevation(dp(6));

        View orb1 = orb(150, 0x22FFFFFF);
        FrameLayout.LayoutParams o1 = new FrameLayout.LayoutParams(dp(150), dp(150),
                Gravity.TOP | Gravity.END);
        o1.topMargin = -dp(40);
        o1.rightMargin = -dp(40);
        hero.addView(orb1, o1);
        View orb2 = orb(110, 0x18FFFFFF);
        FrameLayout.LayoutParams o2 = new FrameLayout.LayoutParams(dp(110), dp(110),
                Gravity.BOTTOM | Gravity.START);
        o2.bottomMargin = -dp(36);
        o2.leftMargin = -dp(28);
        hero.addView(orb2, o2);
        drift(orb1, -dp(14), dp(10), 5200);
        drift(orb2, dp(12), -dp(10), 6400);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(24), dp(22), dp(22));
        hero.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        TextView name = createLabel(getString(R.string.app_name), 32, Color.WHITE, true);
        content.addView(name);

        TextView tagline = createLabel("Smooth, fluid motion for One UI", 14, 0xE6FFFFFF, false);
        tagline.setPadding(0, dp(2), 0, dp(14));
        content.addView(tagline);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(12), dp(7), dp(14), dp(7));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(0x33FFFFFF);
        pillBg.setCornerRadius(dp(20));
        pill.setBackground(pillBg);

        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(active ? 0xFF30D158 : 0xFFFF9F0A);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotLp.rightMargin = dp(8);
        pill.addView(dot, dotLp);
        pill.addView(createLabel(active ? "Module active" : "Module inactive", 13,
                Color.WHITE, true));
        content.addView(pill, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (active) {
            ObjectAnimator blink = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.35f);
            blink.setDuration(1100);
            blink.setRepeatMode(ObjectAnimator.REVERSE);
            blink.setRepeatCount(ObjectAnimator.INFINITE);
            loopWhileAttached(dot, blink);
        }

        String detail = (active
                ? getString(R.string.status_active)
                : getString(R.string.status_inactive))
                + "\nChanges apply immediately on the next lock screen unlock.";
        TextView info = createLabel(detail, 12, 0xCCFFFFFF, false);
        info.setPadding(dp(2), dp(12), 0, 0);
        content.addView(info);
        return hero;
    }

    private View orb(int sizeDp, int color) {
        View v = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        v.setBackground(g);
        return v;
    }

    private void drift(View v, float dx, float dy, long durationMs) {
        ObjectAnimator ax = ObjectAnimator.ofFloat(v, View.TRANSLATION_X, 0f, dx);
        ObjectAnimator ay = ObjectAnimator.ofFloat(v, View.TRANSLATION_Y, 0f, dy);
        for (ObjectAnimator a : new ObjectAnimator[] {ax, ay}) {
            a.setDuration(durationMs);
            a.setRepeatMode(ObjectAnimator.REVERSE);
            a.setRepeatCount(ObjectAnimator.INFINITE);
            a.setInterpolator(new AccelerateDecelerateInterpolator());
            loopWhileAttached(v, a);
        }
    }

    private static void loopWhileAttached(View v, ObjectAnimator a) {
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { a.start(); }
            @Override public void onViewDetachedFromWindow(View view) { a.cancel(); }
        });
    }

    /** Staggered fade + slide-up for every top-level block on the main screen. */
    private void playEntrance(LinearLayout root) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(dp(22));
            child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(Math.min(i * 45L, 450L))
                    .setDuration(420)
                    .setInterpolator(new DecelerateInterpolator(1.6f))
                    .start();
        }
    }

    @Override
    protected void onDestroy() {
        if (this.prefs != null) {
            this.prefs.unregisterOnSharedPreferenceChangeListener(this.prefNotifier);
        }
        super.onDestroy();
    }

    private void addSegmentedSelector(
            LinearLayout card, String titleText, String key, int defVal, String[] labels) {
        TextView title = createLabel(titleText, 15, this.textColor, false);
        title.setPadding(0, dp(12), 0, dp(6));
        card.addView(title);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final Button[] buttons = new Button[labels.length];

        for (int i = 0; i < labels.length; i++) {
            final int mode = i;
            Button b = new Button(this);
            b.setText(labels[i]);
            b.setAllCaps(false);
            b.setTextSize(12f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1.0f);
            if (i > 0) {
                lp.setMarginStart(dp(6));
            }
            b.setOnClickListener(v -> {
                this.prefs.edit().putInt(key, mode).apply();
                refreshAll();
            });
            buttons[i] = b;
            row.addView(b, lp);
        }

        this.uiRefreshers.add(() -> {
            int current = this.prefs.getInt(key, defVal);
            for (int i = 0; i < buttons.length; i++) {
                boolean selected = (i == current);
                buttons[i].setTextColor(selected ? 0xFFFFFFFF : this.textColor);
                buttons[i].setBackground(createRoundedRect(
                        selected ? this.accentColor : (this.bgColor | 0xFF000000), dp(12)));
            }
        });

        card.addView(row);
    }

    private void addSwitch(LinearLayout card, String label, String key, boolean defVal) {
        addSwitch(card, label, null, key, defVal);
    }

    private void addSwitch(
            LinearLayout card, String label, String hint, String key, boolean defVal) {
        if (card.getChildCount() > 0) {
            View line = new View(this);
            line.setBackgroundColor(SettingsUiHelper.dividerColor(this));
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
            lineLp.topMargin = dp(2);
            lineLp.bottomMargin = dp(2);
            card.addView(line, lineLp);
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        row.setBackground(SettingsUiHelper.roundedRipple(this, 0x00000000, dp(14)));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.addView(createLabel(label, 15, this.textColor, false));
        if (hint != null && !hint.isEmpty()) {
            TextView hintView = createLabel(hint, 12, this.subTextColor, false);
            hintView.setPadding(0, dp(2), dp(12), 0);
            textCol.addView(hintView);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ToggleSwitch sw = new ToggleSwitch(this);
        final boolean[] syncing = {false};
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!syncing[0]) {
                this.prefs.edit().putBoolean(key, isChecked).apply();
            }
        });
        this.uiRefreshers.add(() -> {
            syncing[0] = true;
            sw.setChecked(this.prefs.getBoolean(key, defVal));
            syncing[0] = false;
        });
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw);
        card.addView(row);
    }

    private String formatDisplaySummary() {
        try {
            DisplayManager dm = getSystemService(DisplayManager.class);
            Display d = dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
            float hz = d != null ? d.getRefreshRate() : 0.0f;
            if (hz >= 1.0f && hz <= 240.0f) {
                return String.format(
                        Locale.US,
                        "Active Display: %.0f Hz · %.2f ms/frame",
                        hz,
                        1000.0f / hz);
            }
        } catch (Throwable ignored) {
        }
        return "Active Display: Auto (up to 120 Hz)";
    }

    private void addSlider(
            LinearLayout card,
            String name,
            String hint,
            String key,
            int min,
            int max,
            int step,
            int defVal,
            ValueFormatter formatter) {
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(0, dp(14), 0, 0);

        TextView nameView = createLabel(name, 15, this.textColor, false);
        headerRow.addView(
                nameView,
                new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));

        final TextView valueView = createLabel("", 15, this.accentColor, true);
        headerRow.addView(valueView);
        card.addView(headerRow);

        TextView hintView = createLabel(hint, 12, this.subTextColor, false);
        hintView.setPadding(0, dp(2), 0, 0);
        card.addView(hintView);

        final SeekBar seekBar = new SeekBar(this);
        seekBar.setMax((max - min) / step);
        seekBar.setPadding(dp(4), dp(8), dp(4), dp(4));
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int val = min + (progress * step);
                valueView.setText(formatter.format(val));
                if (fromUser) {
                    MainActivity.this.prefs.edit().putInt(key, val).apply();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });

        // Long-press value label to reset individual setting
        valueView.setOnLongClickListener(v -> {
            this.prefs.edit().remove(key).apply();
            refreshAll();
            return true;
        });

        this.uiRefreshers.add(() -> {
            int current = this.prefs.getInt(key, defVal);
            int clamped = Math.max(min, Math.min(max, current));
            seekBar.setProgress((clamped - min) / step);
            valueView.setText(formatter.format(current));
        });

        card.addView(seekBar);
    }

    private LinearLayout createCard(LinearLayout root, String headerTitle) {
        TextView header = createLabel(headerTitle, 13, this.subTextColor, true);
        header.setPadding(dp(12), dp(4), dp(12), dp(6));
        root.addView(header);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(12), dp(18), dp(16));
        card.setBackground(createRoundedRect(this.cardColor, dp(22)));
        root.addView(card);
        return card;
    }

    private void addSpacer(LinearLayout root, int heightDp) {
        root.addView(
                new View(this),
                new LinearLayout.LayoutParams(1, dp(heightDp)));
    }

    private TextView createLabel(String text, int sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) {
            tv.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        }
        return tv;
    }

    private static GradientDrawable createRoundedRect(int color, float radiusPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radiusPx);
        return drawable;
    }

    private void refreshAll() {
        for (Runnable r : this.uiRefreshers) {
            r.run();
        }
    }

    private int dp(float dpVal) {
        return Math.round(getResources().getDisplayMetrics().density * dpVal);
    }
}
