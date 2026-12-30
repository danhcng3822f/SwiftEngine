#pragma once

// Touch input & hit-rectangle arbitration for Nova Menu inside BlackBox.
//
// Two cooperative paths share one lock-free hit-rect table and one event queue:
//   1. Java Window.Callback (NovaOverlayManager) calls NovaOnTouchEvent() for
//      every MotionEvent in any sandboxed Activity, so the menu responds in ALL
//      apps and games regardless of engine.
//   2. Native Dobby hook on libyoyo.so RunnerJNILib_TouchEvent (optional) backs
//      up GameMaker native input if an event ever bypasses Window.Callback.

bool InstallTouchHook();

enum NovaHitSlot {
    kNovaHitMenu = 0,    // the menu panel, while it is open
    kNovaHitToggle = 1,  // the floating "N" button
    kNovaHitScore = 2,   // the TEAM/ENEMY strip, while it is shown
    kNovaHitSlotCount = 3,
};

// Publish or withdraw a rectangle. Coordinates are in surface pixels.
void NovaPublishHitRect(NovaHitSlot slot, float x0, float y0, float x1,
                        float y1);
void NovaClearHitRect(NovaHitSlot slot);

// Fast lock-free hit test against active Nova rectangles.
bool NovaPointInHitRect(float x, float y);

// Routes a touch sample through Nova's hit/gesture ownership table.
// Returns true if this pointer belongs to Nova and should be withheld from the app.
bool NovaOnTouchEvent(int action, int pointer_id, float x, float y);
