#pragma once

#include <cstdint>

// Resolution of the game's own symbols out of libyoyo.so — the GameMaker runner
// every script in this target is exported from.
//
// Everything here is looked up by mangled name and never by offset. GameMaker
// numbers anonymous methods in declaration order, so `anon_40_7154_40_...`
// becomes some other number the moment a line is added earlier in the project,
// while the owning-type half of the name survives a rebuild. An address, by
// contrast, survives nothing: the module is re-based on every launch.

// Resolve all game symbols from libyoyo.so (mapped from base.apk).
// Returns true if at least the critical symbols were found.
bool ResolveGameSymbols();

// Resolved function pointers (set by ResolveGameSymbols)
// GML script signature: YYRValue* script(CInstance* self, CInstance* other, YYRValue& result, int argc, YYRValue** argv)
using GmlScriptFn = void* (*)(void* self, void* other, void* result, int argc, void** argv);

// Hook target
extern void* g_draw64_addr;  // obj_game_system Draw_64 event handler

// Score functions
extern GmlScriptFn g_add_team_score;
extern GmlScriptFn g_add_enemy_score;
extern GmlScriptFn g_calc_max_score;

// Total number of anti-cheat targets
constexpr int kAntiCheatTargetCount = 7;

// Anti-cheat targets (7 functions to patch)
extern void* g_anticheat_targets[kAntiCheatTargetCount];
extern const bool g_anticheat_discard_result[kAntiCheatTargetCount];  // true = RETURN_UNDEFINED, false = RETURN_FALSE

// Variable setter for cooldown hook
extern void* g_variable_set_value_direct;

// delay_time name descriptor
extern void* g_var_delay_time;
