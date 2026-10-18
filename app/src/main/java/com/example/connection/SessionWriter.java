package com.example.connection;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Plik sesji JSON Lines: <etykieta>_<yyyyMMdd_HHmmss>_partNNN.jsonl w katalogu sessions/.
 * Pierwsza linia każdej części to rekord "header" (urządzenie, SIM, uprawnienia, ustawienia),
 * kolejne to rekordy "sample". Nowa część po przekroczeniu PART_SIZE_LIMIT.
 */
public class SessionWriter {

    private static final long PART_SIZE_LIMIT = 256L * 1024 * 1024;

    private final File dir;
    private final String baseName;
    private JSONObject header;
    private int part = 0;
    private File currentFile;
    private FileOutputStream out;
    private long written;
    private long records;

    public SessionWriter(File dir, String label, long startWallMs) {
        this.dir = dir;
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(startWallMs));
        this.baseName = TextUtilsPure.sanitizeLabel(label) + "_" + ts;
    }

    public void open(JSONObject header) throws IOException {
        this.header = header;
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        nextPart();
    }

    private void nextPart() throws IOException {
        close();
        part++;
        currentFile = new File(dir, String.format(Locale.US, "%s_part%03d.jsonl", baseName, part));
        out = new FileOutputStream(currentFile, true);
        written = 0;
        try {
            header.put("part", part);
            writeLine(header);
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    public void write(JSONObject record) throws IOException {
        if (out == null) return;
        if (written > PART_SIZE_LIMIT) nextPart();
        writeLine(record);
        records++;
    }

    private void writeLine(JSONObject json) throws IOException {
        byte[] bytes = (json.toString() + "\n").getBytes(StandardCharsets.UTF_8);
        out.write(bytes);
        out.flush();
        written += bytes.length;
    }

    public File getCurrentFile() {
        return currentFile;
    }

    public long getRecords() {
        return records;
    }

    public void close() {
        if (out != null) {
            try {
                out.getFD().sync();
                out.close();
            } catch (IOException ignored) {
            }
            out = null;
        }
    }
}
