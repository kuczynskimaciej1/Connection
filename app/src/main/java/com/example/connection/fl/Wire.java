package com.example.connection.fl;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Format wymiany telefon ↔ most: [u32 LE długość nagłówka][nagłówek UTF-8][float32 LE tablic].
 * Nagłówek to wiersze klucz=wartość; każda tablica to wiersz array=nazwa:w1,w2.
 * Odpowiednik po stronie Pythona: phone_fl/phone_fl_app/wire.py.
 */
public final class Wire {
    public final Map<String, String> meta = new LinkedHashMap<>();
    public final List<String> names = new ArrayList<>();
    public final List<int[]> shapes = new ArrayList<>();
    public final List<float[]> arrays = new ArrayList<>();

    public void add(String name, int[] shape, float[] data) {
        names.add(name);
        shapes.add(shape);
        arrays.add(data);
    }

    public float[] array(String name) {
        int i = names.indexOf(name);
        return i < 0 ? null : arrays.get(i);
    }

    public int[] shape(String name) {
        int i = names.indexOf(name);
        return i < 0 ? null : shapes.get(i);
    }

    public double num(String key, double dflt) {
        String v = meta.get(key);
        return v == null ? dflt : Double.parseDouble(v);
    }

    public static Wire decode(byte[] b) throws IOException {
        ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        int hl = bb.getInt();
        if (hl < 0 || hl > b.length - 4) throw new IOException("zły nagłówek: " + hl);
        String head = new String(b, 4, hl, StandardCharsets.UTF_8);
        bb.position(4 + hl);
        Wire w = new Wire();
        for (String line : head.split("\n")) {
            if (line.isEmpty()) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) throw new IOException("zły wiersz nagłówka: " + line);
            String k = line.substring(0, eq), v = line.substring(eq + 1);
            if (!k.equals("array")) {
                w.meta.put(k, v);
                continue;
            }
            int colon = v.lastIndexOf(':');
            if (colon <= 0) throw new IOException("zły opis tablicy: " + v);
            String[] dims = v.substring(colon + 1).split(",");
            int[] shape = new int[dims.length];
            long n = 1;
            for (int i = 0; i < dims.length; i++) {
                try {
                    shape[i] = Integer.parseInt(dims[i].trim());
                } catch (NumberFormatException e) {
                    throw new IOException("zły wymiar tablicy: " + v);
                }
                if (shape[i] <= 0) throw new IOException("niedodatni wymiar tablicy: " + v);
                n *= shape[i];
                // Przed alokacją: tablica musi mieścić się w pozostałych bajtach (chroni przed OutOfMemoryError)
                if (4 * n > bb.remaining()) throw new IOException("tablica " + v + " dłuższa niż dane");
            }
            float[] data = new float[(int) n];
            bb.asFloatBuffer().get(data);
            bb.position(bb.position() + 4 * data.length);
            w.add(v.substring(0, colon), shape, data);
        }
        if (bb.remaining() != 0) throw new IOException("nadmiarowe bajty: " + bb.remaining());
        return w;
    }

    public byte[] encode() {
        StringBuilder h = new StringBuilder();
        for (Map.Entry<String, String> e : meta.entrySet()) h.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        int total = 0;
        for (int i = 0; i < names.size(); i++) {
            StringBuilder d = new StringBuilder();
            for (int s : shapes.get(i)) d.append(d.length() == 0 ? "" : ",").append(s);
            h.append("array=").append(names.get(i)).append(':').append(d).append('\n');
            total += arrays.get(i).length;
        }
        byte[] head = h.toString().getBytes(StandardCharsets.UTF_8);
        ByteBuffer bb = ByteBuffer.allocate(4 + head.length + 4 * total).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(head.length).put(head);
        for (float[] a : arrays) {
            bb.asFloatBuffer().put(a);
            bb.position(bb.position() + 4 * a.length);
        }
        return bb.array();
    }

    public static byte[] readAll(java.io.InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
        return o.toByteArray();
    }
}
