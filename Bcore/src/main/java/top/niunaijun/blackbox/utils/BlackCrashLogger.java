package top.niunaijun.blackbox.utils;

import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Lightweight multi-process file-backed ring buffer for launch, clone, and crash diagnostics.
 */
public final class BlackCrashLogger {
    private static final String TAG = "BlackCrashLogger";
    private static final String LOG_FILE_NAME = "swift_diagnostics.log";
    private static final int MAX_LOG_BYTES = 32 * 1024;
    private static final int TRIM_TO_BYTES = 16 * 1024;
    private static final Object LOCK = new Object();

    private BlackCrashLogger() {
    }

    public static void log(String tag, String message) {
        logError(tag, message, null);
    }

    public static void logError(String tag, String message, Throwable throwable) {
        try {
            File file = getLogFile();
            if (file == null) {
                return;
            }
            StringBuilder entry = new StringBuilder();
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
            entry.append('[').append(ts).append("][")
                    .append(resolveProcessName()).append("][")
                    .append(tag != null ? tag : "Core").append("] ")
                    .append(message != null ? message : "");
            if (throwable != null) {
                entry.append('\n');
                StringWriter sw = new StringWriter();
                PrintWriter pw = new PrintWriter(sw);
                throwable.printStackTrace(pw);
                pw.flush();
                entry.append(sw.toString().trim());
            }
            entry.append("\n---\n");

            byte[] bytes = entry.toString().getBytes(StandardCharsets.UTF_8);
            synchronized (LOCK) {
                File parent = file.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                if (file.exists() && file.length() + bytes.length > MAX_LOG_BYTES) {
                    trimLogFileLocked(file);
                }
                try (FileOutputStream fos = new FileOutputStream(file, true)) {
                    fos.write(bytes);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed writing diagnostic entry: " + t.getMessage());
        }
    }

    public static String readLogs() {
        try {
            File file = getLogFile();
            if (file == null || !file.exists() || file.length() == 0) {
                return "";
            }
            synchronized (LOCK) {
                try (FileInputStream fis = new FileInputStream(file);
                     ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[4096];
                    int read;
                    while ((read = fis.read(buf)) != -1) {
                        baos.write(buf, 0, read);
                    }
                    return baos.toString(StandardCharsets.UTF_8.name());
                }
            }
        } catch (Throwable t) {
            return "Unable to read diagnostics log: " + t.getMessage();
        }
    }

    public static void clearLogs() {
        try {
            File file = getLogFile();
            if (file != null && file.exists()) {
                synchronized (LOCK) {
                    if (!file.delete()) {
                        try (FileOutputStream fos = new FileOutputStream(file, false)) {
                            fos.write(new byte[0]);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed clearing diagnostic log: " + t.getMessage());
        }
    }

    private static File getLogFile() {
        Context ctx = BlackBoxCore.getContext();
        if (ctx == null) {
            return null;
        }
        File filesDir = ctx.getFilesDir();
        if (filesDir == null) {
            return null;
        }
        return new File(filesDir, LOG_FILE_NAME);
    }

    private static void trimLogFileLocked(File file) {
        try {
            byte[] existing;
            try (FileInputStream fis = new FileInputStream(file);
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int read;
                while ((read = fis.read(buf)) != -1) {
                    baos.write(buf, 0, read);
                }
                existing = baos.toByteArray();
            }
            int keep = Math.min(existing.length, TRIM_TO_BYTES);
            int start = existing.length - keep;
            try (FileOutputStream fos = new FileOutputStream(file, false)) {
                fos.write(existing, start, keep);
            }
        } catch (Throwable ignored) {
        }
    }

    private static String resolveProcessName() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                String p = Application.getProcessName();
                if (p != null && !p.isEmpty()) {
                    return p;
                }
            } catch (Throwable ignored) {
            }
        }
        return "pid:" + Process.myPid();
    }
}
