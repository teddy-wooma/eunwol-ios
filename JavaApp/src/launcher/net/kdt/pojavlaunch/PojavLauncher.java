package net.kdt.pojavlaunch;

import java.beans.Beans;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;

import org.lwjgl.glfw.CallbackBridge;
import org.lwjgl.glfw.GLFW;

import net.kdt.pojavlaunch.uikit.*;
import net.kdt.pojavlaunch.utils.*;
import net.kdt.pojavlaunch.value.*;

public class PojavLauncher {
    private static float currProgress, maxProgress;

    public static void main(String[] args) throws Throwable {
        // Skip calling to com.apple.eawt.Application.nativeInitializeApplicationDelegate()
        Beans.setDesignTime(true);
        try {
            // Some places use macOS-specific code, which is unavailable on iOS
            // In this case, try to get it to use Linux-specific code instead.
            Class<?> appClass = Class.forName("com.apple.eawt.Application");
            appClass.getMethod("getApplication").invoke(null);
            Field appField = appClass.getDeclaredField("sApplication");
            appField.setAccessible(true);
            appField.set(null, null);
            Class<?> fontUtils = Class.forName("sun.font.FontUtilities");
            Field fontIsLinux = fontUtils.getDeclaredField("isLinux");
            fontIsLinux.setAccessible(true);
            fontIsLinux.setBoolean(null, true);
            System.setProperty("java.util.prefs.PreferencesFactory", "java.util.prefs.FileSystemPreferencesFactory");
        } catch (Throwable th) {
            // Not on JRE8, ignore exception
            //Tools.showError(th);
        }

        Thread.currentThread().setUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {

            public void uncaughtException(Thread t, Throwable th) {
                th.printStackTrace();
                System.exit(1);
            }
        });

        try {
            // Try to initialize Caciocavallo17
            Class.forName("com.github.caciocavallosilano.cacio.ctc.CTCPreloadClassLoader");
        } catch (ClassNotFoundException e) {}

        if (args[0].equals("-jar")) {
            UIKit.callback_JavaGUIViewController_launchJarFile(args[1], Arrays.copyOfRange(args, 2, args.length));
        } else {
            launchMinecraft(args);
        }
    }

    public static void launchMinecraft(String[] args) throws Throwable {
        // Args for Spiral Knights
        System.setProperty("appdir", "./spiral");
        System.setProperty("resource_dir", "./spiral/rsrc");

        String sizeStr = System.getProperty("cacio.managed.screensize");
        System.setProperty("glfw.windowSize", sizeStr);

        // Setup Forge splash.properties
        File forgeSplashFile = new File(Tools.DIR_GAME_NEW, "config/splash.properties");
        if (System.getProperty("pojav.internal.keepForgeSplash") == null) {
            forgeSplashFile.getParentFile().mkdir();
            if (forgeSplashFile.exists()) {
                Tools.write(forgeSplashFile.getAbsolutePath(), Tools.read(forgeSplashFile.getAbsolutePath().replace("enabled=true", "enabled=false")));
            } else {
                Tools.write(forgeSplashFile.getAbsolutePath(), "enabled=false");
            }
        }

        System.setProperty("org.lwjgl.vulkan.libname", System.getProperty("ame.vulkan.libpath", "libMoltenVK.dylib"));

        MinecraftAccount account = MinecraftAccount.load(args[0]);
        JMinecraftVersionList.Version version = Tools.getVersionInfo(args[1]);
        try {
            EunwolBackend.prepare(account);
        } catch (Throwable t) {
            t.printStackTrace();
            UIKit.showError("은월 런처", "은월 백엔드 승인 실패\n" + t, true);
            return;
        }
        File eunwolGameDir = new File(Tools.DIR_GAME_PROFILE);
        try {
            File configDir = new File(eunwolGameDir, "config");
            if (!configDir.exists()) configDir.mkdirs();
            Tools.write(new File(configDir, "giraffe-updater.json").getAbsolutePath(),
                    "{\"enabled\": false}");
        } catch (Throwable t) {
            System.out.println("[EunwolSync] 기린 자동 업데이터 설정 실패: " + t);
        }
        try {
            EunwolDistributionSync.sync(eunwolGameDir);
        } catch (Throwable t) {
            System.out.println("[EunwolSync] 일반 배포 동기화 실패: " + t);
        }
        try {
            EunwolSecureMods.sync(eunwolGameDir);
        } catch (Throwable t) {
            t.printStackTrace();
            UIKit.showError("은월 런처", "은월 보안 모드 준비 실패\n" + t, true);
            return;
        }
        System.out.println("Launching Minecraft " + version.id);
        String configPath;
        if (version.logging != null) {
            if (version.logging.client.file.id.equals("client-1.12.xml")) {
                configPath = Tools.DIR_BUNDLE + "/log4j-rce-patch-1.12.xml";
            } else if (version.logging.client.file.id.equals("client-1.7.xml")) {
                configPath = Tools.DIR_BUNDLE + "/log4j-rce-patch-1.7.xml";
            } else {
                configPath = Tools.DIR_GAME_NEW + "/" + version.logging.client.file.id;
            }
            if (!new File(configPath).isFile()) {
                // missing config makes log4j go silent
                String fallback = System.getProperty("amethyst.log4jConfig");
                if (fallback != null) configPath = fallback;
            }
            System.setProperty("log4j.configurationFile", configPath);
        }

        Tools.launchMinecraft(account, version);
    }
}
