



#include <jni.h>
#include "JniHook.h"
#include "Log.h"
#include "ArtMethod.h"
#include "Utils/TranslatorGuard.h"

static struct {
    int api_level;
    unsigned int art_field_size;
    int art_field_flags_offset;

    unsigned int art_method_size;
    int art_method_flags_offset;
    int art_method_native_offset;

    int class_flags_offset;

    jclass method_utils_class;
    jmethodID get_method_desc_id;
    jmethodID get_method_declaring_class_id;
    jmethodID get_method_name_id;

} HookEnv;

static const char *GetMethodDesc(JNIEnv *env, jobject javaMethod) {
    if (!HookEnv.method_utils_class || !javaMethod) return "";
    auto desc = reinterpret_cast<jstring>(env->CallStaticObjectMethod(HookEnv.method_utils_class,
                                                                      HookEnv.get_method_desc_id,
                                                                      javaMethod));
    return desc ? env->GetStringUTFChars(desc, JNI_FALSE) : "";
}

static const char *GetMethodDeclaringClass(JNIEnv *env, jobject javaMethod) {
    if (!HookEnv.method_utils_class || !javaMethod) return "";
    auto desc = reinterpret_cast<jstring>(env->CallStaticObjectMethod(HookEnv.method_utils_class,
                                                                      HookEnv.get_method_declaring_class_id,
                                                                      javaMethod));
    return desc ? env->GetStringUTFChars(desc, JNI_FALSE) : "";
}

static const char *GetMethodName(JNIEnv *env, jobject javaMethod) {
    if (!HookEnv.method_utils_class || !javaMethod) return "";
    auto desc = reinterpret_cast<jstring>(env->CallStaticObjectMethod(HookEnv.method_utils_class,
                                                                      HookEnv.get_method_name_id,
                                                                      javaMethod));
    return desc ? env->GetStringUTFChars(desc, JNI_FALSE) : "";
}

inline static uint32_t GetAccessFlagsAt(const char *art_obj, int offset) {
    if (!art_obj || offset <= 0) return 0;
    return *reinterpret_cast<const uint32_t *>(art_obj + offset);
}

inline static bool SetAccessFlagsAt(char *art_obj, int offset, uint32_t flags) {
    if (!art_obj || offset <= 0) return false;
    *reinterpret_cast<uint32_t *>(art_obj + offset) = flags;
    return true;
}

inline static bool AddAccessFlagAt(char *art_obj, int offset, uint32_t flag) {
    if (!art_obj || offset <= 0) return false;
    uint32_t old_flag = GetAccessFlagsAt(art_obj, offset);
    uint32_t new_flag = old_flag | flag;
    return new_flag != old_flag && SetAccessFlagsAt(art_obj, offset, new_flag);
}

inline static bool ClearAccessFlagAt(char *art_obj, int offset, uint32_t flag) {
    if (!art_obj || offset <= 0) return false;
    uint32_t old_flag = GetAccessFlagsAt(art_obj, offset);
    uint32_t new_flag = old_flag & ~flag;
    return new_flag != old_flag && SetAccessFlagsAt(art_obj, offset, new_flag);
}

inline static bool AddAccessFlag(char *art_method, uint32_t flag) {
    return AddAccessFlagAt(art_method, HookEnv.art_method_flags_offset, flag);
}

inline static bool ClearAccessFlag(char *art_method, uint32_t flag) {
    return ClearAccessFlagAt(art_method, HookEnv.art_method_flags_offset, flag);
}

inline static bool HasAccessFlag(char *art_method, uint32_t flag) {
    if (!art_method || HookEnv.art_method_flags_offset <= 0) return false;
    uint32_t flags = GetAccessFlagsAt(art_method, HookEnv.art_method_flags_offset);
    ALOGD("AccessFlag:flags = 0x%x,flag = 0x%x",flags,flag);
    return (flags & flag) == flag;
}


inline static bool IsNativeMethod(char *art_method) {
    try {
        return HasAccessFlag(art_method, kAccNative);
    } catch (...) {
        ALOGD("NativeCore: Error checking native method flag, assuming not native");
        return false;
    }
}

inline static bool ClearFastNativeFlag(char *art_method) {
    
    return HookEnv.api_level < __ANDROID_API_P__ && ClearAccessFlag(art_method, kAccFastNative);
}

static void *GetArtMethod(JNIEnv *env, jclass clazz, jmethodID methodId, bool isStatic = true) {
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        jclass executable = env->FindClass("java/lang/reflect/Executable");
        jfieldID artId = env->GetFieldID(executable, "artMethod", "J");
        jobject method = env->ToReflectedMethod(clazz, methodId, isStatic ? JNI_TRUE : JNI_FALSE);
        if (!method) {
            env->ExceptionClear();
            return nullptr;
        }
        void *res = reinterpret_cast<void *>(env->GetLongField(method, artId));
        env->DeleteLocalRef(method);
        env->DeleteLocalRef(executable);
        return res;
    } else {
        return methodId;
    }
}

static void *GetFieldMethod(JNIEnv *env, jobject field) {
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        jclass fieldClass = env->FindClass("java/lang/reflect/Field");
        jmethodID getArtField = env->GetMethodID(fieldClass, "getArtField", "()J");
        return reinterpret_cast<void *>(env->CallLongMethod(field, getArtField));
    } else {
        return env->FromReflectedField(field);
    }
}

bool CheckFlags(void *artMethod) {
    char *method = static_cast<char *>(artMethod);
    
    
    try {
        if (!HasAccessFlag(method, kAccNative)) {
            ALOGD("Method is not native, skipping hook");
            return false;
        }
        ClearFastNativeFlag(method);
        return true;
    } catch (...) {
        ALOGD("Error checking method flags, assuming not native");
        return false;
    }
}

void JniHook::HookJniFun(JNIEnv *env, jobject java_method, void *new_fun,
                         void **orig_fun, bool is_static) {
    const char *class_name = GetMethodDeclaringClass(env, java_method);
    const char *method_name = GetMethodName(env, java_method);
    const char *sign = GetMethodDesc(env, java_method);
    HookJniFun(env, class_name, method_name, sign, new_fun, orig_fun, is_static);
}

void
JniHook::HookJniFun(JNIEnv *env, const char *class_name, const char *method_name, const char *sign,
                    void *new_fun, void **orig_fun, bool is_static) {
    if (HookEnv.art_method_native_offset == 0) {
        return;
    }
    jclass clazz = env->FindClass(class_name);
    if (!clazz) {
        ALOGD("findClass fail: %s %s", class_name, method_name);
        env->ExceptionClear();
        return;
    }
    jmethodID method = nullptr;
    if (is_static) {
        method = env->GetStaticMethodID(clazz, method_name, sign);
    } else {
        method = env->GetMethodID(clazz, method_name, sign);
    }
    if (!method) {
        env->ExceptionClear();
        ALOGD("get method id fail: %s %s", class_name, method_name);
        return;
    }
    JNINativeMethod gMethods[] = {
            {method_name, sign, (void *) new_fun},
    };

    auto artMethod = reinterpret_cast<uintptr_t *>(GetArtMethod(env, clazz, method, is_static));
    if (!artMethod || !CheckFlags(artMethod)) {
        ALOGD("Skipping hook for non-native method: %s.%s", class_name, method_name);
        return;
    }
    *orig_fun = reinterpret_cast<void *>(artMethod[HookEnv.art_method_native_offset]);
    if (env->RegisterNatives(clazz, gMethods, 1) < 0) {
        ALOGE("jni hook error. class：%s, method：%s", class_name, method_name);
        return;
    }
    
    if (HookEnv.api_level == __ANDROID_API_O__ || HookEnv.api_level == __ANDROID_API_O_MR1__) {
        AddAccessFlag((char *) artMethod, kAccFastNative);
    }
    ALOGD("register class：%s, method：%s success!", class_name, method_name);
}

__attribute__((section (".mytext")))  JNICALL void native_offset
        (JNIEnv *env, jclass obj) {
}

__attribute__((section (".mytext")))  JNICALL void native_offset2
        (JNIEnv *env, jclass obj) {
}

__attribute__((section (".mytext")))  JNICALL void set_method_accessible
        (JNIEnv *env, jclass obj, jclass clazz, jobject method) {
    char *art_method = nullptr;
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        jclass executable = env->FindClass("java/lang/reflect/Executable");
        jfieldID artId = env->GetFieldID(executable, "artMethod", "J");
        art_method = reinterpret_cast<char *>(env->GetLongField(method, artId));
        env->DeleteLocalRef(executable);
    } else {
        art_method = reinterpret_cast<char *>(env->FromReflectedMethod(method));
    }
    if (!art_method) {
        return;
    }
    AddAccessFlag(art_method, kAccPublic);
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        AddAccessFlag(art_method, kAccPublicApi);
    }
}

__attribute__((section (".mytext")))  JNICALL void set_field_accessible
        (JNIEnv *env, jclass obj, jclass clazz, jobject field) {
    char *artField = static_cast<char *>(GetFieldMethod(env, field));
    AddAccessFlagAt(artField, HookEnv.art_field_flags_offset, kAccPublic);
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        AddAccessFlagAt(artField, HookEnv.art_field_flags_offset, kAccPublicApi);
    }
    ClearAccessFlagAt(artField, HookEnv.art_field_flags_offset, kAccFinal);
}

void registerNative(JNIEnv *env) {
    jclass clazz = env->FindClass("top/niunaijun/jnihook/jni/JniHook");
    JNINativeMethod gMethods[] = {
            {"nativeOffset",  "()V",                                            (void *) native_offset},
            {"nativeOffset2", "()V",                                            (void *) native_offset2},
            {"setAccessible", "(Ljava/lang/Class;Ljava/lang/reflect/Method;)V", (void *) set_method_accessible},
            {"setAccessible", "(Ljava/lang/Class;Ljava/lang/reflect/Field;)V",  (void *) set_field_accessible},
    };
    if (env->RegisterNatives(clazz, gMethods, sizeof(gMethods) / sizeof(gMethods[0])) < 0) {
        ALOGE("jni register error.");
    }
}

void JniHook::InitJniHook(JNIEnv *env, int api_level) {
    registerNative(env);
    HookEnv.api_level = api_level;

    jclass clazz = env->FindClass("top/niunaijun/jnihook/jni/JniHook");
    jmethodID nativeOffsetId = env->GetStaticMethodID(clazz, "nativeOffset", "()V");
    jmethodID nativeOffset2Id = env->GetStaticMethodID(clazz, "nativeOffset2", "()V");

    jfieldID nativeOffsetFieldId = env->GetStaticFieldID(clazz, "NATIVE_OFFSET", "I");
    jfieldID nativeOffsetField2Id = env->GetStaticFieldID(clazz, "NATIVE_OFFSET_2", "I");

    void *nativeOffsetField = GetFieldMethod(env, env->ToReflectedField(clazz, nativeOffsetFieldId,
                                                                        true));
    void *nativeOffsetField2 = GetFieldMethod(env, env->ToReflectedField(clazz, nativeOffsetField2Id,
                                                                         true));
    HookEnv.art_field_size = (size_t) nativeOffsetField2 - (size_t) nativeOffsetField;

    void *nativeOffset = GetArtMethod(env, clazz, nativeOffsetId);
    void *nativeOffset2 = GetArtMethod(env, clazz, nativeOffset2Id);
    HookEnv.art_method_size = (size_t) nativeOffset2 - (size_t) nativeOffset;

    int i = 0;
    
    auto artMethod = reinterpret_cast<uintptr_t *>(nativeOffset);
    if (swift_guard::IsRunningUnderBinaryTranslator()) {
        // Under libndk_translation/houdini, ArtMethod holds cross-ISA trampolines; keep JNI hooking disabled cleanly.
        HookEnv.art_method_native_offset = 0;
        ALOGD("Binary translator active; skipping cross-ISA JniHook native offset discovery");
    } else {
        int maxPtrSlots = (int) (HookEnv.art_method_size / sizeof(uintptr_t));
        for (i = 0; i < maxPtrSlots; ++i) {
            if (reinterpret_cast<void *>(artMethod[i]) == native_offset) {
                HookEnv.art_method_native_offset = i;
                break;
            }
        }
        if (i == maxPtrSlots) {
            HookEnv.art_method_native_offset = 0;
            ALOGE("init jni hook warning: art_method_native_offset not found");
        }
    }

    uint32_t flags = 0x0;
    flags = flags | kAccPublic;
    flags = flags | kAccStatic;
    flags = flags | kAccNative;
    flags = flags | kAccFinal;
    if (api_level >= __ANDROID_API_Q__) {
        flags = flags | kAccPublicApi;
    }
    if (api_level >= __ANDROID_API_S__) {
        flags = flags | kAccNterpInvokeFastPathFlag;
    }

    char *start = reinterpret_cast<char *>(artMethod);
    const uint32_t requiredMethodMask = kAccPublic | kAccStatic | kAccNative | kAccFinal;
    bool foundMethodFlags = false;
    int maxMethodU32Slots = (int) (HookEnv.art_method_size / sizeof(uint32_t));
    for (i = 1; i < maxMethodU32Slots; ++i) {
        auto value = *(uint32_t *) (start + i * sizeof(uint32_t));
        if (value == flags) {
            HookEnv.art_method_flags_offset = i * sizeof(uint32_t);
            foundMethodFlags = true;
            break;
        }
    }
    if (!foundMethodFlags) {
        for (i = 1; i < maxMethodU32Slots; ++i) {
            auto value = *(uint32_t *) (start + i * sizeof(uint32_t));
            if ((value & requiredMethodMask) == requiredMethodMask) {
                HookEnv.art_method_flags_offset = i * sizeof(uint32_t);
                foundMethodFlags = true;
                break;
            }
        }
    }
    if (!foundMethodFlags) {
        ALOGE("init jni hook error. art_method_flags_offset not found!");
        return;
    }

    flags = 0x0;
    flags = flags | kAccPublic;
    flags = flags | kAccStatic;
    flags = flags | kAccFinal;
    if (api_level >= __ANDROID_API_Q__) {
        flags = flags | kAccPublicApi;
    }
    char *fieldStart = reinterpret_cast<char *>(nativeOffsetField);
    const int32_t requiredFieldMask = kAccPublic | kAccStatic | kAccFinal;
    bool foundFieldFlags = false;
    int maxFieldI32Slots = (int) (HookEnv.art_field_size / sizeof(int32_t));
    for (i = 1; i < maxFieldI32Slots; ++i) {
        auto value = *(int32_t *) (fieldStart + i * sizeof(int32_t));
        if (value == flags) {
            HookEnv.art_field_flags_offset = i * sizeof(int32_t);
            foundFieldFlags = true;
            break;
        }
    }
    if (!foundFieldFlags) {
        for (i = 1; i < maxFieldI32Slots; ++i) {
            auto value = *(int32_t *) (fieldStart + i * sizeof(int32_t));
            if ((value & requiredFieldMask) == requiredFieldMask) {
                HookEnv.art_field_flags_offset = i * sizeof(int32_t);
                foundFieldFlags = true;
                break;
            }
        }
    }
    if (!foundFieldFlags) {
        ALOGE("init jni hook error. art_field_flags_offset not found!");
        return;
    }

    jclass methodUtilsLocal = env->FindClass("top/niunaijun/jnihook/MethodUtils");
    if (methodUtilsLocal) {
        HookEnv.method_utils_class = reinterpret_cast<jclass>(env->NewGlobalRef(methodUtilsLocal));
        env->DeleteLocalRef(methodUtilsLocal);
        HookEnv.get_method_desc_id = env->GetStaticMethodID(HookEnv.method_utils_class, "getDesc",
                                                            "(Ljava/lang/reflect/Method;)Ljava/lang/String;");
        HookEnv.get_method_declaring_class_id = env->GetStaticMethodID(HookEnv.method_utils_class,
                                                                       "getDeclaringClass",
                                                                       "(Ljava/lang/reflect/Method;)Ljava/lang/String;");
        HookEnv.get_method_name_id = env->GetStaticMethodID(HookEnv.method_utils_class, "getMethodName",
                                                            "(Ljava/lang/reflect/Method;)Ljava/lang/String;");
    }
}

