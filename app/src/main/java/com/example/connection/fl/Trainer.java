package com.example.connection.fl;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Trening lokalny modelu KpiMLP z norm="none" (fmlsim/model.py): warstwy liniowe net.0, net.2, net.4 z ReLU.
 * SGD jak w PyTorch: d = g + wd·p + μ(p − p0), bufor = m·bufor + d, p = p − lr·bufor. Strata: średnia entropia krzyżowa.
 * Wierność wobec PyTorch sprawdza tools/phone_check_trainer.py. BatchNorm nie jest obsługiwany (główne wyniki są bez BN).
 */
public final class Trainer {
    private static final String[] LAYERS = {"net.0", "net.2", "net.4"};

    /** Jeden pełny trening. Zwraca model i metryki w tym samym formacie co polecenie. */
    public static Wire run(Wire task, ClientData d) throws Exception {
        int layers = LAYERS.length;
        float[][] w = new float[layers][], b = new float[layers][];
        int[] in = new int[layers], out = new int[layers];
        for (int l = 0; l < layers; l++) {
            int[] s = task.shape(LAYERS[l] + ".weight");
            if (s == null || task.array(LAYERS[l] + ".bias") == null)
                throw new IllegalArgumentException("oczekiwany model bez BN, brak warstwy " + LAYERS[l]);
            out[l] = s[0];
            in[l] = s[1];
            w[l] = task.array(LAYERS[l] + ".weight").clone();
            b[l] = task.array(LAYERS[l] + ".bias").clone();
        }
        if (in[0] != d.dim) throw new IllegalArgumentException("wymiar danych " + d.dim + " ≠ modelu " + in[0]);
        for (String n : task.names)
            if (!n.equals("net.0.weight") && !n.equals("net.0.bias") && !n.equals("net.2.weight") && !n.equals("net.2.bias")
                    && !n.equals("net.4.weight") && !n.equals("net.4.bias"))
                throw new IllegalArgumentException("nieobsługiwana tablica " + n);

        float lr = (float) task.num("lr", 0.02), mom = (float) task.num("momentum", 0.9);
        float wd = (float) task.num("weight_decay", 5e-4), mu = (float) task.num("proximal_mu", 0);
        int epochs = (int) task.num("local_epochs", 1), bs = (int) task.num("batch_size", 32);
        int threads = Math.max(1, (int) task.num("threads", 1));
        boolean sequential = "sequential".equals(task.meta.get("order"));
        Random rng = new Random((long) task.num("seed", 0) * 100_003L + (long) task.num("round", 0));

        float[][] w0 = copy(w), b0 = copy(b), vw = null, vb = null;
        ExecutorService pool = threads > 1 ? Executors.newFixedThreadPool(threads) : null;
        long t0 = System.nanoTime();
        long seen = 0;
        double lossSum = 0;
        int[] idx = new int[d.n];
        for (int i = 0; i < d.n; i++) idx[i] = i;
        try {
            for (int e = 0; e < epochs; e++) {
                if (!sequential) shuffle(idx, rng);
                for (int s = 0; s < d.n; s += bs) {
                    int m = Math.min(bs, d.n - s);
                    Grad g = grad(w, b, in, out, d, idx, s, m, threads, pool);
                    double batchLoss = g.loss / m;
                    if (mu > 0) batchLoss += 0.5 * mu * (dist2(w, w0) + dist2(b, b0));
                    for (int l = 0; l < layers; l++) {
                        finish(g.w[l], w[l], w0[l], wd, mu, m);
                        finish(g.b[l], b[l], b0[l], wd, mu, m);
                    }
                    if (vw == null) {
                        vw = g.w;
                        vb = g.b;
                    } else {
                        for (int l = 0; l < layers; l++) {
                            add(vw[l], g.w[l], mom);
                            add(vb[l], g.b[l], mom);
                        }
                    }
                    for (int l = 0; l < layers; l++) {
                        step(w[l], vw[l], lr);
                        step(b[l], vb[l], lr);
                    }
                    lossSum += batchLoss * m;
                    seen += m;
                }
            }
        } finally {
            if (pool != null) pool.shutdownNow();
        }
        Wire r = new Wire();
        r.meta.put("task", task.meta.getOrDefault("task", ""));
        r.meta.put("num-examples", Integer.toString(d.n));
        r.meta.put("samples-processed", Long.toString(seen));
        r.meta.put("train-loss", Double.toString(seen > 0 ? lossSum / seen : 0));
        r.meta.put("wall-s", Double.toString((System.nanoTime() - t0) / 1e9));
        r.meta.put("threads", Integer.toString(threads));
        for (int l = 0; l < layers; l++) {
            r.add(LAYERS[l] + ".weight", new int[]{out[l], in[l]}, w[l]);
            r.add(LAYERS[l] + ".bias", new int[]{out[l]}, b[l]);
        }
        return r;
    }

    private static final class Grad {
        final float[][] w, b;
        double loss;

        Grad(int[] in, int[] out) {
            w = new float[out.length][];
            b = new float[out.length][];
            for (int l = 0; l < out.length; l++) {
                w[l] = new float[out[l] * in[l]];
                b[l] = new float[out[l]];
            }
        }

        void merge(Grad o) {
            loss += o.loss;
            for (int l = 0; l < w.length; l++) {
                add(w[l], o.w[l], 1f);
                add(b[l], o.b[l], 1f);
            }
        }
    }

    private static Grad grad(float[][] w, float[][] b, int[] in, int[] out, ClientData d, int[] idx, int s, int m,
                             int threads, ExecutorService pool) throws Exception {
        Grad total = new Grad(in, out);
        if (pool == null || m < threads) {
            for (int i = 0; i < m; i++) sample(w, b, in, out, d, idx[s + i], total);
            return total;
        }
        List<Future<Grad>> fs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int a = s + m * t / threads, z = s + m * (t + 1) / threads;
            fs.add(pool.submit(() -> {
                Grad g = new Grad(in, out);
                for (int i = a; i < z; i++) sample(w, b, in, out, d, idx[i], g);
                return g;
            }));
        }
        for (Future<Grad> f : fs) total.merge(f.get());
        return total;
    }

    /** Przejście w przód i wstecz dla jednej próbki; gradient dodawany do `g` (bez dzielenia przez partię). */
    private static void sample(float[][] w, float[][] b, int[] in, int[] out, ClientData d, int i, Grad g) {
        int L = w.length;
        float[][] act = new float[L + 1][];
        act[0] = new float[d.dim];
        System.arraycopy(d.x, i * d.dim, act[0], 0, d.dim);
        for (int l = 0; l < L; l++) {
            float[] y = new float[out[l]];
            for (int o = 0; o < out[l]; o++) {
                float sum = b[l][o];
                int off = o * in[l];
                for (int k = 0; k < in[l]; k++) sum += w[l][off + k] * act[l][k];
                y[o] = l < L - 1 && sum < 0 ? 0 : sum; // ReLU poza ostatnią warstwą
            }
            act[l + 1] = y;
        }
        float[] z = act[L];
        float max = Float.NEGATIVE_INFINITY;
        for (float v : z) max = Math.max(max, v);
        double den = 0;
        for (float v : z) den += Math.exp(v - max);
        float[] e = new float[z.length];
        for (int o = 0; o < z.length; o++) e[o] = (float) (Math.exp(z[o] - max) / den);
        g.loss += -(z[d.y[i]] - max - Math.log(den));
        e[d.y[i]] -= 1f; // dL/dz = softmax − one-hot
        for (int l = L - 1; l >= 0; l--) {
            float[] prev = new float[in[l]];
            for (int o = 0; o < out[l]; o++) {
                float gy = e[o];
                if (gy == 0f) continue;
                if (l < L - 1 && act[l + 1][o] == 0f) continue; // nieaktywny ReLU: gradient 0 (konwencja PyTorch)
                g.b[l][o] += gy;
                int off = o * in[l];
                for (int k = 0; k < in[l]; k++) {
                    g.w[l][off + k] += gy * act[l][k];
                    prev[k] += gy * w[l][off + k];
                }
            }
            e = prev;
        }
    }

    private static void finish(float[] g, float[] p, float[] p0, float wd, float mu, int m) {
        for (int i = 0; i < g.length; i++) g[i] = g[i] / m + mu * (p[i] - p0[i]) + wd * p[i];
    }

    /** v = m·v + g */
    private static void add(float[] v, float[] g, float m) {
        for (int i = 0; i < v.length; i++) v[i] = m * v[i] + g[i];
    }

    private static void step(float[] p, float[] v, float lr) {
        for (int i = 0; i < p.length; i++) p[i] -= lr * v[i];
    }

    private static double dist2(float[][] a, float[][] c) {
        double s = 0;
        for (int l = 0; l < a.length; l++)
            for (int i = 0; i < a[l].length; i++) s += (a[l][i] - c[l][i]) * (a[l][i] - c[l][i]);
        return s;
    }

    private static float[][] copy(float[][] a) {
        float[][] c = new float[a.length][];
        for (int l = 0; l < a.length; l++) c[l] = a[l].clone();
        return c;
    }

    private static void shuffle(int[] a, Random r) {
        for (int i = a.length - 1; i > 0; i--) {
            int j = r.nextInt(i + 1), t = a[i];
            a[i] = a[j];
            a[j] = t;
        }
    }

    private Trainer() {
    }
}
