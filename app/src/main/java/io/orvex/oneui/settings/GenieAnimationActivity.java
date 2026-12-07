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

import android.content.SharedPreferences;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

/**
 * Dedicated configuration screen for the CherryPick Icons 0.3.20-dev (CPI) App Genie
 * and ba31k iOS 27 v1.5.2 app opening & closing transition engines on Samsung One UI 9.
 */
public class GenieAnimationActivity extends AppCompatActivity {

    private final List<Runnable> refreshers = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;
    private Runnable notifyRunnable;

    private final Runnable notifyImmediate =
            () -> getContentResolver().notifyChange(SettingsProvider.URI, null);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }
        prefs = ModulePrefs.openStore(this);
        boolean dark = SettingsUiHelper.isDark(this);
        getWindow().setStatusBarColor(SettingsUiHelper.bgColor(this));
        getWindow().setNavigationBarColor(SettingsUiHelper.bgColor(this));
        if (!dark) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(SettingsUiHelper.bgColor(this));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int baseH = SettingsUiHelper.dp(this, 18);
        int baseTop = SettingsUiHelper.dp(this, 16);
        int baseBottom = SettingsUiHelper.dp(this, 28);
        root.setPadding(baseH, baseTop, baseH, baseBottom);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets sb = insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(
                    baseH + sb.left,
                    baseTop + sb.top,
                    baseH + sb.right,
                    baseBottom + sb.bottom);
            return insets;
        });
        scroll.addView(root);

        SettingsUiHelper.addSubpageHeader(
                root,
                "CPI Genie App Animation",
                "CherryPick Icons 0.3.20-dev coupled 3-row spring Genie deformation, "
                        + "droplet corner morphing, curved trajectory, and ba31k iOS 27 engine.",
                v -> finish());

        Runnable scheduleNotify = () -> {
            if (notifyRunnable != null) {
                handler.removeCallbacks(notifyRunnable);
            }
            notifyRunnable = notifyImmediate;
            handler.postDelayed(notifyRunnable, 80);
        };

        // 1. CPI 0.3.20-dev Genie Engine Card
        LinearLayout genieCard = SettingsUiHelper.createCard(root, "CPI 0.3.20 Genie Engine");
        SettingsUiHelper.addSwitch(
                genieCard,
                prefs,
                notifyImmediate,
                refreshers,
                "Enable CPI App Genie",
                "Coupled 3-row spring deformation pulling the app window into and out of the icon",
                ModulePrefs.KEY_GENIE_ENABLED,
                ModulePrefs.DEF_GENIE_ENABLED);
        SettingsUiHelper.addSwitch(
                genieCard,
                prefs,
                notifyImmediate,
                refreshers,
                "App Opening Genie",
                "Apply Genie stretch and tilt when launching apps from the Home screen",
                ModulePrefs.KEY_GENIE_OPEN,
                ModulePrefs.DEF_GENIE_OPEN);
        SettingsUiHelper.addSwitch(
                genieCard,
                prefs,
                notifyImmediate,
                refreshers,
                "App Closing Genie",
                "Apply Genie pinch and tilt when swiping up or closing apps to Home",
                ModulePrefs.KEY_GENIE_CLOSE,
                ModulePrefs.DEF_GENIE_CLOSE);
        SettingsUiHelper.addSlider(
                genieCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Genie Deformation Strength",
                "Intensity of the 3-row spring tilt, horizontal pinch, and vertical stretch",
                ModulePrefs.KEY_GENIE_STRENGTH,
                ModulePrefs.DEF_GENIE_STRENGTH,
                0,
                200,
                "%");
        SettingsUiHelper.addSwitch(
                genieCard,
                prefs,
                notifyImmediate,
                refreshers,
                "Droplet Corner Morph",
                "Inflate window and icon corners into a liquid capsule near the icon",
                ModulePrefs.KEY_GENIE_DROPLET,
                ModulePrefs.DEF_GENIE_DROPLET);
        SettingsUiHelper.addSwitch(
                genieCard,
                prefs,
                notifyImmediate,
                refreshers,
                "Curved Arc Trajectory",
                "Follow CPI's non-linear 0.68 / 0.52 power-curve path between icon and screen",
                ModulePrefs.KEY_GENIE_TRAJECTORY,
                ModulePrefs.DEF_GENIE_TRAJECTORY);
        SettingsUiHelper.addSlider(
                genieCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Open Response Speed",
                "Natural frequency multiplier for app opening (100% = 240ms response)",
                ModulePrefs.KEY_GENIE_OPEN_SPEED,
                ModulePrefs.DEF_GENIE_OPEN_SPEED,
                50,
                160,
                "%");
        SettingsUiHelper.addSlider(
                genieCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Close Response Speed",
                "Natural frequency multiplier for app closing (100% = 336ms response)",
                ModulePrefs.KEY_GENIE_CLOSE_SPEED,
                ModulePrefs.DEF_GENIE_CLOSE_SPEED,
                50,
                160,
                "%");

        // 2. ba31k iOS 27 v1.5.2 Engine Card
        LinearLayout ba31kCard = SettingsUiHelper.createCard(root, "ba31k iOS 27 Engine");
        SettingsUiHelper.addSwitch(
                ba31kCard,
                prefs,
                notifyImmediate,
                refreshers,
                "Use ba31k iOS 27 Engine",
                "Overrides CPI Genie with ba31k's underdamped row-spring and shared icon projection",
                ModulePrefs.KEY_BA31K_ENABLED,
                ModulePrefs.DEF_BA31K_ENABLED);
        SettingsUiHelper.addSwitch(
                ba31kCard,
                prefs,
                notifyImmediate,
                refreshers,
                "ba31k App Open",
                "Enable ba31k engine on app launch transitions",
                ModulePrefs.KEY_BA31K_OPEN,
                ModulePrefs.DEF_BA31K_OPEN);
        SettingsUiHelper.addSwitch(
                ba31kCard,
                prefs,
                notifyImmediate,
                refreshers,
                "ba31k App Close",
                "Enable ba31k engine on app close and swipe-to-home transitions",
                ModulePrefs.KEY_BA31K_CLOSE,
                ModulePrefs.DEF_BA31K_CLOSE);
        SettingsUiHelper.addSwitch(
                ba31kCard,
                prefs,
                notifyImmediate,
                refreshers,
                "ba31k Genie Deformation",
                "Enable row-spring mesh deformation in ba31k mode",
                ModulePrefs.KEY_BA31K_GENIE,
                ModulePrefs.DEF_BA31K_GENIE);
        SettingsUiHelper.addSlider(
                ba31kCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "ba31k Genie Strength",
                "Row-spring inset and horizontal shift gain",
                ModulePrefs.KEY_BA31K_GENIE_STRENGTH,
                ModulePrefs.DEF_BA31K_GENIE_STRENGTH,
                0,
                200,
                "%");
        SettingsUiHelper.addSwitch(
                ba31kCard,
                prefs,
                notifyImmediate,
                refreshers,
                "ba31k Droplet Corners",
                "Enable phase-based droplet corner rounding in ba31k mode",
                ModulePrefs.KEY_BA31K_DROPLET,
                ModulePrefs.DEF_BA31K_DROPLET);
        SettingsUiHelper.addSlider(
                ba31kCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "ba31k Droplet Strength",
                "Peak corner rounding inflation near the icon",
                ModulePrefs.KEY_BA31K_DROPLET_STRENGTH,
                ModulePrefs.DEF_BA31K_DROPLET_STRENGTH,
                0,
                100,
                "%");
        SettingsUiHelper.addSwitch(
                ba31kCard,
                prefs,
                notifyImmediate,
                refreshers,
                "Shape Desktop Blur Backdrop",
                "Modulate One UI Home's transition blur curve with ba31k's backdrop envelope",
                ModulePrefs.KEY_BA31K_APP_BLUR,
                ModulePrefs.DEF_BA31K_APP_BLUR);

        // 3. ba31k Spring Physics Card
        LinearLayout physicsCard = SettingsUiHelper.createCard(root, "ba31k Spring Physics");
        SettingsUiHelper.addSlider(
                physicsCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Open Speed",
                "Launch transition speed multiplier",
                ModulePrefs.KEY_BA31K_OPEN_SPEED,
                ModulePrefs.DEF_BA31K_OPEN_SPEED,
                50,
                200,
                "%");
        SettingsUiHelper.addSlider(
                physicsCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Close Speed",
                "Close transition speed multiplier",
                ModulePrefs.KEY_BA31K_CLOSE_SPEED,
                ModulePrefs.DEF_BA31K_CLOSE_SPEED,
                50,
                200,
                "%");
        SettingsUiHelper.addSlider(
                physicsCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Global Speed",
                "Master speed scale across open and close",
                ModulePrefs.KEY_BA31K_SPEED,
                ModulePrefs.DEF_BA31K_SPEED,
                25,
                100,
                "%");
        SettingsUiHelper.addSlider(
                physicsCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Duration Scale",
                "Overall transition duration scale factor",
                ModulePrefs.KEY_BA31K_DURATION,
                ModulePrefs.DEF_BA31K_DURATION,
                50,
                200,
                "%");
        SettingsUiHelper.addSlider(
                physicsCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Swipe Bounce",
                "Spring underdamping bounce when swiping apps home",
                ModulePrefs.KEY_BA31K_BOUNCE,
                ModulePrefs.DEF_BA31K_BOUNCE,
                0,
                100,
                "%");
        SettingsUiHelper.addSlider(
                physicsCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Spring Stiffness",
                "Row-spring stiffness ratio",
                ModulePrefs.KEY_BA31K_STIFFNESS,
                ModulePrefs.DEF_BA31K_STIFFNESS,
                50,
                200,
                "%");
        SettingsUiHelper.addSlider(
                physicsCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Spring Damping",
                "Row-spring damping ratio (88% = iOS 27 default)",
                ModulePrefs.KEY_BA31K_DAMPING,
                ModulePrefs.DEF_BA31K_DAMPING,
                65,
                100,
                "%");
        SettingsUiHelper.addSlider(
                physicsCard,
                prefs,
                scheduleNotify,
                null,
                refreshers,
                "Initial Velocity",
                "Initial row-spring velocity boost on fresh launch/close",
                ModulePrefs.KEY_BA31K_INITIAL_VELOCITY,
                ModulePrefs.DEF_BA31K_INITIAL_VELOCITY,
                0,
                200,
                "%");

        Button resetBtn = new Button(this);
        resetBtn.setText("Reset Genie Defaults");
        resetBtn.setAllCaps(false);
        resetBtn.setTextSize(15f);
        resetBtn.setTypeface(null, Typeface.BOLD);
        resetBtn.setTextColor(SettingsUiHelper.DESTRUCTIVE);
        resetBtn.setBackground(SettingsUiHelper.roundedRipple(
                this, SettingsUiHelper.cardColor(this), SettingsUiHelper.dp(this, 18)));
        resetBtn.setStateListAnimator(null);
        resetBtn.setPadding(0, SettingsUiHelper.dp(this, 13), 0, SettingsUiHelper.dp(this, 13));
        resetBtn.setOnClickListener(v -> resetDefaults());
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.setMargins(0, SettingsUiHelper.dp(this, 4), 0, 0);
        root.addView(resetBtn, rLp);

        scroll.setFitsSystemWindows(true);
        setContentView(scroll);
    }

    private void resetDefaults() {
        prefs.edit()
                .putBoolean(ModulePrefs.KEY_GENIE_ENABLED, ModulePrefs.DEF_GENIE_ENABLED)
                .putBoolean(ModulePrefs.KEY_GENIE_OPEN, ModulePrefs.DEF_GENIE_OPEN)
                .putBoolean(ModulePrefs.KEY_GENIE_CLOSE, ModulePrefs.DEF_GENIE_CLOSE)
                .putInt(ModulePrefs.KEY_GENIE_STRENGTH, ModulePrefs.DEF_GENIE_STRENGTH)
                .putBoolean(ModulePrefs.KEY_GENIE_DROPLET, ModulePrefs.DEF_GENIE_DROPLET)
                .putBoolean(ModulePrefs.KEY_GENIE_TRAJECTORY, ModulePrefs.DEF_GENIE_TRAJECTORY)
                .putInt(ModulePrefs.KEY_GENIE_OPEN_SPEED, ModulePrefs.DEF_GENIE_OPEN_SPEED)
                .putInt(ModulePrefs.KEY_GENIE_CLOSE_SPEED, ModulePrefs.DEF_GENIE_CLOSE_SPEED)
                .putBoolean(ModulePrefs.KEY_BA31K_ENABLED, ModulePrefs.DEF_BA31K_ENABLED)
                .putBoolean(ModulePrefs.KEY_BA31K_OPEN, ModulePrefs.DEF_BA31K_OPEN)
                .putBoolean(ModulePrefs.KEY_BA31K_CLOSE, ModulePrefs.DEF_BA31K_CLOSE)
                .putBoolean(ModulePrefs.KEY_BA31K_GENIE, ModulePrefs.DEF_BA31K_GENIE)
                .putBoolean(ModulePrefs.KEY_BA31K_DROPLET, ModulePrefs.DEF_BA31K_DROPLET)
                .putBoolean(ModulePrefs.KEY_BA31K_APP_BLUR, ModulePrefs.DEF_BA31K_APP_BLUR)
                .putInt(ModulePrefs.KEY_BA31K_OPEN_SPEED, ModulePrefs.DEF_BA31K_OPEN_SPEED)
                .putInt(ModulePrefs.KEY_BA31K_CLOSE_SPEED, ModulePrefs.DEF_BA31K_CLOSE_SPEED)
                .putInt(ModulePrefs.KEY_BA31K_GENIE_STRENGTH, ModulePrefs.DEF_BA31K_GENIE_STRENGTH)
                .putInt(
                        ModulePrefs.KEY_BA31K_DROPLET_STRENGTH,
                        ModulePrefs.DEF_BA31K_DROPLET_STRENGTH)
                .putInt(ModulePrefs.KEY_BA31K_BOUNCE, ModulePrefs.DEF_BA31K_BOUNCE)
                .putInt(ModulePrefs.KEY_BA31K_SPEED, ModulePrefs.DEF_BA31K_SPEED)
                .putInt(ModulePrefs.KEY_BA31K_STIFFNESS, ModulePrefs.DEF_BA31K_STIFFNESS)
                .putInt(ModulePrefs.KEY_BA31K_DAMPING, ModulePrefs.DEF_BA31K_DAMPING)
                .putInt(
                        ModulePrefs.KEY_BA31K_INITIAL_VELOCITY,
                        ModulePrefs.DEF_BA31K_INITIAL_VELOCITY)
                .putInt(ModulePrefs.KEY_BA31K_DURATION, ModulePrefs.DEF_BA31K_DURATION)
                .apply();
        for (Runnable r : refreshers) {
            r.run();
        }
        notifyImmediate.run();
    }

    @Override
    protected void onDestroy() {
        if (notifyRunnable != null) {
            handler.removeCallbacks(notifyRunnable);
        }
        super.onDestroy();
    }
}
