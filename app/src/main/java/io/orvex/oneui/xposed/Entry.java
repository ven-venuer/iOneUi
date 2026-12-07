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
package io.orvex.oneui.xposed;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import io.orvex.oneui.xposed.hooks.OneUiHomeHooks;
import io.orvex.oneui.xposed.hooks.SystemUiHooks;

/**
 * LSPosed entry point declared in {@code assets/xposed_init}.
 */
public final class Entry implements IXposedHookLoadPackage {
    public static final String PKG_ONE_UI_HOME = "com.sec.android.app.launcher";
    public static final String PKG_SYSTEM_UI = "com.android.systemui";

    private static boolean homeInstalled;
    private static boolean systemUiInstalled;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null) {
            return;
        }
        String pkg = lpparam.packageName;
        String proc = lpparam.processName;
        boolean isOneUiHomeMain = PKG_ONE_UI_HOME.equals(pkg) && PKG_ONE_UI_HOME.equals(proc);
        boolean isSystemUiMain = PKG_SYSTEM_UI.equals(pkg) && PKG_SYSTEM_UI.equals(proc);
        if (!PKG_ONE_UI_HOME.equals(pkg) && !PKG_SYSTEM_UI.equals(pkg)) {
            return;
        }

        try {
            if (PKG_ONE_UI_HOME.equals(pkg)) {
                XLog.i("launcher process loaded: " + proc
                        + (isOneUiHomeMain ? " (main)" : " (secondary)"));
                if (isOneUiHomeMain && !homeInstalled) {
                    homeInstalled = true;
                    OneUiHomeHooks.install(lpparam.classLoader);
                }
            } else {
                XLog.i("systemui process loaded: " + proc
                        + (isSystemUiMain ? " (main)" : " (secondary)"));
                if (isSystemUiMain && !systemUiInstalled) {
                    systemUiInstalled = true;
                    SystemUiHooks.install(lpparam.classLoader);
                }
            }
        } catch (Throwable t) {
            XLog.e("hook installation failed in " + proc, t);
        }
    }
}
