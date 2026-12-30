// Game features, ported from the external Kotlin back-end (ScoreCall,
// SkillCooldown, AntiCheatBlock, AutoWin, and OverlayService's match poll) into
// the injected library.
//
// What the port changes, and why it is simpler here. Externally, a GML script
// could not be invoked at all: it needs the engine's `CInstance*` and it has to
// run on the game's own thread, so the root back-end mapped an executable page
// over `obj_game_system`'s Draw GUI event and the app poked a request slot over a
// pipe. Inside the process there is no such problem — this code already runs on
// the render thread, in the game's own address space — so a call is a call, and
// the request slot, the ack counter and the result slot all disappear. What
// remains is the part that was never about transport: which scripts to call, with
// what value layout, and when.

#include "nova_features.h"

#include <android/log.h>

#include <atomic>
#include <cstdint>
#include <cstring>
#include <ctime>

#include <dobby.h>
#include "../Utils/TranslatorGuard.h"

#include "nova_symbols.h"

#define LOG_TAG "NovaMenu"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Menu state, exported from imgui_overlay.cpp. The switches are written on the
// render thread by the menu and read here on the same thread; the status codes go
// the other way. Both sides are relaxed atomics behind these accessors.
void UpdateScoreCallStatus(int status);
void UpdateAutoWinStatus(int status);
void UpdateSkillCooldownStatus(int status);
void UpdateBlockAntiCheatStatus(int status);
void UpdateBlockAntiCheatCoverage(int patched, int expected);
void ArmBlockAntiCheat();
bool IsScoreButtonsEnabled();
bool IsAutoWinEnabled();
bool IsSkillNoCooldownEnabled();
bool IsBlockAntiCheatEnabled();

namespace {

// ---------------------------------------------------------------------------
// A. YYRValue layout
// ---------------------------------------------------------------------------

// YYRValue: 16 bytes total
// +0:  8 bytes — payload (double for REAL, pointer for STRING, etc.)
// +12: 4 bytes — kind (0=REAL, 1=STRING, 5=UNDEFINED, 13=BOOL)
struct YYRValue {
    union {
        double real;
        void* ptr;
        int64_t i64;
    };
    int32_t flags;  // padding
    int32_t kind;
};
static_assert(sizeof(YYRValue) == 16, "YYRValue size mismatch");

constexpr int32_t kRValueKindReal = 0;
constexpr int32_t kRValueKindBool = 13;
constexpr int32_t kRValueKindUndefined = 5;

// Feature status codes, mirroring the enums the menu's status text switches on.
constexpr int kStatusWaiting = 0;
constexpr int kStatusArmed = 1;
constexpr int kStatusInactive = 2;
constexpr int kStatusFailed = 3;
constexpr int kStatusFired = 4;
constexpr int kStatusHolding = 5;

// Score slots. Kept as the same two values the external ScoreCall used, so the
// on-screen buttons keep one vocabulary across the port.
constexpr int kSlotTeam = 1;
constexpr int kSlotEnemy = 2;

// The range a win threshold may plausibly fall in. The game's own modes are 15
// and 25, and a real deuce can raise the target as far as the 50 that
// `CalculateMaxScoreForDeuce` clamps to. A value outside this range means the
// call did not return what this code thinks it did — a renamed script resolving
// to something else — and Auto Win reports a failure rather than scoring an
// arbitrary number of points. `gameState.maxScore` is -1.0 until the match data
// finishes loading, and that lands outside the range rather than being
// special-cased.
constexpr int kMaxScoreLowest = 1;
constexpr int kMaxScoreHighest = 200;

int64_t NowNanos() {
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000000000LL +
           static_cast<int64_t>(ts.tv_nsec);
}

// ---------------------------------------------------------------------------
// B. Draw_64 hook
//
// `obj_game_system` owns the match state, and the instance its Draw GUI event
// runs on is the instance both score methods are bound to — so the `self` seen
// here is exactly the `self` a score call needs, and it is taken from the game
// rather than constructed.
//
// The counter is the match detector. `obj_game_system` is not persistent — its
// Create event never sets `persistent` — so this event only runs while a match
// room is loaded. A counter that stops advancing is a match that ended, and no
// read of a game variable states that as directly.
// ---------------------------------------------------------------------------

std::atomic<void*> g_draw64_self{nullptr};  // CInstance* from the game thread
void* (*g_orig_draw64)(void* self, void* other) = nullptr;
std::atomic<uint32_t> g_frame_counter{0};
bool g_draw64_hooked = false;

void* HookedDraw64(void* self, void* other) {
    g_draw64_self.store(self, std::memory_order_relaxed);
    g_frame_counter.fetch_add(1, std::memory_order_relaxed);
    return g_orig_draw64(self, other);
}

// ---------------------------------------------------------------------------
// C. Anti-cheat patching
//
// The checks are ordinary GML scripts of the form
//
//     if (DataHash != CreateInGameDataHash()) { RecordLog(...); ShowPopupHacked(); }
//
// and the whole requirement is "return a constant". A trampoline hook would need
// a page of executable memory, a stub and teardown state, seven times over, to
// preserve behaviour nothing wants preserved. Five instructions written over the
// entry point does it, and the original bytes are read out first so the patch is
// exactly as reversible as a hook.
//
// A compiled GML script is
//
//     YYRValue* script(CInstance* self, CInstance* other, YYRValue& result,
//                      int argc, YYRValue** argv)
//
// so `result` arrives in x2 and is also the return value. The stub clears the
// payload, writes the kind, and returns the slot — which is what the real
// `CheckIsDataHacked` does on its clean path, down to the kind: it stores 13
// (VALUE_BOOL), not 0.
// ---------------------------------------------------------------------------

// RETURN_FALSE (kind=13, payload=0 → bool false):
const uint8_t kReturnFalse[20] = {
    0x5F, 0x00, 0x00, 0xF9,  // str xzr, [x2]         — zero payload
    0xA8, 0x01, 0x80, 0x52,  // mov w8, #13            — VALUE_BOOL
    0x48, 0x0C, 0x00, 0xB9,  // str w8, [x2, #12]      — write kind
    0xE0, 0x03, 0x02, 0xAA,  // mov x0, x2             — return result
    0xC0, 0x03, 0x5F, 0xD6,  // ret
};

// RETURN_UNDEFINED (kind=5): for the two scripts whose return value nobody
// reads. Returning a bool would work too, but `undefined` is what a GML function
// with no return statement actually produces, so the patched script stays
// indistinguishable from an empty one.
const uint8_t kReturnUndefined[20] = {
    0x5F, 0x00, 0x00, 0xF9,  // str xzr, [x2]
    0xA8, 0x00, 0x80, 0x52,  // mov w8, #5             — VALUE_UNDEFINED
    0x48, 0x0C, 0x00, 0xB9,  // str w8, [x2, #12]
    0xE0, 0x03, 0x02, 0xAA,  // mov x0, x2
    0xC0, 0x03, 0x5F, 0xD6,  // ret
};

constexpr uint32_t kStubSize = 20;
static_assert(sizeof(kReturnFalse) == kStubSize, "stub size mismatch");
static_assert(sizeof(kReturnUndefined) == kStubSize, "stub size mismatch");

uint8_t g_anticheat_originals[kAntiCheatTargetCount][kStubSize] = {};
bool g_anticheat_patched[kAntiCheatTargetCount] = {};
int g_anticheat_patched_count = 0;
// Set once a patch pass has run, so a build where every symbol went missing is
// reported as a failure instead of retried on every frame for the whole session.
bool g_anticheat_attempted = false;

void PatchAntiCheat() {
    g_anticheat_attempted = true;
#if !defined(__aarch64__)
    LOGW("Anti-cheat stubs require arm64-v8a; skipping on 32-bit ABI");
    return;
#else
    if (swift_guard::IsRunningUnderBinaryTranslator()) {
        LOGI("Binary translator active; skipping CodePatch anti-cheat stubs");
        return;
    }
    for (int i = 0; i < kAntiCheatTargetCount; i++) {
        if (g_anticheat_patched[i] || g_anticheat_targets[i] == nullptr) {
            continue;
        }
        // Read before write, so removal restores real bytes rather than an
        // assumption about what a script prologue looks like.
        std::memcpy(g_anticheat_originals[i], g_anticheat_targets[i], kStubSize);
        const uint8_t* stub =
            g_anticheat_discard_result[i] ? kReturnUndefined : kReturnFalse;
        if (CodePatch(g_anticheat_targets[i], const_cast<uint8_t*>(stub),
                      kStubSize) != kMemoryOperationSuccess) {
            LOGW("Anti-cheat patch %d failed at %p", i, g_anticheat_targets[i]);
            continue;
        }
        g_anticheat_patched[i] = true;
        g_anticheat_patched_count++;
    }
    LOGI("Anti-cheat: %d/%d checks silenced", g_anticheat_patched_count,
         kAntiCheatTargetCount);
#endif
}

void RestoreAntiCheat() {
#if defined(__aarch64__)
    for (int i = 0; i < kAntiCheatTargetCount; i++) {
        if (!g_anticheat_patched[i]) {
            continue;
        }
        CodePatch(g_anticheat_targets[i], g_anticheat_originals[i], kStubSize);
        g_anticheat_patched[i] = false;
    }
#endif
    g_anticheat_patched_count = 0;
    // Cleared so that switching the block back on re-patches rather than
    // reporting the previous pass's outcome forever.
    g_anticheat_attempted = false;
}

// ---------------------------------------------------------------------------
// D. Variable_SetValue_Direct hook (No Cooldown)
//
// A skill's cooldown has no address to poke: the struct is allocated when the
// skill is assigned, there is one per player, and the fields are looked up by an
// interned name id. What there is, is the one engine function every such
// assignment passes through with the name id already in a register. The filter
// rewrites the payload to 0.0 for exactly one id — `delay_time`, the value the
// countdown reloads from — and lets every other variable in the game through
// untouched.
// ---------------------------------------------------------------------------

// void Variable_SetValue_Direct(YYObjectBase* self, int name_id, int array_index, RValue* value)
using SetValueDirectFn = void (*)(void*, int, int, YYRValue*);
SetValueDirectFn g_orig_set_value_direct = nullptr;
// Atomic: written by TickFeatures on the render thread while the engine is still
// interning names, read by the hook on whichever thread assigns a variable.
std::atomic<int32_t> g_delay_time_name_id{-1};
bool g_cooldown_hooked = false;
std::atomic<bool> g_cooldown_enabled{false};
std::atomic<uint32_t> g_cooldown_rewrites{0};

void HookedSetValueDirect(void* self, int name_id, int array_index, YYRValue* value) {
    // If this is delay_time and it's a REAL value, zero it (no cooldown)
    const int32_t wanted = g_delay_time_name_id.load(std::memory_order_relaxed);
    if (g_cooldown_enabled.load(std::memory_order_relaxed) &&
        wanted > 0 &&
        name_id == wanted &&
        value != nullptr &&
        value->kind == kRValueKindReal) {
        value->real = 0.0;
        g_cooldown_rewrites.fetch_add(1, std::memory_order_relaxed);
    }
    g_orig_set_value_direct(self, name_id, array_index, value);
}

// Reads the interned id out of the `g_VAR_delay_time` descriptor.
//
// Never hard-coded: GameMaker interns every instance-variable name during
// startup, so this number does not exist until the game runs. The descriptor is
// 16 bytes, `{const char* name; int32_t id; int32_t pad}`, and is still
// 0xFFFFFFFF in the file on disk. Confirmed on device, at the address the
// resolver reported:
//
//   +0  0x0000007e976dac91  ->  "delay_time"
//   +8  0x000000000001d807  ->  120839, the interned id
//
// And the descriptor 16 bytes earlier held id 0x1d806, so ids are handed out
// sequentially as each name is interned.
int32_t ReadDelayTimeNameId() {
    if (g_var_delay_time == nullptr) {
        return -1;
    }
    int32_t id = *reinterpret_cast<int32_t*>(
        reinterpret_cast<uint8_t*>(g_var_delay_time) + 8);
    // Refused rather than guessed: a zero or uninterned id would make the filter
    // rewrite whichever variable the engine happened to intern first, which is a
    // corrupted game rather than a missing feature.
    if (id <= 0) {
        return -1;  // 0 = uninitialized, -1 = uninterned
    }
    return id;
}

// Polls for the id until the engine has interned it.
//
// Called once per frame while the id is still unknown, because reading it once at
// InitFeatures() is too early and always failed. The library's constructor runs
// from RunnerJNILib's static initialiser — the game's own
// `System.loadLibrary("yoyo")` — so init happens before the runner has parsed
// game.win and interned a single variable name. Device evidence: every Nova line
// landed inside one millisecond of process start with `delay_time id=-1`, while
// the same descriptor read minutes later held 120839.
//
// One load from a fixed global address, and only until it succeeds, so the cost
// disappears after the first few seconds.
void EnsureDelayTimeNameId() {
    if (g_delay_time_name_id.load(std::memory_order_relaxed) > 0) {
        return;
    }
    const int32_t id = ReadDelayTimeNameId();
    if (id > 0) {
        g_delay_time_name_id.store(id, std::memory_order_relaxed);
        LOGI("No cooldown: delay_time interned as id %d", id);
    }
}

// ---------------------------------------------------------------------------
// F. Auto-Win state machine
// ---------------------------------------------------------------------------

// States: WAITING(0), ARMED(1), INACTIVE(2), FAILED(3), FIRED(4), HOLDING(5)
int g_autowin_state = 0;  // WAITING
bool g_autowin_spent = false;
bool g_autowin_failed = false;
int64_t g_autowin_armed_at_nanos = 0;
int g_autowin_threshold = -1;  // -1 = not yet known
int g_autowin_attempts = 0;

// How long to hold the shot after a match is detected.
//
// A legal-looking result submitted 1.2 seconds into a match is refused with
// INGAME/COMMON/NO_END. What proves the check is server-side elapsed time and not
// the payload is the popup's own Retry button: it re-sends a byte-identical body,
// fails immediately, and succeeds five to ten seconds later. So the fix is to
// send the win later rather than to send different numbers.
constexpr int64_t kHoldMillis = 4000;

// How many polls to spend trying to read the threshold. The read is immediate
// here rather than a posted request, so this is only a budget for a match whose
// data has not finished loading — `gameState.maxScore` is -1.0 until it does.
constexpr int kAskAttempts = 5;
constexpr int64_t kNanosPerMilli = 1000000;

// Match detection using the frame counter
uint32_t g_last_heartbeat = 0;
bool g_have_heartbeat = false;
int g_idle_readings = 0;
int g_active_readings = 0;
bool g_in_match = false;

// How many identical readings mean the match is over. One is not enough: a
// dropped frame or a poll landing inside the same frame as the last one would
// read as unchanged.
constexpr int kMatchIdleReadings = 2;

// How many advancing readings mean a match is really under way. The score
// buttons appear on the first one, but Auto Win waits: the frame counter starts
// moving as soon as `obj_game_system` draws, which is slightly before
// `game_setting_data.available_add_score` is set — and that flag gates the entire
// score path, so a request arriving too early is dropped without a trace.
constexpr int kMatchActiveReadings = 2;

// How often the frame counter is sampled.
//
// Deliberately not every frame. The two-reading thresholds above, and the hold
// that was calibrated against them, are stated in readings; sampling at 60 Hz
// would turn "two consecutive readings, ~1.2s apart" into "two frames, ~33ms
// apart" and make a single dropped frame look like the end of a match.
constexpr int64_t kMatchPollMillis = 600;
int64_t g_last_poll_nanos = 0;

void RearmAutoWin() {
    g_autowin_spent = false;
    g_autowin_failed = false;
    g_autowin_armed_at_nanos = 0;
    g_autowin_threshold = -1;
    g_autowin_attempts = 0;
}

void ResetMatchState() {
    g_have_heartbeat = false;
    g_last_heartbeat = 0;
    g_idle_readings = 0;
    g_active_readings = 0;
    g_in_match = false;
}

// Whether a score script can be called at all: the hook has handed us a real
// CInstance*, and at least one of the two scripts resolved in this build.
bool ScoreGateReady() {
    return g_draw64_self.load(std::memory_order_relaxed) != nullptr &&
           (g_add_team_score != nullptr || g_add_enemy_score != nullptr);
}

// Asks the game for its own win threshold by calling
// `CalculateMaxScoreForDeuce`, and returns false when the answer is not usable.
//
// Externally this was a posted request whose answer landed a frame later, because
// a GML script could not be called from another process. Here the call is direct
// and the answer is in the result slot when it returns.
bool ReadMaxScore(int* out_threshold) {
    void* self = g_draw64_self.load(std::memory_order_relaxed);
    if (g_calc_max_score == nullptr || self == nullptr) {
        return false;
    }
    YYRValue result{};
    result.kind = kRValueKindUndefined;
    g_calc_max_score(self, self, &result, 0, nullptr);
    if (result.kind != kRValueKindReal) {
        return false;
    }
    const double value = result.real;
    if (!(value > -1.0e9 && value < 1.0e9)) {
        // Also rejects NaN, which fails every comparison.
        return false;
    }
    // Truncated, not rounded: the engine stores an integral score as a double,
    // and rounding 24.9 up to 25 would invent a threshold the game does not use.
    const int threshold = static_cast<int>(value);
    if (threshold < kMaxScoreLowest || threshold > kMaxScoreHighest) {
        return false;
    }
    *out_threshold = threshold;
    return true;
}

// Fires if this match has not been won yet and the hold has expired.
//
// `in_match` is the caller's judgement, taken from the frame counter. Three
// phases across consecutive polls: start the hold and read the win threshold,
// retry the read while it is not available, then — once the hold expires — score
// exactly that many points. Every phase is idempotent, and the shot is marked
// spent before it is taken.
int SyncAutoWin(bool enabled, bool in_match, bool gate_ready) {
    if (!enabled) {
        // Turning the switch off clears the shot, so switching it back on during
        // the same match fires again. The hold restarts too, which is the honest
        // behaviour: a user who toggles mid-match has no way to know how much of
        // the hold was left.
        RearmAutoWin();
        return kStatusInactive;
    }
    if (!gate_ready || !in_match) {
        return kStatusWaiting;
    }
    if (g_autowin_spent) {
        return g_autowin_failed ? kStatusFailed : kStatusFired;
    }
    if (g_autowin_armed_at_nanos == 0) {
        // First poll of this match: start the clock. The threshold is read on the
        // next poll rather than now, because the match data it comes from is
        // still loading at this point and would only be rejected.
        g_autowin_armed_at_nanos = NowNanos();
        return kStatusHolding;
    }
    if (g_autowin_threshold < 0) {
        int reported = 0;
        if (!ReadMaxScore(&reported)) {
            g_autowin_attempts += 1;
            if (g_autowin_attempts >= kAskAttempts) {
                // Out of budget. Spent, so the menu stops trying and says so.
                g_autowin_spent = true;
                g_autowin_failed = true;
                return kStatusFailed;
            }
            return kStatusHolding;
        }
        g_autowin_threshold = reported;
    }
    if (NowNanos() - g_autowin_armed_at_nanos < kHoldMillis * kNanosPerMilli) {
        // Holding. The score is ready; the server is not.
        return kStatusHolding;
    }
    // Marked spent before the shot is taken. A call that failed halfway may still
    // have moved the score, and retrying every poll would stack points onto a
    // match that is already ending.
    g_autowin_spent = true;
    g_autowin_failed = !FireScore(kSlotTeam, g_autowin_threshold);
    return g_autowin_failed ? kStatusFailed : kStatusFired;
}

void DriveAutoWin(bool gate_ready, bool in_match) {
    if (!in_match) {
        // Between matches: whatever was remembered describes a match that no
        // longer exists, including the hold and the threshold.
        RearmAutoWin();
    }
    g_autowin_state = SyncAutoWin(IsAutoWinEnabled(), in_match, gate_ready);
    UpdateAutoWinStatus(g_autowin_state);
}

// Ported from OverlayService.pollMatchState. The heartbeat is read from the
// Draw_64 hook's own counter instead of a gate page, and the score switch no
// longer gates it: externally the counter was bumped by the score gate's stub, so
// it did not exist with the switch off. The hook here is always installed, so
// match detection — and Auto Win with it — works independently of that switch.
void PollMatchState() {
    const bool gate_ready = ScoreGateReady();
    if (!g_draw64_hooked || !gate_ready) {
        // Nothing to score through, so nothing to detect. Reset rather than
        // remember: a stale reading would make the first real poll look idle.
        ResetMatchState();
        DriveAutoWin(false, false);
        return;
    }

    const uint32_t beat = g_frame_counter.load(std::memory_order_relaxed);
    if (!g_have_heartbeat) {
        // First reading. A single value proves nothing — a hook installed outside
        // a match reads a counter that is simply not moving — so this only
        // establishes the baseline the next reading compares against.
        g_last_heartbeat = beat;
        g_have_heartbeat = true;
        g_idle_readings = 0;
        g_active_readings = 0;
        g_in_match = false;
        DriveAutoWin(true, false);
        return;
    }

    if (beat != g_last_heartbeat) {
        g_last_heartbeat = beat;
        g_idle_readings = 0;
        if (g_active_readings < kMatchActiveReadings) {
            g_active_readings += 1;
        }
        g_in_match = g_active_readings >= kMatchActiveReadings;
        DriveAutoWin(true, g_in_match);
        return;
    }

    // Unchanged. Only call the match over once it has been unchanged long enough
    // that a stutter cannot explain it — rearming on the first unchanged reading
    // would let a hiccup mid-match spend a second shot on a match already won.
    if (g_idle_readings < kMatchIdleReadings) {
        g_idle_readings += 1;
    }
    if (g_idle_readings >= kMatchIdleReadings) {
        g_active_readings = 0;
    }
    g_in_match = g_idle_readings < kMatchIdleReadings &&
                 g_active_readings >= kMatchActiveReadings;
    DriveAutoWin(true, g_in_match);
}

int ScoreCallStatus() {
    if (!IsScoreButtonsEnabled()) {
        return kStatusInactive;
    }
    if (g_add_team_score == nullptr && g_add_enemy_score == nullptr) {
        // Both scripts missing means a game update renamed them: there is nothing
        // to call, and that is a failure rather than a wait.
        return kStatusFailed;
    }
    if (!g_draw64_hooked) {
        return kStatusFailed;
    }
    return g_draw64_self.load(std::memory_order_relaxed) != nullptr
               ? kStatusArmed
               : kStatusWaiting;
}

int SkillCooldownStatus(bool enabled) {
    if (!enabled) {
        return kStatusInactive;
    }
    if (g_variable_set_value_direct == nullptr) {
        // No setter means a game update renamed it: nothing to hook, ever.
        return kStatusFailed;
    }
    if (!g_cooldown_hooked) {
        // The hook is in place from the first frame; the id is what arrives late.
        // While it is still unknown this is a wait, not a failure — the engine has
        // simply not interned the name yet.
        return g_delay_time_name_id.load(std::memory_order_relaxed) > 0
                   ? kStatusFailed
                   : kStatusWaiting;
    }
    return kStatusArmed;
}

int BlockAntiCheatStatus(bool enabled) {
    if (!enabled) {
        return kStatusInactive;
    }
    if (g_anticheat_patched_count > 0) {
        // ARMED whenever *any* patch lands: a game update that renames one script
        // must not disable the protection the others still give. The count is
        // published separately so a partial block is visible rather than hidden
        // behind the word.
        return kStatusArmed;
    }
    return g_anticheat_attempted ? kStatusFailed : kStatusWaiting;
}

}  // namespace

// ---------------------------------------------------------------------------
// E. Score injection
// ---------------------------------------------------------------------------

// The amount is a real argument, not a repetition count: the script does
// `global.team_score += argument0`, so one call adds whatever is asked for. That
// is what lets Auto Win clear the win threshold in a single call — and
// `ResetInGameDataHash()` runs inside that same call, so a large amount leaves the
// engine's in-match integrity hash exactly as consistent as one point would.
bool FireScore(int slot, int points) {
    if (slot != kSlotTeam && slot != kSlotEnemy) {
        return false;
    }
    if (points <= 0) {
        return false;
    }
    void* self = g_draw64_self.load(std::memory_order_relaxed);
    if (!self) return false;

    GmlScriptFn fn = (slot == kSlotTeam) ? g_add_team_score : g_add_enemy_score;
    if (!fn) return false;

    // Set up argv: one RValue with the point count as a double
    YYRValue arg{};
    arg.real = static_cast<double>(points);
    arg.kind = kRValueKindReal;

    YYRValue result{};
    result.kind = kRValueKindUndefined;

    YYRValue* argv_ptrs[1] = { &arg };

    // Call the GML script directly — we're on the game thread (eglSwapBuffers → Draw_64)
    fn(self, self, &result, 1, reinterpret_cast<void**>(argv_ptrs));
    return true;
}

void InitFeatures() {
    // Draw_64 first: it is the only source of the CInstance* every score call
    // needs and of the counter that decides whether a match is running, so a
    // failure here takes the score features and Auto Win with it.
    if (g_draw64_addr != nullptr && !swift_guard::ShouldSkipDobbyHook(g_draw64_addr)) {
        const int result = DobbyHook(
            g_draw64_addr, reinterpret_cast<void*>(HookedDraw64),
            reinterpret_cast<void**>(&g_orig_draw64));
        if (result == 0 && g_orig_draw64 != nullptr) {
            g_draw64_hooked = true;
            LOGI("Draw_64 hooked at %p (trampoline %p)", g_draw64_addr,
                 reinterpret_cast<void*>(g_orig_draw64));
        } else {
            LOGE("DobbyHook(Draw_64) failed with %d", result);
        }
    }

    // The cooldown filter is installed unconditionally, without waiting for the
    // name id.
    //
    // The id cannot be read here. This library's constructor runs from
    // RunnerJNILib's static initialiser, i.e. the game's own
    // System.loadLibrary("yoyo"), which is long before the runner has parsed
    // game.win and interned any variable name — so the old code read -1 every
    // single time and reported "could not read the variable id" permanently.
    //
    // Hooking early is harmless: the filter compares against an id of -1 and
    // rewrites nothing until EnsureDelayTimeNameId() picks the real value up from
    // the descriptor, which TickFeatures polls for once per frame.
    if (g_variable_set_value_direct != nullptr && !swift_guard::ShouldSkipDobbyHook(g_variable_set_value_direct)) {
        const int result = DobbyHook(
            g_variable_set_value_direct,
            reinterpret_cast<void*>(HookedSetValueDirect),
            reinterpret_cast<void**>(&g_orig_set_value_direct));
        if (result == 0 && g_orig_set_value_direct != nullptr) {
            g_cooldown_hooked = true;
            LOGI("Variable_SetValue_Direct hooked — waiting for delay_time id");
        } else {
            LOGE("DobbyHook(Variable_SetValue_Direct) failed with %d", result);
        }
    } else {
        LOGW("No cooldown filter: Variable_SetValue_Direct unavailable or skipped on translator");
    }

    // Worth one attempt in case a later loading mechanism gets us here after the
    // runner is already up; TickFeatures keeps trying if it fails.
    EnsureDelayTimeNameId();

    // Editing a match makes the game's own integrity checks disagree with its
    // stored hashes, so the block has to be on before any other feature is used.
    // Externally the menu armed it on open; here the menu is always present, so
    // it is armed at init and stays a switch the user can turn back off.
    ArmBlockAntiCheat();

    // Injected into the runner means the runner is loaded, by construction. The
    // library badge is published by the init thread instead, from whether
    // ResolveGameSymbols() actually found it.
    UpdateBlockAntiCheatCoverage(0, kAntiCheatTargetCount);
    LOGI("Features initialised: draw64=%d, cooldown=%d", g_draw64_hooked ? 1 : 0,
         g_cooldown_hooked ? 1 : 0);
}

void TickFeatures() {
    // The id is interned by the runner long after this library loads, so it is
    // polled rather than read once. Returns immediately once found.
    EnsureDelayTimeNameId();

    // The filter runs on whichever thread assigns a variable, so its switch is
    // mirrored into an atomic the hook can read without reaching into another
    // translation unit on a path taken by every struct assignment in the game.
    const bool cooldown_enabled = IsSkillNoCooldownEnabled();
    g_cooldown_enabled.store(cooldown_enabled, std::memory_order_relaxed);
    UpdateSkillCooldownStatus(SkillCooldownStatus(cooldown_enabled));

    // Anti-cheat converges on the switch: patched on the first frame it is on,
    // restored the moment it goes off.
    const bool block_enabled = IsBlockAntiCheatEnabled();
    if (block_enabled) {
        if (!g_anticheat_attempted) {
            PatchAntiCheat();
        }
    } else if (g_anticheat_patched_count > 0 || g_anticheat_attempted) {
        RestoreAntiCheat();
    }
    UpdateBlockAntiCheatStatus(BlockAntiCheatStatus(block_enabled));
    UpdateBlockAntiCheatCoverage(g_anticheat_patched_count, kAntiCheatTargetCount);

    UpdateScoreCallStatus(ScoreCallStatus());

    // Match detection and Auto Win are sampled on an interval, not per frame: see
    // kMatchPollMillis.
    const int64_t now = NowNanos();
    if (g_last_poll_nanos == 0 ||
        now - g_last_poll_nanos >= kMatchPollMillis * kNanosPerMilli) {
        g_last_poll_nanos = now;
        PollMatchState();
    }
}

bool IsMatchActive() {
    return g_in_match;
}

void CleanupFeatures() {
    RestoreAntiCheat();

    if (g_cooldown_hooked && g_variable_set_value_direct != nullptr) {
        DobbyDestroy(g_variable_set_value_direct);
        g_cooldown_hooked = false;
        g_orig_set_value_direct = nullptr;
    }
    if (g_draw64_hooked && g_draw64_addr != nullptr) {
        DobbyDestroy(g_draw64_addr);
        g_draw64_hooked = false;
        g_orig_draw64 = nullptr;
    }
    // The instance belonged to a match room that this process may already have
    // unloaded, so it must not outlive the hook that supplied it.
    g_draw64_self.store(nullptr, std::memory_order_relaxed);

    ResetMatchState();
    RearmAutoWin();
    UpdateScoreCallStatus(kStatusWaiting);
    UpdateAutoWinStatus(kStatusWaiting);
    UpdateSkillCooldownStatus(kStatusWaiting);
    UpdateBlockAntiCheatStatus(kStatusWaiting);
    UpdateBlockAntiCheatCoverage(0, kAntiCheatTargetCount);
    LOGI("Features cleaned up");
}
