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

import android.util.Log;
import de.robv.android.xposed.XposedBridge;

/**
 * Module logger writing to both logcat and the LSPosed bridge log safely.
 */
public final class XLog {
    private static final String TAG = "iOneUi";

    private XLog() {
    }

    public static void i(String message) {
        Log.i(TAG, message);
        toBridge(message);
    }

    public static void d(String message) {
        Log.d(TAG, message);
    }

    public static void e(String message, Throwable throwable) {
        Log.e(TAG, message, throwable);
        toBridge(message + ": " + Log.getStackTraceString(throwable));
    }

    private static void toBridge(String line) {
        try {
            XposedBridge.log(TAG + ": " + line);
        } catch (Throwable ignored) {
            // Ignored when running outside the Xposed/LSPosed runtime (e.g., app UI or unit tests).
        }
    }
}
