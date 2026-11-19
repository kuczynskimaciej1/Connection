package com.example.connection.fl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Scenariusze serii 5.1 i 5.2 (dziennik 5.19). Czasy w sekundach. */
public final class Protocols {
    public static final class Step {
        public final String name;
        public final int threads, seconds, maxCooldown;
        public final double duty;

        public Step(String name, int threads, double duty, int seconds, int maxCooldown) {
            this.name = name;
            this.threads = threads;
            this.duty = duty;
            this.seconds = seconds;
            this.maxCooldown = maxCooldown;
        }
    }

    public static final int[] THREADS = {1, 2, 4, 8};
    public static final double[] DUTIES = {0.25, 0.50, 0.75, 1.00};

    /** 5.1: spoczynek w jednym trybie sieci; tryb ustawia użytkownik, a aplikacja zapisuje też stan odczytany. */
    public static List<Step> rest(String mode) {
        List<Step> s = new ArrayList<>();
        s.add(new Step("settle_" + mode, 0, 0, 120, 0));
        s.add(new Step("rest_" + mode, 0, 0, 600, 0));
        return s;
    }

    /** 5.5 (2026-11-08): długi spoczynek w jednym stanie (np. brak usługi – telefon szuka sieci), ustalenie 120 s. */
    public static List<Step> restLong(String mode, int seconds) {
        List<Step> s = new ArrayList<>();
        s.add(new Step("settle_" + mode, 0, 0, 120, 0));
        s.add(new Step("rest_" + mode, 0, 0, seconds, 0));
        return s;
    }

    /** 5.2: spoczynek, siatka wątki × wypełnienie w losowej kolejności (ziarno), spoczynek końcowy. */
    public static List<Step> load(long seed) {
        List<Step> cells = new ArrayList<>();
        for (int t : THREADS)
            for (double d : DUTIES)
                cells.add(new Step(String.format(java.util.Locale.ROOT, "load_t%d_d%02d", t, (int) (d * 100)), t, d, 180, 300));
        Collections.shuffle(cells, new Random(seed));
        List<Step> s = new ArrayList<>();
        s.add(new Step("rest_start", 0, 0, 300, 0));
        s.addAll(cells);
        s.add(new Step("rest_end", 0, 0, 300, 0));
        return s;
    }

    /** 5.2b: pełne obciążenie aż do dławienia, potem stygnięcie. */
    public static List<Step> throttle() {
        List<Step> s = new ArrayList<>();
        s.add(new Step("rest_start", 0, 0, 300, 0));
        s.add(new Step("throttle_t8_d100", 8, 1.0, 1800, 0));
        s.add(new Step("cool_down", 0, 0, 900, 0));
        return s;
    }

    private Protocols() {
    }
}
