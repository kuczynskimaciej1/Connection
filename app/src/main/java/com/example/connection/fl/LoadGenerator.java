package com.example.connection.fl;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sztuczne obciążenie: N wątków, każdy w okresie 100 ms liczy przez duty·100 ms i śpi przez resztę.
 * Licznik operacji pokazuje wykonaną pracę, więc spadek przy stałym wypełnieniu oznacza dławienie.
 */
public final class LoadGenerator {
    private static final long PERIOD_NS = 100_000_000L;
    private static final int BLOCK = 4096;
    public final AtomicLong ops = new AtomicLong();
    private final List<Thread> threads = new ArrayList<>();
    private volatile boolean run;
    public volatile double sink;

    public void start(int n, double duty) {
        stop();
        run = true;
        for (int t = 0; t < n; t++) {
            Thread th = new Thread(() -> loop(duty), "load-" + t);
            th.setDaemon(true);
            th.start();
            threads.add(th);
        }
    }

    public void stop() {
        run = false;
        for (Thread t : threads) {
            try {
                t.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        threads.clear();
    }

    private void loop(double duty) {
        double[] a = new double[BLOCK], b = new double[BLOCK];
        for (int i = 0; i < BLOCK; i++) {
            a[i] = 1 + i * 1e-3;
            b[i] = 1 - i * 1e-4;
        }
        long busy = (long) (PERIOD_NS * duty);
        while (run) {
            long start = System.nanoTime();
            double s = 0;
            long done = 0;
            while (run && System.nanoTime() - start < busy) {
                for (int i = 0; i < BLOCK; i++) {
                    a[i] = a[i] * 0.999999 + b[i] * 1e-6;
                    s += a[i] * b[i];
                }
                done++;
            }
            ops.addAndGet(done);
            sink = s;
            long rest = PERIOD_NS - (System.nanoTime() - start);
            if (duty < 1.0 && rest > 0) {
                try {
                    Thread.sleep(rest / 1_000_000L, (int) (rest % 1_000_000L));
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }
}
