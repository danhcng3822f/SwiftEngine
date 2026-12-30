LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := libdobby
LOCAL_SRC_FILES := Dobby/$(TARGET_ARCH_ABI)/libdobby.a
include $(PREBUILT_STATIC_LIBRARY)

include $(CLEAR_VARS)
LOCAL_MODULE := xdl
LOCAL_CXXFLAGS := -std=c++11 -fno-exceptions -fno-rtti
LOCAL_EXPORT_C_INCLUDES:=$(LOCAL_PATH)
LOCAL_SRC_FILES := xdl/xdl.c \
    xdl/xdl_iterate.c \
    xdl/xdl_linker.c \
    xdl/xdl_lzma.c \
    xdl/xdl_util.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)
include $(BUILD_STATIC_LIBRARY)


include $(CLEAR_VARS)
LOCAL_MODULE := imgui
LOCAL_SRC_FILES := imgui/imgui.cpp \
    imgui/imgui_draw.cpp \
    imgui/imgui_tables.cpp \
    imgui/imgui_widgets.cpp \
    imgui/backends/imgui_impl_opengl3.cpp
LOCAL_C_INCLUDES := $(LOCAL_PATH)/imgui $(LOCAL_PATH)/imgui/backends
LOCAL_CPPFLAGS := -std=c++17 -O2 -fvisibility=hidden -DIMGUI_IMPL_OPENGL_ES3 -DIMGUI_DISABLE_FILE_FUNCTIONS
include $(BUILD_STATIC_LIBRARY)


include $(CLEAR_VARS)
LOCAL_MODULE := swift
LOCAL_SRC_FILES := BoxCore.cpp \
swift_bridge.cpp \
hidden_api.cpp \
IO.cpp \
Utils/elf_util.cpp \
Hook/DexFileHook.cpp \
Hook/FileSystemHook.cpp \
Utils/VirtualSpoof.cpp \
Utils/HexDump.cpp \
Utils/AntiDetection.cpp \
Utils/AntiReverse.cpp \
Hook/VMClassLoaderHook.cpp \
Hook/UnixFileSystemHook.cpp \
Hook/BinderHook.cpp \
Hook/BaseHook.cpp \
JniHook/JniHook.cpp \
novamenu/nova_stub.cpp \
novamenu/nova_egl_hook.cpp \
novamenu/nova_touch.cpp \
novamenu/nova_hud.cpp \
novamenu/nova_elf.cpp \
novamenu/nova_symbols.cpp \
novamenu/nova_features.cpp \
novamenu/imgui_overlay.cpp

LOCAL_C_INCLUDES += $(LOCAL_PATH) $(LOCAL_PATH)/novamenu $(LOCAL_PATH)/Dobby $(LOCAL_PATH)/imgui $(LOCAL_PATH)/imgui/backends
LOCAL_CFLAGS += -Wno-error=format-security -fvisibility=hidden -ffunction-sections -fdata-sections -w
LOCAL_CPPFLAGS += -Wno-error=format-security -fvisibility=hidden -fvisibility-inlines-hidden -ffunction-sections -fdata-sections -w -Werror -fms-extensions -O2 -std=c++17 -DIMGUI_IMPL_OPENGL_ES3 -DIMGUI_DISABLE_FILE_FUNCTIONS
LOCAL_LDFLAGS += -Wl,--gc-sections,--strip-all,-z,max-page-size=16384
LOCAL_ARM_MODE := arm

LOCAL_CPP_FEATURES := exceptions
LOCAL_STATIC_LIBRARIES := libdobby xdl imgui
LOCAL_LDLIBS := -llog -landroid -lz -lEGL -lGLESv3
include $(BUILD_SHARED_LIBRARY)
