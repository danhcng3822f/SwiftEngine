package top.niunaijun.blackbox.core.system.pm.installer;


import java.io.File;
import java.io.IOException;

import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.pm.BPackageSettings;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.NativeUtils;


public class CopyExecutor implements Executor {

    @Override
    public int exec(BPackageSettings ps, InstallOption option, int userId) {
        try {
            File appLibDir = BEnvironment.getAppLibDir(ps.pkg.packageName);
            android.content.pm.ApplicationInfo hostAppInfo = resolveHostAppInfo(ps);
            boolean needExtractLibs = !option.isFlag(InstallOption.FLAG_SYSTEM)
                    || shouldExtractHostLibs(ps, hostAppInfo);
            if (needExtractLibs) {
                NativeUtils.copyNativeLib(new File(ps.pkg.baseCodePath), appLibDir);
                String[] splits = hostAppInfo != null ? hostAppInfo.splitSourceDirs : null;
                if (splits == null && ps.pkg.applicationInfo != null) {
                    splits = ps.pkg.applicationInfo.splitSourceDirs;
                }
                if (splits != null) {
                    for (String splitDir : splits) {
                        if (splitDir != null && !splitDir.isEmpty()) {
                            NativeUtils.copyNativeLib(new File(splitDir), appLibDir);
                        }
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            return -1;
        }
        if (option.isFlag(InstallOption.FLAG_STORAGE)) {
            
            File origFile = new File(ps.pkg.baseCodePath);
            File newFile = BEnvironment.getBaseApkDir(ps.pkg.packageName);
            try {
                if (option.isFlag(InstallOption.FLAG_URI_FILE)) {
                    boolean b = FileUtils.renameTo(origFile, newFile);
                    if (!b) {
                        FileUtils.copyFile(origFile, newFile);
                    }
                } else {
                    FileUtils.copyFile(origFile, newFile);
                }
                newFile.setReadOnly();
                
                ps.pkg.baseCodePath = newFile.getAbsolutePath();
            } catch (IOException e) {
                e.printStackTrace();
                return -1;
            }
        } else if (option.isFlag(InstallOption.FLAG_SYSTEM)) {
            
        }
        return 0;
    }

    private static android.content.pm.ApplicationInfo resolveHostAppInfo(BPackageSettings ps) {
        if (ps == null || ps.pkg == null || ps.pkg.packageName == null) {
            return null;
        }
        try {
            return top.niunaijun.blackbox.BlackBoxCore.getPackageManager()
                    .getApplicationInfo(ps.pkg.packageName, 0);
        } catch (Throwable ignored) {
            return ps.pkg.applicationInfo;
        }
    }

    private static boolean shouldExtractHostLibs(BPackageSettings ps, android.content.pm.ApplicationInfo hostAppInfo) {
        boolean want64 = top.niunaijun.blackbox.BlackBoxCore.is64Bit();
        // When Android kept native libs uncompressed inside base/split APKs (extractNativeLibs=false),
        // LoadedApk loads them directly from <split>.apk!/lib/<abi> once splitSourceDirs are propagated.
        if (hostAppInfo != null
                && (hostAppInfo.flags & android.content.pm.ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS) == 0
                && hasDirectApkNativeLibs(hostAppInfo, want64)) {
            return false;
        }
        String hostNativeDir = hostAppInfo != null ? hostAppInfo.nativeLibraryDir
                : (ps != null && ps.pkg != null && ps.pkg.applicationInfo != null
                        ? ps.pkg.applicationInfo.nativeLibraryDir : null);
        if (hostNativeDir == null || hostNativeDir.isEmpty()) {
            return true;
        }
        File dir = new File(hostNativeDir);
        String[] libs = dir.list();
        if (!dir.isDirectory() || libs == null || libs.length == 0) {
            return true;
        }
        // If host extracted a non-matching ABI (e.g., x86_64 on an arm64_x86_64 VM),
        // extract the matching ARM libs from base.apk instead of loading host's mismatched libs.
        String folderName = dir.getName();
        return want64 ? !"arm64".equals(folderName) : !"arm".equals(folderName);
    }

    private static boolean hasDirectApkNativeLibs(android.content.pm.ApplicationInfo hostAppInfo, boolean want64) {
        String abiPrefix = want64 ? "lib/arm64-v8a/" : "lib/armeabi-v7a/";
        java.util.ArrayList<String> apks = new java.util.ArrayList<>();
        if (hostAppInfo.publicSourceDir != null && !hostAppInfo.publicSourceDir.isEmpty()) {
            apks.add(hostAppInfo.publicSourceDir);
        } else if (hostAppInfo.sourceDir != null && !hostAppInfo.sourceDir.isEmpty()) {
            apks.add(hostAppInfo.sourceDir);
        }
        String[] splits = hostAppInfo.splitPublicSourceDirs != null
                ? hostAppInfo.splitPublicSourceDirs
                : hostAppInfo.splitSourceDirs;
        if (splits != null) {
            for (String split : splits) {
                if (split != null && !split.isEmpty()) {
                    apks.add(split);
                }
            }
        }
        for (String apkPath : apks) {
            java.util.zip.ZipFile zf = null;
            try {
                File f = new File(apkPath);
                if (!f.isFile() || !f.canRead()) continue;
                zf = new java.util.zip.ZipFile(f);
                java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    java.util.zip.ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (name != null && name.startsWith(abiPrefix) && name.endsWith(".so")) {
                        if (entry.getMethod() == java.util.zip.ZipEntry.STORED) {
                            return true;
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (zf != null) {
                    try {
                        zf.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return false;
    }
}
