#pragma once

// Game features, ported from the external Kotlin back-end into the injected
// library. Everything here runs inside the game process on the game's own
// render thread, which is why the score scripts can be called as ordinary
// function pointers rather than through a request slot poked over a root pipe.

// Initialize all game feature hooks. Call after ResolveGameSymbols().
// This hooks Draw_64, patches anti-cheat, and hooks Variable_SetValue_Direct.
void InitFeatures();

// Called each frame from the EGL hook to drive the auto-win state machine
// and update feature status for the menu.
void TickFeatures();

// Clean up hooks and restore patches.
void CleanupFeatures();

// Scores `points` for one side by calling the game's own score script:
// slot 1 = team, slot 2 = enemy.
//
// Exposed so the on-screen score buttons can fire a point from the render
// thread. Returns false when there is nothing to call — no match running, the
// switch is off, or the script did not resolve in this build — so a press that
// did nothing is never reported as scored.
bool FireScore(int slot, int points);

// True while `Draw_64` is advancing, i.e. a match is on screen. The score
// buttons use this to decide whether to appear: pressing them outside a match
// does nothing, because `available_add_score` is false and the engine drops the
// call, so a button that looked live would be lying.
bool IsMatchActive();
