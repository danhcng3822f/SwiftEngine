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
        boolean want64 = top.niunaijun.blackbox.BlackBoxCore.is64Bit();
        String folderName = dir.getName();
        return want64 ? !"arm64".equals(folderName) : !"arm".equals(folderName);
    }
}
