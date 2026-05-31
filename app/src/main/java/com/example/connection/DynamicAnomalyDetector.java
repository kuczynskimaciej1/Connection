package com.example.connection;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import org.tensorflow.lite.Interpreter;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.HashMap;
import java.util.Map;
import java.nio.FloatBuffer;

public class DynamicAnomalyDetector {

    private Interpreter interpreter;
    // ZMIANA: Nowa nazwa pliku modelu
    private static final String MODEL_FILE = "model_5g_pure_tf_odt.tflite";

    private static final float MIN_RSRP = -140.0f;
    private static final float MAX_RSRP = -40.0f;
    private static final float MIN_RSRQ = -30.0f;
    private static final float MAX_RSRQ = -3.0f;
    private static final float MIN_SNR = -10.0f;
    private static final float MAX_SNR = 30.0f;

    public DynamicAnomalyDetector(Context context) throws IOException {
        Interpreter.Options options = new Interpreter.Options();
        interpreter = new Interpreter(loadModelFile(context), options);
    }

    private MappedByteBuffer loadModelFile(Context context) throws IOException {
        AssetFileDescriptor fileDescriptor = context.getAssets().openFd(MODEL_FILE);
        FileInputStream inputStream = new FileInputStream(fileDescriptor.getFileDescriptor());
        FileChannel fileChannel = inputStream.getChannel();
        return fileChannel.map(FileChannel.MapMode.READ_ONLY, fileDescriptor.getStartOffset(), fileDescriptor.getDeclaredLength());
    }

    // ZMIANA: Spłaszczamy tablicę do wymiaru [1][30]
    private float[][] preprocess(float[][] rawData) {
        float[][] input = new float[1][30];
        int index = 0;
        for (int i = 0; i < 10; i++) {
            input[0][index++] = normalize(rawData[i][0], MIN_RSRP, MAX_RSRP);
            input[0][index++] = normalize(rawData[i][1], MIN_RSRQ, MAX_RSRQ);
            input[0][index++] = normalize(rawData[i][2], MIN_SNR, MAX_SNR);
        }
        return input;
    }

    /** Wnioskowanie - wykrywanie anomalii */
    public float infer(float[][] rawData) {
        float[][] input = preprocess(rawData);
        float[][] output = new float[1][30]; // ZMIANA na 2D

        Map<String, Object> inputs = new HashMap<>();
        inputs.put("x", input);

        Map<String, Object> outputs = new HashMap<>();
        outputs.put("output", output);

        interpreter.runSignature(inputs, outputs, "infer");

        return calculateMSE(input, output);
    }

    /** Douczanie w czasie rzeczywistym na telefonie (Online Learning) */
    public float train(float[][] rawData)
    {
        float[][] input = preprocess(rawData);

        // ZMIANA: Używamy FloatBuffer zamiast float[] dla wartości skalarnej (shape [])
        FloatBuffer lossBuffer = FloatBuffer.allocate(1);

        Map<String, Object> inputs = new HashMap<>();
        inputs.put("x", input);

        Map<String, Object> outputs = new HashMap<>();
        outputs.put("loss", lossBuffer); // Przekazujemy bufor

        interpreter.runSignature(inputs, outputs, "train");

        // Pobieramy pierwszą (i jedyną) wartość z bufora
        return lossBuffer.get(0);
    }

    // ZMIANA: Liczenie MSE dla płaskiej tablicy
    private float calculateMSE(float[][] input, float[][] output) {
        float mse = 0.0f;
        for (int i = 0; i < 30; i++) {
            float diff = input[0][i] - output[0][i];
            mse += diff * diff;
        }
        return mse / 30.0f;
    }

    private float normalize(float value, float min, float max) {
        float normalized = (value - min) / (max - min);
        return Math.max(0.0f, Math.min(1.0f, normalized));
    }

    public void close() {
        if (interpreter != null) interpreter.close();
    }
}