package top.niunaijun.blackbox.core.system;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class BProcessManagerSlotTest {
    @Test
    public void trackedLiveSlotIsNotReusedWhenRunningProcessesOmitsIt() {
        Set<Integer> running = new HashSet<>(Arrays.asList(1, 2));
        assertEquals(3, BProcessManagerService.selectFreeBPid(running, Collections.singletonList(0), 50));
    }

    @Test
    public void picksLowestUnusedSlotAcrossRunningAndTracked() {
        Set<Integer> running = new HashSet<>(Arrays.asList(0, 2));
        assertEquals(1, BProcessManagerService.selectFreeBPid(running, Collections.singletonList(3), 50));
    }

    @Test
    public void returnsMinusOneWhenAllSlotsAreOccupied() {
        Set<Integer> running = new HashSet<>(Arrays.asList(0, 1));
        assertEquals(-1, BProcessManagerService.selectFreeBPid(running, Collections.singletonList(2), 3));
    }
}
