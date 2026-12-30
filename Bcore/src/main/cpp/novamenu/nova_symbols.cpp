// Symbol resolution for the game's own scripts.
//
// Every address the features use comes from here, and every one of them is
// looked up by mangled name. That is not a stylistic choice: this target is a
// GameMaker YYC build whose anonymous methods are named after the event that
// binds them plus a compile-order counter, so an offset remembered from one
// build is meaningless in the next, while the owning-type half of the name
// survives a rebuild. The counters in these names have already moved once
// (6930/8080 -> 7156/8765 -> 8148/9757 for the two score methods, 29736 ->
// 30844 for the match-end gate) with the bodies unchanged each time.

#include "nova_symbols.h"

#include "nova_elf.h"
#include "../Utils/ObfuscateString.h"

#include <android/log.h>
#include <dlfcn.h>

#include <cstring>

#include <dobby.h>

#define LOG_TAG "NovaMenu"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Globals
void* g_draw64_addr = nullptr;
GmlScriptFn g_add_team_score = nullptr;
GmlScriptFn g_add_enemy_score = nullptr;
GmlScriptFn g_calc_max_score = nullptr;
void* g_anticheat_targets[kAntiCheatTargetCount] = {};
void* g_variable_set_value_direct = nullptr;
void* g_var_delay_time = nullptr;

// Anti-cheat: true = discard result (RETURN_UNDEFINED), false = return false (RETURN_FALSE)
//
// The distinction is not cosmetic. The first five scripts return a bool that the
// caller reads — `PlayerManager.IsDataHack` in particular is the condition on the
// first line of the script that ends a match — so they must produce VALUE_BOOL
// false, which is what the real clean path stores. The last two have their result
// discarded, and `undefined` is what a GML function with no return statement
// actually produces, so the patched script stays indistinguishable from an empty
// one.
const bool g_anticheat_discard_result[kAntiCheatTargetCount] = {
    false,  // anon@7154 — SkillFeature.CheckIsDataHacked
    false,  // anon@6832 — Ability_Default
    false,  // anon@3854 — PlayerFeature
    false,  // anon@1633 — RentPlayerManagerConstructor
    false,  // anon@30844 — PlayerManagerConstructor.IsDataHack (AutoWin depends on this)
    true,   // anon@1806 — CheckInGameDataHack (result discarded)
    true,   // ShowPopupHacked (the popup itself)
};

static void* ResolveObfuscatedSymbol(const char* name) {
    auto mod = SWIFT_OBF("libyoyo.so");
    void* addr = NovaResolveSymbol(mod.c_str(), name);
    if (addr != nullptr) {
        return addr;
    }

    void* handle = dlopen(mod.c_str(), RTLD_NOLOAD);
    if (handle != nullptr) {
        addr = dlsym(handle, name);
        if (addr != nullptr) {
            return addr;
        }
    }

    return nullptr;
}

bool ResolveGameSymbols() {
    g_draw64_addr = ResolveObfuscatedSymbol(
        SWIFT_OBF("_Z34gml_Object_obj_game_system_Draw_64P9CInstanceS0_").c_str());
    g_add_team_score = reinterpret_cast<GmlScriptFn>(ResolveObfuscatedSymbol(
        SWIFT_OBF("_Z62gml_Script_anon_40_8148_40_gml_Object_obj_game_system_Other_17P9CInstanceS0_R8YYRValueiPPS1_").c_str()));
    g_add_enemy_score = reinterpret_cast<GmlScriptFn>(ResolveObfuscatedSymbol(
        SWIFT_OBF("_Z62gml_Script_anon_40_9757_40_gml_Object_obj_game_system_Other_17P9CInstanceS0_R8YYRValueiPPS1_").c_str()));
    g_calc_max_score = reinterpret_cast<GmlScriptFn>(ResolveObfuscatedSymbol(
        SWIFT_OBF("_Z60gml_Script_anon_40_59_40_gml_Object_obj_game_system_Other_17P9CInstanceS0_R8YYRValueiPPS1_").c_str()));
    g_variable_set_value_direct = ResolveObfuscatedSymbol(
        SWIFT_OBF("_Z24Variable_SetValue_DirectP12YYObjectBaseiiP6RValue").c_str());
    g_var_delay_time = ResolveObfuscatedSymbol(SWIFT_OBF("g_VAR_delay_time").c_str());

    auto ac0 = SWIFT_OBF("_Z55gml_Script_anon_40_7154_40_SkillFeature_40_SkillFeatureP9CInstanceS0_R8YYRValueiPPS1_");
    auto ac1 = SWIFT_OBF("_Z61gml_Script_anon_40_6832_40_Ability_Default_40_Ability_DefaultP9CInstanceS0_R8YYRValueiPPS1_");
    auto ac2 = SWIFT_OBF("_Z57gml_Script_anon_40_3854_40_PlayerFeature_40_PlayerFeatureP9CInstanceS0_R8YYRValueiPPS1_");
    auto ac3 = SWIFT_OBF("_Z87gml_Script_anon_40_1633_40_RentPlayerManagerConstructor_40_RentPlayerManagerConstructorP9CInstanceS0_R8YYRValueiPPS1_");
    auto ac4 = SWIFT_OBF("_Z80gml_Script_anon_40_30844_40_PlayerManagerConstructor_40_PlayerManagerConstructorP9CInstanceS0_R8YYRValueiPPS1_");
    auto ac5 = SWIFT_OBF("_Z62gml_Script_anon_40_1806_40_gml_Object_obj_game_system_Other_19P9CInstanceS0_R8YYRValueiPPS1_");
    auto ac6 = SWIFT_OBF("_Z26gml_Script_ShowPopupHackedP9CInstanceS0_R8YYRValueiPPS1_");
    const char* ac_names[kAntiCheatTargetCount] = {
        ac0.c_str(), ac1.c_str(), ac2.c_str(), ac3.c_str(), ac4.c_str(), ac5.c_str(), ac6.c_str(),
    };

    int ac_found = 0;
    for (int i = 0; i < kAntiCheatTargetCount; i++) {
        g_anticheat_targets[i] = ResolveObfuscatedSymbol(ac_names[i]);
        if (g_anticheat_targets[i] != nullptr) {
            ac_found++;
        }
    }

    LOGI("Symbols resolved: Draw64=%p AntiCheat=%d/%d",
         g_draw64_addr, ac_found, kAntiCheatTargetCount);

    // Critical: at minimum need Draw64 for match detection. Without it there is
    // no CInstance* to call a script on and no way to tell a match from a menu,
    // so every feature here would be guessing.
    if (g_draw64_addr == nullptr) {
        return false;
    }
    return true;
}
