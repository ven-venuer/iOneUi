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

import de.robv.android.xposed.XC_MethodHook;

/**
 * Exception-safe {@link XC_MethodHook} wrapper so errors inside a hook are logged
 * instead of crashing the hooked host process.
 */
public abstract class SafeHook extends XC_MethodHook {
    private final String label;

    @FunctionalInterface
    public interface Body {
        void run(XC_MethodHook.MethodHookParam param) throws Throwable;
    }

    protected SafeHook(String label) {
        this.label = label;
    }

    @Override
    protected final void beforeHookedMethod(XC_MethodHook.MethodHookParam param) {
        try {
            before(param);
        } catch (Throwable t) {
            XLog.e("before " + label, t);
        }
    }

    @Override
    protected final void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
        try {
            after(param);
        } catch (Throwable t) {
            XLog.e("after " + label, t);
        }
    }

    protected void before(XC_MethodHook.MethodHookParam param) throws Throwable {
    }

    protected void after(XC_MethodHook.MethodHookParam param) throws Throwable {
    }

    /** Creates a hook that runs {@code body} before the target method. */
    public static SafeHook before(String label, Body body) {
        return new Lambda(label, body, true);
    }

    /** Creates a hook that runs {@code body} after the target method. */
    public static SafeHook after(String label, Body body) {
        return new Lambda(label, body, false);
    }

    private static final class Lambda extends SafeHook {
        private final Body body;
        private final boolean beforePhase;

        Lambda(String label, Body body, boolean beforePhase) {
            super(label);
            this.body = body;
            this.beforePhase = beforePhase;
        }

        @Override
        protected void before(XC_MethodHook.MethodHookParam param) throws Throwable {
            if (beforePhase) {
                body.run(param);
            }
        }

        @Override
        protected void after(XC_MethodHook.MethodHookParam param) throws Throwable {
            if (!beforePhase) {
                body.run(param);
            }
        }
    }
}
