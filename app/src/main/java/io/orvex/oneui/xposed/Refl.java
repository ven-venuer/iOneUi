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
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Defensive reflection and hooking helpers for One UI / System UI internals.
 */
public final class Refl {
    private static final Object NOT_FOUND = new Object();
    private static final Object[] EMPTY_ARGS = new Object[0];
    private static final ConcurrentHashMap<Class<?>, ConcurrentHashMap<String, Object>> FIELDS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, ConcurrentHashMap<String, Object>> METHODS_0 =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, ConcurrentHashMap<String, Object>> METHODS_N =
            new ConcurrentHashMap<>();
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();

    private Refl() {
    }

    /** Finds a class in {@code classLoader} without initializing it, returning null if absent. */
    public static Class<?> findClass(String className, ClassLoader classLoader) {
        try {
            return Class.forName(className, false, classLoader);
        } catch (Throwable t) {
            if (MISSING.add("class:" + className)) {
                XLog.i("class not found: " + className);
            }
            return null;
        }
    }

    /** Finds a class without logging if absent (for optional/version-specific classes). */
    public static Class<?> findClassQuiet(String className, ClassLoader classLoader) {
        try {
            return Class.forName(className, false, classLoader);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Hooks all overloads of {@code methodName} on {@code cls}; returns empty set if missing. */
    public static Set<XC_MethodHook.Unhook> hookAllMethods(
            Class<?> cls, String methodName, SafeHook callback) {
        if (cls == null) {
            return Collections.emptySet();
        }
        Set<XC_MethodHook.Unhook> hooks = XposedBridge.hookAllMethods(cls, methodName, callback);
        if (hooks.isEmpty()) {
            XLog.i("no method " + cls.getName() + "#" + methodName + " found to hook");
        }
        return hooks;
    }

    /** Hooks all declared non-abstract methods named {@code methodName} on {@code cls}. */
    public static int hookAll(Class<?> cls, String methodName, XC_MethodHook callback) {
        if (cls == null) {
            return 0;
        }
        int count = 0;
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getName().equals(methodName) && !Modifier.isAbstract(m.getModifiers())) {
                XposedBridge.hookMethod(m, callback);
                count++;
            }
        }
        if (count == 0) {
            XLog.i("no declared method " + cls.getName() + "#" + methodName + " found to hook");
        }
        return count;
    }

    /** Hooks all declared non-abstract methods named {@code methodName} on {@code className}. */
    public static int hookAll(
            ClassLoader classLoader, String className, String methodName, XC_MethodHook callback) {
        Class<?> cls = findClass(className, classLoader);
        return hookAll(cls, methodName, callback);
    }

    /** Quietly hooks all declared non-abstract methods named {@code methodName} on {@code cls}. */
    public static int hookAllQuiet(Class<?> cls, String methodName, XC_MethodHook callback) {
        if (cls == null) {
            return 0;
        }
        int count = 0;
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getName().equals(methodName) && !Modifier.isAbstract(m.getModifiers())) {
                XposedBridge.hookMethod(m, callback);
                count++;
            }
        }
        return count;
    }

    /** Quietly hooks all declared non-abstract methods named {@code methodName} on {@code className}. */
    public static int hookAllQuiet(
            ClassLoader classLoader, String className, String methodName, XC_MethodHook callback) {
        Class<?> cls = findClassQuiet(className, classLoader);
        return hookAllQuiet(cls, methodName, callback);
    }

    /** Hooks all constructors of {@code className}. */
    public static int hookConstructors(
            ClassLoader classLoader, String className, XC_MethodHook callback) {
        Class<?> cls = findClass(className, classLoader);
        if (cls == null) {
            return 0;
        }
        Set<XC_MethodHook.Unhook> hooks = XposedBridge.hookAllConstructors(cls, callback);
        int count = hooks != null ? hooks.size() : 0;
        if (count == 0) {
            XLog.i("no constructors hooked for " + className);
        }
        return count;
    }

    /** Hooks a specific method signature on {@code cls}; returns null if missing. */
    public static XC_MethodHook.Unhook hookMethod(
            Class<?> cls, String methodName, SafeHook callback, Class<?>... parameterTypes) {
        if (cls == null) {
            return null;
        }
        try {
            Method method = cls.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return XposedBridge.hookMethod(method, callback);
        } catch (Throwable t) {
            XLog.i("method not found: " + cls.getName() + "#" + methodName);
            return null;
        }
    }

    public static Field field(Class<?> cls, String name) {
        if (cls == null || name == null) {
            return null;
        }
        ConcurrentHashMap<String, Object> classFields = FIELDS.get(cls);
        if (classFields == null) {
            classFields = new ConcurrentHashMap<>();
            ConcurrentHashMap<String, Object> prev = FIELDS.putIfAbsent(cls, classFields);
            if (prev != null) {
                classFields = prev;
            }
        }
        Object cached = classFields.get(name);
        if (cached != null) {
            return (cached == NOT_FOUND) ? null : (Field) cached;
        }
        for (Class<?> cur = cls; cur != null; cur = cur.getSuperclass()) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                classFields.put(name, f);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        classFields.put(name, NOT_FOUND);
        if (MISSING.add("field:" + cls.getName() + "#" + name)) {
            XLog.i("field not found: " + cls.getName() + "#" + name);
        }
        return null;
    }

    public static Object get(Object obj, String name) {
        if (obj == null) {
            return null;
        }
        Field f = field(obj.getClass(), name);
        if (f == null) {
            return null;
        }
        try {
            return f.get(obj);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Reads field {@code name} without logging if absent. */
    public static Object getQuiet(Object obj, String name) {
        if (obj == null || name == null) {
            return null;
        }
        Class<?> cls = obj.getClass();
        ConcurrentHashMap<String, Object> classFields = FIELDS.get(cls);
        if (classFields != null) {
            Object cached = classFields.get(name);
            if (cached != null) {
                if (cached == NOT_FOUND) {
                    return null;
                }
                try {
                    return ((Field) cached).get(obj);
                } catch (Throwable ignored) {
                    return null;
                }
            }
        }
        for (Class<?> cur = cls; cur != null; cur = cur.getSuperclass()) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                FIELDS.computeIfAbsent(cls, k -> new ConcurrentHashMap<>()).put(name, f);
                return f.get(obj);
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable ignored) {
                return null;
            }
        }
        FIELDS.computeIfAbsent(cls, k -> new ConcurrentHashMap<>()).put(name, NOT_FOUND);
        return null;
    }

    public static boolean set(Object obj, String name, Object value) {
        if (obj == null) {
            return false;
        }
        Field f = field(obj.getClass(), name);
        if (f == null) {
            return false;
        }
        try {
            f.set(obj, value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static Method method(Class<?> cls, String name, int paramCount) {
        if (cls == null || name == null) {
            return null;
        }
        ConcurrentHashMap<Class<?>, ConcurrentHashMap<String, Object>> table =
                (paramCount == 0) ? METHODS_0 : METHODS_N;
        ConcurrentHashMap<String, Object> classMethods = table.get(cls);
        if (classMethods == null) {
            classMethods = new ConcurrentHashMap<>();
            ConcurrentHashMap<String, Object> prev = table.putIfAbsent(cls, classMethods);
            if (prev != null) {
                classMethods = prev;
            }
        }
        String key = (paramCount == 0) ? name : (name + "/" + paramCount);
        Object cached = classMethods.get(key);
        if (cached != null) {
            return (cached == NOT_FOUND) ? null : (Method) cached;
        }
        for (Class<?> cur = cls; cur != null; cur = cur.getSuperclass()) {
            for (Method candidate : cur.getDeclaredMethods()) {
                if (candidate.getName().equals(name)
                        && candidate.getParameterTypes().length == paramCount) {
                    candidate.setAccessible(true);
                    classMethods.put(key, candidate);
                    return candidate;
                }
            }
        }
        classMethods.put(key, NOT_FOUND);
        if (MISSING.add("method:" + cls.getName() + "#" + key)) {
            XLog.i("method not found: " + cls.getName() + "#" + key);
        }
        return null;
    }

    /** Zero-allocation fast path for 0-argument getters called every animation frame. */
    public static Object call(Object obj, String name) {
        if (obj == null) {
            return null;
        }
        Method m = method(obj.getClass(), name, 0);
        if (m == null) {
            return null;
        }
        try {
            return m.invoke(obj, EMPTY_ARGS);
        } catch (Throwable t) {
            XLog.e("call failed: " + name, t);
            return null;
        }
    }

    /** Invokes 0-argument method {@code name} without logging if absent. */
    public static Object callQuiet(Object obj, String name) {
        if (obj == null || name == null) {
            return null;
        }
        Class<?> cls = obj.getClass();
        ConcurrentHashMap<String, Object> classMethods = METHODS_0.get(cls);
        if (classMethods != null) {
            Object cached = classMethods.get(name);
            if (cached != null) {
                if (cached == NOT_FOUND) {
                    return null;
                }
                try {
                    return ((Method) cached).invoke(obj, EMPTY_ARGS);
                } catch (Throwable t) {
                    XLog.e("callQuiet failed: " + name, t);
                    return null;
                }
            }
        }
        for (Class<?> cur = cls; cur != null; cur = cur.getSuperclass()) {
            for (Method candidate : cur.getDeclaredMethods()) {
                if (candidate.getName().equals(name)
                        && candidate.getParameterTypes().length == 0) {
                    candidate.setAccessible(true);
                    METHODS_0.computeIfAbsent(cls, k -> new ConcurrentHashMap<>()).put(name, candidate);
                    try {
                        return candidate.invoke(obj, EMPTY_ARGS);
                    } catch (Throwable t) {
                        XLog.e("callQuiet failed: " + name, t);
                        return null;
                    }
                }
            }
        }
        METHODS_0.computeIfAbsent(cls, k -> new ConcurrentHashMap<>()).put(name, NOT_FOUND);
        return null;
    }

    public static Object call(Object obj, String name, Object... args) {
        if (obj == null) {
            return null;
        }
        int len = args != null ? args.length : 0;
        Method m = method(obj.getClass(), name, len);
        if (m == null) {
            return null;
        }
        try {
            return m.invoke(obj, (len == 0) ? EMPTY_ARGS : args);
        } catch (Throwable t) {
            XLog.e("call failed: " + name, t);
            return null;
        }
    }
}
