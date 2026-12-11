package com.example.connection.fl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Random;

/** Tests of the FL client: wire format, client data file and the on-device trainer. */
public class FlTest {

    private static Wire model(int in, int hidden, int out, long seed) {
        Random r = new Random(seed);
        Wire w = new Wire();
        int[][] dims = {{hidden, in}, {hidden, hidden}, {out, hidden}};
        String[] names = {"net.0", "net.2", "net.4"};
        for (int l = 0; l < 3; l++) {
            float[] wt = new float[dims[l][0] * dims[l][1]];
            for (int i = 0; i < wt.length; i++) wt[i] = (float) (r.nextGaussian() * 0.3);
            w.add(names[l] + ".weight", dims[l], wt);
            w.add(names[l] + ".bias", new int[]{dims[l][0]}, new float[dims[l][0]]);
        }
        return w;
    }

    private static File clientFile(int n, int dim, long seed) throws IOException {
        Random r = new Random(seed);
        ByteBuffer b = ByteBuffer.allocate(12 + 4 * n * dim + 4 * n).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x444C4D46).putInt(n).putInt(dim);
        int[] y = new int[n];
        for (int i = 0; i < n; i++) y[i] = r.nextInt(2);
        for (int i = 0; i < n; i++)
            for (int k = 0; k < dim; k++) b.putFloat((float) (r.nextGaussian() + (k == 0 ? 3 * (2 * y[i] - 1) : 0)));
        for (int v : y) b.putInt(v);
        File f = File.createTempFile("client", ".bin");
        f.deleteOnExit();
        Files.write(f.toPath(), b.array());
        return f;
    }

    @Test
    public void wireRoundTrip() throws IOException {
        Wire w = model(5, 4, 3, 1);
        w.meta.put("task", "t1");
        w.meta.put("lr", "0.05");
        Wire d = Wire.decode(w.encode());
        assertEquals("t1", d.meta.get("task"));
        assertEquals(0.05, d.num("lr", 0), 1e-12);
        assertEquals(w.names, d.names);
        for (int i = 0; i < w.names.size(); i++) {
            assertArrayEquals(w.shapes.get(i), d.shapes.get(i));
            assertArrayEquals(w.arrays.get(i), d.arrays.get(i), 0f);
        }
    }

    private static byte[] frame(String head, int floats) {
        byte[] h = head.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(4 + h.length + 4 * floats).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(h.length).put(h).array();
    }

    private static void assertRejected(byte[] b) {
        try {
            Wire.decode(b);
            fail("expected IOException");
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void wireRejectsMalformedInput() {
        assertRejected(frame("no-equals-sign\n", 0));
        assertRejected(frame("array=x:0\n", 0));            // non-positive dimension
        assertRejected(frame("array=x:-3\n", 0));
        assertRejected(frame("array=x:100000,100000\n", 4)); // larger than the data: rejected before allocation
        assertRejected(frame("array=x:2\n", 3));             // trailing bytes
        assertRejected(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(1000).array());
    }

    @Test
    public void clientDataLoadsAndValidates() throws IOException {
        File f = clientFile(10, 4, 2);
        ClientData d = ClientData.load(f.getPath());
        assertEquals(10, d.n);
        assertEquals(4, d.dim);
        byte[] bad = Files.readAllBytes(f.toPath());
        ByteBuffer.wrap(bad).order(ByteOrder.LITTLE_ENDIAN).putInt(4, Integer.MAX_VALUE); // n
        File g = File.createTempFile("bad", ".bin");
        g.deleteOnExit();
        Files.write(g.toPath(), bad);
        try {
            ClientData.load(g.getPath());
            fail("expected IOException");
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void trainerReducesLossAndIsDeterministic() throws Exception {
        ClientData d = ClientData.load(clientFile(64, 6, 3).getPath());
        Wire task = model(6, 8, 2, 4);
        task.meta.put("task", "t");
        task.meta.put("lr", "0.05");
        task.meta.put("local_epochs", "1");
        task.meta.put("seed", "7");
        Wire first = Trainer.run(task, d);
        Wire again = Trainer.run(task, d);
        for (String n : first.names) assertArrayEquals(first.array(n), again.array(n), 0f);

        task.meta.put("local_epochs", "20");
        Wire longer = Trainer.run(task, d);
        double l1 = Double.parseDouble(first.meta.get("train-loss"));
        double l20 = Double.parseDouble(longer.meta.get("train-loss"));
        assertTrue("loss should drop: " + l1 + " -> " + l20, l20 < 0.5 * l1);
    }

    @Test
    public void trainerMatchesFiniteDifferenceGradient() throws Exception {
        // One full-batch SGD step without momentum and weight decay: Δp = −lr·∂L/∂p.
        ClientData d = ClientData.load(clientFile(8, 3, 5).getPath());
        Wire task = model(3, 4, 2, 6);
        float lr = 1e-3f;
        task.meta.put("lr", Float.toString(lr));
        task.meta.put("momentum", "0");
        task.meta.put("weight_decay", "0");
        task.meta.put("batch_size", "8");
        task.meta.put("order", "sequential");
        Wire stepped = Trainer.run(task, d);
        float[] w0 = task.array("net.0.weight"), w1 = stepped.array("net.0.weight");
        for (int i = 0; i < w0.length; i += 3) {
            double analytic = (w0[i] - w1[i]) / lr;
            double eps = 1e-3;
            double numeric = (loss(task, d, "net.0.weight", i, eps) - loss(task, d, "net.0.weight", i, -eps)) / (2 * eps);
            assertEquals("gradient of net.0.weight[" + i + "]", numeric, analytic, 2e-2 * Math.max(1, Math.abs(numeric)));
        }
    }

    /** Mean cross-entropy of the model with one weight shifted by `delta` (lr = 0 → training only evaluates the loss). */
    private static double loss(Wire base, ClientData d, String name, int index, double delta) throws Exception {
        Wire t = Wire.decode(base.encode());
        t.array(name)[index] += (float) delta;
        t.meta.put("lr", "0");
        t.meta.put("batch_size", Integer.toString(d.n));
        return Double.parseDouble(Trainer.run(t, d).meta.get("train-loss"));
    }
}
