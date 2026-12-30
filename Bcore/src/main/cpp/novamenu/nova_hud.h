#pragma once

// In-game HUD elements that live outside the menu panel: the floating toggle
// that shows/hides the menu, and the TEAM/ENEMY score buttons.
//
// In the external build these were two separate Android overlay windows
// (FloatingToggleView, ScoreButtonsView) precisely because they had to outlive
// the menu being dismissed — the buttons are pressed during a rally. Internally
// they are drawn as borderless ImGui windows in the same frame as the menu, and
// the same requirement holds: they render whether or not the menu is visible.

// Draw the floating toggle and, when enabled and a match is running, the score
// buttons. Call once per frame from inside NewFrame()/Render().
void RenderNovaHud();

// Reset in-flight drag state without moving placed controls (used on Activity pause/resume).
void ClearNovaHudGestures();

// Put both controls back where they started.
//
// They are draggable, and a drag can leave one over something the game needs or
// hard against an edge. Driven from the menu's Settings tab, on the render
// thread, which is the only thread that touches these positions.
void ResetNovaHudPositions();
