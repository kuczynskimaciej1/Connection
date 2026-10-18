package com.example.connection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TrafficConfigTest {

    @Test
    public void keepConnectedPresetIsBoundedAndActive() {
        TrafficGenerator.Config c = TrafficGenerator.Config.keepConnected5g();
        assertTrue(c.latencyEnabled && c.downloadEnabled);
        assertTrue(c.latencyIntervalS <= 5);           // shorter than typical RRC inactivity timers
        assertTrue(c.downloadMaxBytes >= 5_000_000L);  // enough downlink data to trigger NR SCG addition
        double mbPerHour = c.worstCaseMbPerHour();
        assertTrue("worst case " + mbPerHour, mbPerHour > 400 && mbPerHour < 600);
        assertTrue(c.budgetBytes / 1e6 / mbPerHour > 5); // cap lasts > 5 h of driving
    }

    @Test
    public void offPresetGeneratesNothing() {
        TrafficGenerator.Config c = TrafficGenerator.Config.off();
        assertFalse(c.anyEnabled());
        assertEquals(0.0, c.worstCaseMbPerHour(), 0.0);
    }
}
