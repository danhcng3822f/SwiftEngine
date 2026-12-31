package top.niunaijun.blackbox.fake.service;

import android.content.Intent;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static top.niunaijun.blackbox.fake.service.GlActivityTransition.isCandidate;

public class GlActivityTransitionTest {
    private static final int FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION;

    @Test
    public void onlyNewTaskLaunchesWithinTheSameProcessMayWaitForGl() {
        assertTrue(isCandidate(-1, FLAGS, "game", "game", "game", "game"));
        assertFalse(isCandidate(0, FLAGS, "game", "game", "game", "game"));
        assertFalse(isCandidate(-1, Intent.FLAG_ACTIVITY_NO_ANIMATION, "game", "game", "game", "game"));
        assertFalse(isCandidate(-1, FLAGS, "game", "store", "shared", "shared"));
        assertFalse(isCandidate(-1, FLAGS, "game", "game", "game", "game:service"));
        assertFalse(isCandidate(-1, FLAGS, "game", "game", null, null));
    }

    @Test
    public void lateFrameAfterDeadlineCannotLaunchActivityTwice() {
        AtomicInteger launches = new AtomicInteger();
        Runnable pending = new GlActivityTransition.PendingLaunch(launches::incrementAndGet);
        assertEquals(0, launches.get());
        pending.run();
        assertEquals(1, launches.get());
        pending.run();
        assertEquals(1, launches.get());
    }
}
