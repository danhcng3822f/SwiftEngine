#if __has_include(<jni.h>)
#include <jni.h>
#include "c_platform.h"

JNIEXPORT void JNICALL
Java_top_niunaijun_blackbox_core_SwiftNative_nativeBoot(
    JNIEnv* env, jclass clazz, jstring host_package, jboolean release_mode) {
    (void)clazz;
    const char* pkg = NULL;
    if (host_package != NULL) {
        pkg = (*env)->GetStringUTFChars(env, host_package, NULL);
    }
    swift_engine_boot(pkg != NULL ? pkg : "", release_mode == JNI_TRUE);
    if (pkg != NULL) {
        (*env)->ReleaseStringUTFChars(env, host_package, pkg);
    }
}

JNIEXPORT jint JNICALL
Java_top_niunaijun_blackbox_core_SwiftNative_nativeEvaluateSecurity(
    JNIEnv* env, jclass clazz, jboolean deep_scan) {
    (void)env;
    (void)clazz;
    return (jint)swift_engine_evaluate_security(deep_scan == JNI_TRUE);
}

JNIEXPORT jint JNICALL
Java_top_niunaijun_blackbox_core_SwiftNative_nativeCheckPackagePolicy(
    JNIEnv* env, jclass clazz, jstring package_name) {
    (void)clazz;
    if (package_name == NULL) {
        return 0;
    }
    const char* pkg = (*env)->GetStringUTFChars(env, package_name, NULL);
    int32_t verdict = swift_engine_check_package_policy(pkg != NULL ? pkg : "");
    if (pkg != NULL) {
        (*env)->ReleaseStringUTFChars(env, package_name, pkg);
    }
    return (jint)verdict;
}

JNIEXPORT void JNICALL
Java_top_niunaijun_blackbox_core_SwiftNative_nativeSetMenuEnabled(
    JNIEnv* env, jclass clazz, jboolean enabled) {
    (void)env;
    (void)clazz;
    swift_engine_set_menu_enabled(enabled == JNI_TRUE);
}

JNIEXPORT jboolean JNICALL
Java_top_niunaijun_blackbox_core_SwiftNative_nativeIsMenuEnabled(
    JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    return swift_engine_is_menu_enabled() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_top_niunaijun_blackbox_core_SwiftNative_nativeGetStatusJson(
    JNIEnv* env, jclass clazz) {
    (void)clazz;
    char buf[1024];
    int32_t len = swift_engine_export_status_json(buf, (int32_t)sizeof(buf));
    if (len <= 0) {
        return (*env)->NewStringUTF(env, "{}");
    }
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jstring JNICALL
Java_top_niunaijun_blackbox_core_SwiftNative_nativeGetIdentity(
    JNIEnv* env, jclass clazz) {
    (void)clazz;
    char buf[128];
    swift_engine_get_identity(buf, (int32_t)sizeof(buf));
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jlong JNICALL
Java_top_niunaijun_blackbox_core_SwiftNative_nativeDeriveSessionToken(
    JNIEnv* env, jclass clazz, jstring seed) {
    (void)clazz;
    const char* raw = NULL;
    if (seed != NULL) {
        raw = (*env)->GetStringUTFChars(env, seed, NULL);
    }
    uint64_t token = swift_engine_derive_session_token(raw != NULL ? raw : "");
    if (raw != NULL) {
        (*env)->ReleaseStringUTFChars(env, seed, raw);
    }
    return (jlong)token;
}
#endif
