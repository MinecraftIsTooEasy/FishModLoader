package net.xiaoyu233.fml.relaunch;

import javax.swing.JOptionPane;
import java.awt.GraphicsEnvironment;
import java.util.Locale;

public final class JavaVersionCheck {
    public static final int MIN_JAVA_VERSION = 25;

    private JavaVersionCheck() {
    }

    public static void check(boolean isServer) {
        int current = getJavaMajorVersion();
        if (current >= MIN_JAVA_VERSION) {
            return;
        }

        String rawVersion = System.getProperty("java.version", "unknown");
        boolean isChinese = "zh".equalsIgnoreCase(Locale.getDefault().getLanguage());
        String title = isChinese ? "不支持的 Java 版本" : "Unsupported Java Version";
        String message = isChinese
                ? "FishModLoader 需要 Java " + MIN_JAVA_VERSION + " 或更高版本才能运行。\n"
                + "当前检测到的 Java 版本为: Java " + current + " (" + rawVersion + ")\n"
                + "请在启动器或系统环境中切换至 Java " + MIN_JAVA_VERSION + "+ 后重试。"
                : "FishModLoader requires Java " + MIN_JAVA_VERSION + " or higher to run.\n"
                + "Detected Java version: Java " + current + " (" + rawVersion + ")\n"
                + "Please switch to Java " + MIN_JAVA_VERSION + "+ and try again.";

        System.err.println("============================================================");
        System.err.println(title);
        System.err.println(message);
        System.err.println("============================================================");

        if (!isServer && !GraphicsEnvironment.isHeadless()) {
            try {
                JOptionPane.showMessageDialog(null, message, title, JOptionPane.ERROR_MESSAGE);
            } catch (Throwable ignored) {
                // Fallback to stderr only if Swing/AWT fails to initialize
            }
        }
        System.exit(1);
    }

    public static int getJavaMajorVersion() {
        String version = System.getProperty("java.specification.version");
        if (version == null || version.isEmpty()) {
            version = System.getProperty("java.version", "1.8");
        }
        if (version.startsWith("1.")) {
            version = version.substring(2);
        }
        int dot = version.indexOf('.');
        if (dot != -1) {
            version = version.substring(0, dot);
        }
        int dash = version.indexOf('-');
        if (dash != -1) {
            version = version.substring(0, dash);
        }
        try {
            return Integer.parseInt(version);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
