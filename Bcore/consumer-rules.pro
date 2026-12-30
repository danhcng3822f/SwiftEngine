# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod
-keep class black.** { *; }
-keep interface black.** { *; }
-keep class top.niunaijun.blackbox.** { *; }
-keep class top.niunaijun.blackbox.core.SwiftNative { *; }
-keep class top.niunaijun.blackbox.core.NovaMenuNative { *; }
-keep class top.niunaijun.blackbox.core.NovaOverlayManager { *; }
-keep class * extends top.niunaijun.blackbox.fake.frameworks.BlackManager { *; }
-keep class * implements android.os.IInterface { *; }
-keep class * extends android.os.Binder { *; }
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}
-keep class top.niunaijun.jnihook.** { *; }
-keep class top.niunaijun.blackreflection.** { *; }
-keep class mirror.** { *; }
-keep class android.** { *; }
-keep class com.android.** { *; }

