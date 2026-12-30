// Floating toggle + TEAM/ENEMY score buttons.
//
// These are drawn as separate borderless ImGui windows rather than as a page in
// the menu, for the same reason they were separate overlay windows in the
// external build: the score buttons are pressed *during* a rally, so they have
// to stay on screen while the menu is dismissed.
//
// Both are draggable, because a fixed position eventually sits on top of
// something the player needs to touch. That makes press-versus-drag the one
// piece of real logic here — a gesture that moved past the slop must not also
// award a point when the finger comes up.

#include "nova_hud.h"

#include "nova_features.h"
#include "nova_touch.h"

#include <algorithm>
#include <cmath>

#include "imgui/imgui.h"

// From imgui_overlay.cpp.
bool IsNovaMenuVisible();
void SetNovaMenuVisible(bool visible);
bool IsScoreButtonsEnabled();

namespace {

// Design sizes, scaled mildly against display size so the button stays easy to
// tap on high-DPI phones without growing too large on 720p screens.
constexpr float kBaseToggleSize = 56.0F;
constexpr float kBaseScoreWidth = 190.0F;
constexpr float kBaseScoreHeight = 62.0F;

// A gesture that travels further than this is a drag, not a press.
constexpr float kTouchSlop = 12.0F;

float HudScale(const ImVec2& display) {
    return std::clamp(std::min(display.x, display.y) / 720.0F, 1.0F, 1.85F);
}

// Palette lifted from the two views so the internal build looks identical.
constexpr ImU32 kToggleRest = IM_COL32(104, 84, 244, 235);
constexpr ImU32 kTogglePressed = IM_COL32(86, 69, 220, 245);
constexpr ImU32 kToggleDragging = IM_COL32(76, 61, 200, 245);
constexpr ImU32 kTeamRest = IM_COL32(64, 176, 158, 235);
constexpr ImU32 kTeamPressed = IM_COL32(48, 132, 118, 245);
constexpr ImU32 kEnemyRest = IM_COL32(186, 70, 88, 235);
constexpr ImU32 kEnemyPressed = IM_COL32(140, 52, 66, 245);
constexpr ImU32 kLabel = IM_COL32(255, 255, 255, 235);

// One point per press, matching the external build: the score buttons are a
// manual nudge, and Auto Win is the feature that jumps to the threshold.
constexpr int kPointsPerPress = 1;

constexpr int kSlotTeam = 1;
constexpr int kSlotEnemy = 2;

// Positions are kept in absolute screen coordinates and clamped to the surface
// every frame, so a rotation cannot leave a control off screen.
bool g_placed = false;
ImVec2 g_toggle_pos{};
ImVec2 g_score_pos{};

// Drag state. Tracked by hand rather than through ImGui's window dragging
// because a press has to be distinguishable from a drag, and ImGui would treat
// both as a click on the button underneath.
bool g_toggle_dragging = false;
bool g_toggle_moved = false;
ImVec2 g_toggle_grab{};

bool g_score_dragging = false;
bool g_score_moved = false;
ImVec2 g_score_grab{};
int g_score_pressed_half = -1;

void PlaceDefaults(const ImVec2& display) {
    const float hs = HudScale(display);
    const float toggle_size = kBaseToggleSize * hs;
    const float score_width = kBaseScoreWidth * hs;
    const float margin = 24.0F * hs;
    // Toggle near the right edge, vertically centred; score strip just below it.
    // Both are inset far enough to stay clear of gesture-navigation areas.
    g_toggle_pos = ImVec2(std::max(0.0F, display.x - toggle_size - margin),
                          std::max(0.0F, display.y * 0.5F - toggle_size * 0.5F));
    g_score_pos = ImVec2(std::max(0.0F, display.x - score_width - margin),
                         std::max(0.0F, display.y * 0.5F + toggle_size));
    g_placed = true;
}

ImVec2 Clamp(const ImVec2& pos, float w, float h, const ImVec2& display) {
    return ImVec2(std::min(std::max(pos.x, 0.0F), std::max(0.0F, display.x - w)),
                  std::min(std::max(pos.y, 0.0F), std::max(0.0F, display.y - h)));
}

// Centres `text` in the rect and draws it at `scale`, which the caller sets
// because the embedded atlas is rasterised at 64px.
void CenteredText(ImDrawList* draw, const ImVec2& tl, const ImVec2& br,
                  const char* text, float scale, ImU32 color) {
    ImFont* font = ImGui::GetFont();
    const float size = font->FontSize * scale;
    const ImVec2 extent = font->CalcTextSizeA(size, FLT_MAX, 0.0F, text);
    const ImVec2 at((tl.x + br.x - extent.x) * 0.5F,
                    (tl.y + br.y - extent.y) * 0.5F);
    draw->AddText(font, size, at, color, text);
}

// Shared press/drag handling for one rectangle.
//
// Returns true on release when the gesture never exceeded the slop — i.e. a real
// press. `pos` is updated in place while dragging.
bool HandleDragOrPress(const char* id, ImVec2& pos, float w, float h,
                       const ImVec2& display, bool& dragging, bool& moved,
                       ImVec2& grab, bool* hovered_out) {
    ImGuiIO& io = ImGui::GetIO();
    const ImVec2 mouse = io.MousePos;
    const bool inside = mouse.x >= pos.x && mouse.x <= pos.x + w &&
                        mouse.y >= pos.y && mouse.y <= pos.y + h;
    if (hovered_out != nullptr) {
        *hovered_out = inside && ImGui::IsMouseDown(ImGuiMouseButton_Left);
    }

    if (!dragging && inside && ImGui::IsMouseClicked(ImGuiMouseButton_Left)) {
        dragging = true;
        moved = false;
        grab = ImVec2(mouse.x - pos.x, mouse.y - pos.y);
        return false;
    }

    if (!dragging) {
        return false;
    }

    if (ImGui::IsMouseDown(ImGuiMouseButton_Left)) {
        const ImVec2 wanted(mouse.x - grab.x, mouse.y - grab.y);
        if (std::fabs(wanted.x - pos.x) > kTouchSlop ||
            std::fabs(wanted.y - pos.y) > kTouchSlop) {
            moved = true;
        }
        if (moved) {
            pos = Clamp(wanted, w, h, display);
        }
        return false;
    }

    // Released.
    dragging = false;
    const bool was_press = !moved;
    moved = false;
    (void)id;
    return was_press;
}

void DrawToggle(const ImVec2& display) {
    ImDrawList* draw = ImGui::GetForegroundDrawList();
    const float hs = HudScale(display);
    const float toggle_size = kBaseToggleSize * hs;

    bool held = false;
    const bool pressed =
        HandleDragOrPress("toggle", g_toggle_pos, toggle_size, toggle_size,
                          display, g_toggle_dragging, g_toggle_moved,
                          g_toggle_grab, &held);
    if (pressed) {
        SetNovaMenuVisible(!IsNovaMenuVisible());
    }

    g_toggle_pos = Clamp(g_toggle_pos, toggle_size, toggle_size, display);
    const ImVec2 tl = g_toggle_pos;
    const ImVec2 br(tl.x + toggle_size, tl.y + toggle_size);

    // Published for the touch hook so a press here is withheld from the game.
    // Slightly grown: the visual is a circle, but a finger landing just off it
    // should still hit the button rather than swing the racket.
    const float touch_pad = 8.0F * hs;
    NovaPublishHitRect(kNovaHitToggle, tl.x - touch_pad, tl.y - touch_pad,
                       br.x + touch_pad, br.y + touch_pad);

    const ImU32 fill = g_toggle_moved  ? kToggleDragging
                       : held          ? kTogglePressed
                                       : kToggleRest;

    draw->AddCircleFilled(ImVec2((tl.x + br.x) * 0.5F, (tl.y + br.y) * 0.5F),
                          toggle_size * 0.5F, fill, 32);
    CenteredText(draw, tl, br, "S", 0.42F * hs, kLabel);
}

void DrawScoreButtons(const ImVec2& display) {
    ImDrawList* draw = ImGui::GetForegroundDrawList();
    const float hs = HudScale(display);
    const float score_width = kBaseScoreWidth * hs;
    const float score_height = kBaseScoreHeight * hs;

    bool held = false;
    const bool pressed =
        HandleDragOrPress("score", g_score_pos, score_width, score_height,
                          display, g_score_dragging, g_score_moved,
                          g_score_grab, &held);

    g_score_pos = Clamp(g_score_pos, score_width, score_height, display);

    // The whole strip, both halves, published as one rectangle for the touch
    // hook: a press anywhere in it belongs to Nova, and which half decides only
    // the slot scored into.
    NovaPublishHitRect(kNovaHitScore, g_score_pos.x, g_score_pos.y,
                       g_score_pos.x + score_width,
                       g_score_pos.y + score_height);

    const float gap = 6.0F * hs;
    const float inset = 3.0F * hs;
    const float half = (score_width - gap) * 0.5F;

    // Which half the gesture is in, for the pressed tint and for the slot the
    // release scores into.
    if (g_score_dragging || pressed) {
        const float local_x = ImGui::GetIO().MousePos.x - g_score_pos.x;
        g_score_pressed_half = local_x < half ? 0 : 1;
    } else if (!ImGui::IsMouseDown(ImGuiMouseButton_Left)) {
        g_score_pressed_half = -1;
    }

    if (pressed && g_score_pressed_half >= 0) {
        FireScore(g_score_pressed_half == 0 ? kSlotTeam : kSlotEnemy,
                  kPointsPerPress);
    }

    for (int i = 0; i < 2; ++i) {
        const float x = g_score_pos.x + (i == 0 ? 0.0F : half + gap);
        const ImVec2 tl(x + inset, g_score_pos.y + inset);
        const ImVec2 br(x + half - inset,
                        g_score_pos.y + score_height - inset);
        const bool this_half_held = held && g_score_pressed_half == i;
        const ImU32 fill = i == 0 ? (this_half_held ? kTeamPressed : kTeamRest)
                                  : (this_half_held ? kEnemyPressed : kEnemyRest);
        draw->AddRectFilled(tl, br, fill, 14.0F * hs);
        CenteredText(draw, tl, br, i == 0 ? "TEAM" : "ENEMY", 0.24F * hs, kLabel);
    }
}

}  // namespace

void RenderNovaHud() {
    ImGuiIO& io = ImGui::GetIO();
    const ImVec2 display = io.DisplaySize;
    if (display.x <= 0.0F || display.y <= 0.0F) {
        return;
    }
    if (!g_placed) {
        PlaceDefaults(display);
    }
    DrawToggle(display);

    // Only while a match is on screen and the switch is on: outside a match the
    // engine drops the score call, so a visible button would do nothing.
    if (IsScoreButtonsEnabled() && IsMatchActive()) {
        DrawScoreButtons(display);
    } else {
        g_score_dragging = false;
        g_score_moved = false;
        g_score_pressed_half = -1;
        // Withdrawn, or the game would keep losing touches to a strip that is no
        // longer drawn.
        NovaClearHitRect(kNovaHitScore);
    }
}

void ClearNovaHudGestures() {
    g_toggle_dragging = false;
    g_toggle_moved = false;
    g_score_dragging = false;
    g_score_moved = false;
    g_score_pressed_half = -1;
}

void ResetNovaHudPositions() {
    const ImVec2 display = ImGui::GetIO().DisplaySize;
    if (display.x <= 0.0F || display.y <= 0.0F) {
        // No surface measured yet, so there is nothing to place against.
        // PlaceDefaults runs on the next frame that has one.
        g_placed = false;
        return;
    }
    PlaceDefaults(display);
    // An in-flight drag has to be abandoned with the positions it was moving:
    // leaving it live would snap the control straight back to the finger on the
    // next frame, which looks exactly like the reset not working.
    ClearNovaHudGestures();
}
