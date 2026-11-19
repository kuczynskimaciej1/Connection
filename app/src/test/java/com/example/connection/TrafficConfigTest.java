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

    // 2026-11-08: sonda wysyłania (preset field_fl)
    @Test
    public void fieldFlPresetAddsUploadOnlyWithUrl() {
        TrafficGenerator.Config c = TrafficGenerator.Config.fieldFl();
        assertTrue(c.uploadEnabled && c.anyEnabled());
        double base = TrafficGenerator.Config.keepConnected5g().worstCaseMbPerHour();
        assertEquals(base, c.worstCaseMbPerHour(), 1e-9);   // bez adresu sondy brak ruchu UL
        c.uploadUrl = "https://example.invalid/fml/probe";
        double extra = c.worstCaseMbPerHour() - base;       // 120 sond/h × średnio 2 114 219 B
        assertEquals(120 * (51200 + 1048576 + 5242880) / 3.0 / 1e6, extra, 1e-6);
    }

    @Test
    public void uploadSizesParse() {
        TrafficGenerator.Config c = new TrafficGenerator.Config();
        c.uploadSizes = "1000, x,-5,2000";
        long[] s = c.sizes();
        assertEquals(2, s.length);
        assertEquals(1000L, s[0]);
        assertEquals(2000L, s[1]);
        // toJson() (org.json) nie działa w testach lokalnych – brak tokenu w zapisie sprawdzony w kodzie (grep)
    }
}
