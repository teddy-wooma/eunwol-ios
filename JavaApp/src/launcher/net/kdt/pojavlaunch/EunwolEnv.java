package net.kdt.pojavlaunch;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * Sets EUNWOL_* variables for the already-running JVM so Java mods can read
 * them through System.getenv(). Android gets these from custom_env.txt via
 * the launcher; iOS has no equivalent file loader, so we update the JDK's
 * environment maps directly.
 *
 * This intentionally uses sun.misc.Unsafe because java.lang is not opened to
 * unnamed modules in the iOS launcher's JVM arguments.
 */
public final class EunwolEnv {
    private EunwolEnv() {
    }

    public static void set(String name, String value) {
        if (name == null || value == null) return;
        try {
            Object unsafe = getUnsafe();
            Class<?> processEnvironment = Class.forName("java.lang.ProcessEnvironment");

            // Windows JDK: System.getenv(String) reads this case-insensitive map.
            if (setStaticMap(unsafe, processEnvironment, "theCaseInsensitiveEnvironment", name, value)) {
                return;
            }

            // Unix/iOS JDK: System.getenv(String) reads theUnmodifiableEnvironment,
            // which wraps a StringEnvironment over the real map.
            if (setStaticMap(unsafe, processEnvironment, "theUnmodifiableEnvironment", name, value)) {
                return;
            }

            System.err.println("[EunwolEnv] Could not set environment variable: " + name);
        } catch (Throwable t) {
            System.err.println("[EunwolEnv] Failed to set environment variable " + name + ": " + t);
        }
    }

    private static boolean setStaticMap(Object unsafe, Class<?> clazz, String fieldName,
                                        String key, String value) throws Exception {
        Field field;
        try {
            field = clazz.getDeclaredField(fieldName);
        } catch (NoSuchFieldException e) {
            return false;
        }
        Method staticFieldBase = unsafe.getClass().getMethod("staticFieldBase", Field.class);
        Method staticFieldOffset = unsafe.getClass().getMethod("staticFieldOffset", Field.class);
        Method getObject = unsafe.getClass().getMethod("getObject", Object.class, long.class);
        Object base = staticFieldBase.invoke(unsafe, field);
        long offset = (Long) staticFieldOffset.invoke(unsafe, field);
        Object object = getObject.invoke(unsafe, base, offset);
        if (!(object instanceof Map)) return false;
        Map<?, ?> map = (Map<?, ?>) object;

        // java.util.Collections$UnmodifiableMap wraps the real map in field "m".
        if (map.getClass().getName().contains("UnmodifiableMap")) {
            try {
                Field mField = map.getClass().getDeclaredField("m");
                Method objectFieldOffset = unsafe.getClass().getMethod("objectFieldOffset", Field.class);
                long mOffset = (Long) objectFieldOffset.invoke(unsafe, mField);
                Object inner = getObject.invoke(unsafe, map, mOffset);
                if (inner instanceof Map) map = (Map<?, ?>) inner;
            } catch (Throwable ignored) {
                // Try the map directly below.
            }
        }
        ((Map<String, String>) map).put(key, value);
        return true;
    }

    private static Object getUnsafe() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field field = unsafeClass.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return field.get(null);
    }
}
