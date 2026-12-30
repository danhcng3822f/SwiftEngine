package top.niunaijun.blackbox.core.system.pm;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ConfigurationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.InstrumentationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.PermissionInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.os.Build;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

import black.android.content.pm.BRApplicationInfoL;
import black.android.content.pm.BRApplicationInfoN;
import black.android.content.pm.BRPackageParserSigningDetails;
import black.android.content.pm.BRSigningInfo;
import black.android.content.res.BRAssetManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.utils.ArrayUtils;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


@SuppressLint({"SdCardPath", "NewApi"})
public class PackageManagerCompat {

    public static PackageInfo generatePackageInfo(BPackageSettings ps, int flags, BPackageUserState state, int userId) {
        if (ps == null) {
            return null;
        }
        BPackage p = ps.pkg;
        if (p != null) {
            PackageInfo packageInfo = null;
            try {
                packageInfo = generatePackageInfo(p, flags, 0, 0, state, userId);
            } catch (Throwable ignored) {
            }
            return packageInfo;
        }
        return null;
    }

    public static PackageInfo generatePackageInfo(BPackage p, int flags, long firstInstallTime, long lastUpdateTime, BPackageUserState state, int userId) {
        if (!checkUseInstalledOrHidden(flags, state, p.applicationInfo)) {
            return null;
        }

        PackageInfo pi = new PackageInfo();
        pi.packageName = p.packageName;
        pi.versionCode = p.mVersionCode;
        pi.versionName = p.mVersionName;
        pi.sharedUserId = p.mSharedUserId;
        pi.sharedUserLabel = p.mSharedUserLabel;
        pi.applicationInfo = generateApplicationInfo(p, flags, state, userId);

        pi.firstInstallTime = firstInstallTime;
        pi.lastUpdateTime = lastUpdateTime;
        if (!p.requestedPermissions.isEmpty()) {
            String[] requestedPermissions = new String[p.requestedPermissions.size()];
            p.requestedPermissions.toArray(requestedPermissions);
            pi.requestedPermissions = requestedPermissions;
        }

        if ((flags & PackageManager.GET_GIDS) != 0) {
            pi.gids = new int[]{};
        }
        if ((flags & PackageManager.GET_CONFIGURATIONS) != 0) {
            int N = p.configPreferences != null ? p.configPreferences.size() : 0;
            if (N > 0) {
                pi.configPreferences = new ConfigurationInfo[N];
                p.configPreferences.toArray(pi.configPreferences);
            }
            N = p.reqFeatures != null ? p.reqFeatures.size() : 0;
            if (N > 0) {
                pi.reqFeatures = new FeatureInfo[N];
                p.reqFeatures.toArray(pi.reqFeatures);
            }
        }
        if ((flags & PackageManager.GET_ACTIVITIES) != 0) {
            pi.activities = null;
            final int N = p.activities.size();
            if (N > 0) {
                int num = 0;
                final ActivityInfo[] res = new ActivityInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Activity a = p.activities.get(i);
                    res[num++] = generateActivityInfo(a, flags, state, userId);
                }
                pi.activities = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_RECEIVERS) != 0) {
            pi.receivers = null;
            final int N = p.receivers.size();
            if (N > 0) {
                int num = 0;
                final ActivityInfo[] res = new ActivityInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Activity a = p.receivers.get(i);
                    res[num++] = generateActivityInfo(a, flags, state, userId);
                }
                pi.receivers = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_SERVICES) != 0) {
            pi.services = null;
            final int N = p.services.size();
            if (N > 0) {
                int num = 0;
                final ServiceInfo[] res = new ServiceInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Service s = p.services.get(i);
                    
                    ServiceInfo serviceInfo = generateServiceInfo(s, flags, state, userId);
                    if(serviceInfo == null) continue;
                    if ((flags & PackageManager.GET_META_DATA) != 0) {
                        if(serviceInfo.metaData != null){
                            res[num++] = serviceInfo;
                        }
                    }else{
                        res[num++] = serviceInfo;
                    }
                }
                pi.services = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_PROVIDERS) != 0) {
            pi.providers = null;
            final int N = p.providers.size();
            if (N > 0) {
                int num = 0;
                final ProviderInfo[] res = new ProviderInfo[N];
                for (int i = 0; i < N; i++) {
                    final BPackage.Provider pr = p.providers.get(i);
                    ProviderInfo providerInfo = generateProviderInfo(pr, flags, state, userId);
                    if (providerInfo != null) {
                        res[num++] = providerInfo;
                    }
                }
                pi.providers = ArrayUtils.trimToSize(res, num);
            }
        }
        if ((flags & PackageManager.GET_INSTRUMENTATION) != 0) {
            pi.instrumentation = null;
            int N = p.instrumentation.size();
            if (N > 0) {
                pi.instrumentation = new InstrumentationInfo[N];
                for (int i = 0; i < N; i++) {
                    pi.instrumentation[i] = generateInstrumentationInfo(
                            p.instrumentation.get(i), flags);
                }
            }
        }
        if ((flags & PackageManager.GET_PERMISSIONS) != 0) {
            pi.permissions = null;
            int N = p.permissions.size();
            if (N > 0) {
                pi.permissions = new PermissionInfo[N];
                for (int i = 0; i < N; i++) {
                    pi.permissions[i] = generatePermissionInfo(p.permissions.get(i), flags);
                }
            }
            pi.requestedPermissions = null;
            N = p.requestedPermissions.size();
            if (N > 0) {
                pi.requestedPermissions = new String[N];
                pi.requestedPermissionsFlags = new int[N];
                for (int i = 0; i < N; i++) {
                    final String perm = p.requestedPermissions.get(i);
                    pi.requestedPermissions[i] = perm;
                    




                }
            }
        }
        PackageInfo base = null;
        try {
            base = BlackBoxCore.getContext().getPackageManager().getPackageInfo(p.packageName, flags);
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        if ((flags & PackageManager.GET_SIGNATURES) != 0) {
            if (base == null) {
                pi.signatures = p.mSignatures;
            } else {
                pi.signatures = base.signatures;
            }
        }
        if (BuildCompat.isPie()) {
            if ((flags & PackageManager.GET_SIGNING_CERTIFICATES) != 0) {
                if (base != null && base.signingInfo != null) {
                    pi.signingInfo = base.signingInfo;
                } else {
                    android.content.pm.Signature[] sigs = p.mSigningDetails != null
                            ? p.mSigningDetails.signatures
                            : p.mSignatures;
                    android.content.pm.SigningInfo createdInfo = null;
                    if (sigs != null && sigs.length > 0) {
                        for (String detailsClsName : new String[]{
                                "android.content.pm.SigningDetails",
                                "android.content.pm.PackageParser$SigningDetails"
                        }) {
                            try {
                                Class<?> detailsCls = Class.forName(detailsClsName);
                                Object details = null;
                                try {
                                    java.lang.reflect.Constructor<?> ctor = detailsCls.getDeclaredConstructor(
                                            android.content.pm.Signature[].class, int.class);
                                    ctor.setAccessible(true);
                                    details = ctor.newInstance(sigs, 3);
                                } catch (Throwable ignored) {
                                    try {
                                        java.lang.reflect.Constructor<?> ctor2 = detailsCls.getDeclaredConstructor(
                                                android.content.pm.Signature[].class, int.class,
                                                android.util.ArraySet.class, android.content.pm.Signature[].class);
                                        ctor2.setAccessible(true);
                                        details = ctor2.newInstance(sigs, 3, null, null);
                                    } catch (Throwable ignored2) {
                                    }
                                }
                                if (details != null) {
                                    java.lang.reflect.Constructor<android.content.pm.SigningInfo> siCtor =
                                            android.content.pm.SigningInfo.class.getDeclaredConstructor(detailsCls);
                                    siCtor.setAccessible(true);
                                    createdInfo = siCtor.newInstance(details);
                                    break;
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    if (createdInfo == null && android.os.Build.VERSION.SDK_INT < 33) {
                        try {
                            PackageParser.SigningDetails signingDetails = PackageParser.SigningDetails.UNKNOWN;
                            if (signingDetails != null && sigs != null) {
                                BRPackageParserSigningDetails.get(signingDetails)._set_signatures(sigs);
                                createdInfo = BRSigningInfo.get()._new(signingDetails);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    if (createdInfo == null) {
                        try {
                            createdInfo = new android.content.pm.SigningInfo();
                        } catch (Throwable ignored) {
                        }
                    }
                    pi.signingInfo = createdInfo;
                }
            }
        }
        return pi;
    }

    public static ActivityInfo generateActivityInfo(BPackage.Activity a, int flags, BPackageUserState state, int userId) {
        if (!checkUseInstalledOrHidden(flags, state, a.info.applicationInfo)) {
            return null;
        }
        
        ActivityInfo ai = new ActivityInfo(a.info);
        ai.metaData = a.metaData;
        ai.processName = BPackageManagerService.fixProcessName(ai.packageName, ai.processName);
        ai.applicationInfo = generateApplicationInfo(a.owner, flags, state, userId);
        return ai;
    }

    public static ServiceInfo generateServiceInfo(BPackage.Service s, int flags, BPackageUserState state, int userId) {
        if (!checkUseInstalledOrHidden(flags, state, s.info.applicationInfo)) {
            return null;
        }
        
        ServiceInfo si = new ServiceInfo(s.info);
        si.metaData = s.metaData;
        si.processName = BPackageManagerService.fixProcessName(si.packageName, si.processName);
        si.applicationInfo = generateApplicationInfo(s.owner, flags, state, userId);
        return si;
    }

    public static ProviderInfo generateProviderInfo(BPackage.Provider p, int flags, BPackageUserState state, int userId) {
        if (!checkUseInstalledOrHidden(flags, state, p.info.applicationInfo)) {
            return null;
        }
        
        ProviderInfo pi = new ProviderInfo(p.info);
        if (pi.authority == null)
            return null;
        pi.metaData = p.metaData;
        pi.processName = BPackageManagerService.fixProcessName(pi.packageName, pi.processName);
        if ((flags & PackageManager.GET_URI_PERMISSION_PATTERNS) == 0) {
            pi.uriPermissionPatterns = null;
        }
        pi.applicationInfo = generateApplicationInfo(p.owner, flags, state, userId);
        return pi;
    }

    public static PermissionInfo generatePermissionInfo(
            BPackage.Permission p, int flags) {
        if (p == null) return null;
        if ((flags & PackageManager.GET_META_DATA) == 0) {
            return p.info;
        }
        PermissionInfo pi = new PermissionInfo(p.info);
        pi.metaData = p.metaData;
        return pi;
    }

    public static InstrumentationInfo generateInstrumentationInfo(
            BPackage.Instrumentation i, int flags) {
        if (i == null) return null;
        if ((flags & PackageManager.GET_META_DATA) == 0) {
            return i.info;
        }
        InstrumentationInfo ii = new InstrumentationInfo(i.info);
        ii.metaData = i.metaData;
        return ii;
    }

    public static ApplicationInfo generateApplicationInfo(BPackage p, int flags, BPackageUserState state, int userId) {
        if (!checkUseInstalledOrHidden(flags, state, p.applicationInfo)) {
            return null;
        }
        ApplicationInfo baseApplication;
        try {
            baseApplication = BlackBoxCore.getPackageManager().getApplicationInfo(BlackBoxCore.getHostPkg(), flags);
        } catch (Exception e) {
            return null;
        }
        ApplicationInfo hostTargetApp = null;
        if (p.installOption != null && p.installOption.isFlag(InstallOption.FLAG_SYSTEM)) {
            try {
                hostTargetApp = BlackBoxCore.getPackageManager().getApplicationInfo(p.packageName, 0);
            } catch (Throwable ignored) {
            }
        }
        String sourceDir = (hostTargetApp != null && hostTargetApp.sourceDir != null)
                ? hostTargetApp.sourceDir
                : p.baseCodePath;
        if (p.applicationInfo == null) {
            p.applicationInfo = BlackBoxCore.getPackageManager()
                    .getPackageArchiveInfo(sourceDir, 0).applicationInfo;
        }
        ApplicationInfo ai = new ApplicationInfo(p.applicationInfo);
        if ((flags & PackageManager.GET_META_DATA) != 0) {
            ai.metaData = p.mAppMetaData;
        }
        ai.dataDir = BEnvironment.getDataDir(ai.packageName, userId).getAbsolutePath();
        File appLibDir = BEnvironment.getAppLibDir(ai.packageName);
        boolean hasExtractedSo = appLibDir.isDirectory() && appLibDir.list() != null && appLibDir.list().length > 0;
        if (hostTargetApp != null) {
            // Propagate Split APK paths (config/ABI/DynamicAssetDelivery splits) from host install.
            if (hostTargetApp.splitSourceDirs != null && hostTargetApp.splitSourceDirs.length > 0) {
                ai.splitSourceDirs = hostTargetApp.splitSourceDirs;
            }
            if (hostTargetApp.splitPublicSourceDirs != null && hostTargetApp.splitPublicSourceDirs.length > 0) {
                ai.splitPublicSourceDirs = hostTargetApp.splitPublicSourceDirs;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && hostTargetApp.splitNames != null && hostTargetApp.splitNames.length > 0) {
                ai.splitNames = hostTargetApp.splitNames;
            }
            if ((hostTargetApp.flags & ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS) == 0) {
                ai.flags &= ~ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS;
            } else {
                ai.flags |= ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS;
            }
            if (!hasExtractedSo && hostTargetApp.nativeLibraryDir != null) {
                ai.nativeLibraryDir = hostTargetApp.nativeLibraryDir;
            }
        }
        if (p.installOption == null || !p.installOption.isFlag(InstallOption.FLAG_SYSTEM) || hasExtractedSo) {
            ai.nativeLibraryDir = appLibDir.getAbsolutePath();
        }
        ai.processName = BPackageManagerService.fixProcessName(p.packageName, ai.packageName);
        ai.publicSourceDir = (hostTargetApp != null && hostTargetApp.publicSourceDir != null)
                ? hostTargetApp.publicSourceDir
                : sourceDir;
        ai.sourceDir = sourceDir;
        ai.uid = p.mExtras.appId;


        if (BuildCompat.isL()) {
            BRApplicationInfoL.get(ai)._set_primaryCpuAbi(
                    BlackBoxCore.is64Bit() ? "arm64-v8a" : "armeabi-v7a");
            String scanDir = null;
            String scanPublicDir = null;
            if (hostTargetApp != null) {
                scanDir = BRApplicationInfoL.get(hostTargetApp).scanSourceDir();
                scanPublicDir = BRApplicationInfoL.get(hostTargetApp).scanPublicSourceDir();
            }
            if (scanDir == null && sourceDir != null) {
                scanDir = new File(sourceDir).getParent();
            }
            if (scanPublicDir == null) {
                scanPublicDir = scanDir;
            }
            if (scanDir == null) {
                scanDir = BRApplicationInfoL.get(baseApplication).scanSourceDir();
            }
            if (scanPublicDir == null) {
                scanPublicDir = BRApplicationInfoL.get(baseApplication).scanPublicSourceDir();
            }
            BRApplicationInfoL.get(ai)._set_scanPublicSourceDir(scanPublicDir);
            BRApplicationInfoL.get(ai)._set_scanSourceDir(scanDir);
        }
        if (BuildCompat.isN()) {
            ai.deviceProtectedDataDir = BEnvironment.getDeDataDir(p.packageName, userId).getAbsolutePath();

            if (BRApplicationInfoN.get(ai)._check_deviceEncryptedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_deviceEncryptedDataDir(ai.deviceProtectedDataDir);
            }
            if (BRApplicationInfoN.get(ai)._check_credentialEncryptedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_credentialEncryptedDataDir(ai.dataDir);
            }
            if (BRApplicationInfoN.get(ai)._check_deviceProtectedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_deviceProtectedDataDir(ai.deviceProtectedDataDir);
            }
            if (BRApplicationInfoN.get(ai)._check_credentialProtectedDataDir() != null) {
                BRApplicationInfoN.get(ai)._set_credentialProtectedDataDir(ai.dataDir);
            }
        }
        fixJar(ai);
        return ai;
    }

    private static boolean checkUseInstalledOrHidden(int flags, BPackageUserState state,
                                                     ApplicationInfo appInfo) {
        if (AppSystemEnv.isBlackPackage(appInfo.packageName))
            return false;
        
        if (!state.installed || state.hidden) {
            return false;
        }
        return true;
    }

    private static void fixJar(ApplicationInfo info) {
        String APACHE_LEGACY_JAR = "/system/framework/org.apache.http.legacy.boot.jar";
        String APACHE_LEGACY_JAR_Q = "/system/framework/org.apache.http.legacy.jar";
        Set<String> sharedLibraryFileList = new HashSet<>();
        if (BuildCompat.isQ()) {
            if (!FileUtils.isExist(APACHE_LEGACY_JAR_Q)) {
                sharedLibraryFileList.add(APACHE_LEGACY_JAR);
            } else {
                sharedLibraryFileList.add(APACHE_LEGACY_JAR_Q);
            }
        } else {
            sharedLibraryFileList.add(APACHE_LEGACY_JAR);
        }





        info.sharedLibraryFiles = sharedLibraryFileList.toArray(new String[]{});
    }

    public static Resources getResources(Context context, ApplicationInfo appInfo) {
        BPackageSettings ps = BPackageManagerService.get().getBPackageSetting(appInfo.packageName);
        if (ps != null) {
            AssetManager assets = BRAssetManager.get()._new();
            String basePath = (appInfo != null && appInfo.sourceDir != null) ? appInfo.sourceDir : ps.pkg.baseCodePath;
            BRAssetManager.get(assets).addAssetPath(basePath);
            if (appInfo != null && appInfo.splitSourceDirs != null) {
                for (String splitPath : appInfo.splitSourceDirs) {
                    if (splitPath != null && !splitPath.isEmpty()) {
                        BRAssetManager.get(assets).addAssetPath(splitPath);
                    }
                }
            }
            Resources hostRes = context.getResources();
            return new Resources(assets, hostRes.getDisplayMetrics(), hostRes.getConfiguration());
        }
        return null;
    }
}
