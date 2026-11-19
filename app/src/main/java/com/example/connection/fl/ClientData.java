package com.example.connection.fl;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Dane klienta z tools/phone_export_data.py: "FMLD", n, dim (int32 LE), x (float32 n×dim), y (int32 n). */
public final class ClientData {
    public final int n, dim;
    public final float[] x;
    public final int[] y;

    private ClientData(int n, int dim, float[] x, int[] y) {
        this.n = n;
        this.dim = dim;
        this.x = x;
        this.y = y;
    }

    public static ClientData load(String path) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(Paths.get(path))).order(ByteOrder.LITTLE_ENDIAN);
        if (b.getInt() != 0x444C4D46) throw new IOException("to nie jest plik FMLD: " + path);
        int n = b.getInt(), dim = b.getInt();
        float[] x = new float[n * dim];
        b.asFloatBuffer().get(x);
        b.position(b.position() + 4 * x.length);
        int[] y = new int[n];
        b.asIntBuffer().get(y);
        return new ClientData(n, dim, x, y);
    }
}
