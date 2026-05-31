import tensorflow as tf
import os

class PureDenseAutoencoder(tf.Module):
    def __init__(self):
        super().__init__()
        # Ręczna inicjalizacja wag i biasów dla okna [None, 30]
        # (10 próbek x 3 cechy)
        self.w1 = tf.Variable(tf.random.normal([30, 16], stddev=0.1), name="w1")
        self.b1 = tf.Variable(tf.zeros([16]), name="b1")

        self.w2 = tf.Variable(tf.random.normal([16, 8], stddev=0.1), name="w2")
        self.b2 = tf.Variable(tf.zeros([8]), name="b2")

        self.w3 = tf.Variable(tf.random.normal([8, 16], stddev=0.1), name="w3")
        self.b3 = tf.Variable(tf.zeros([16]), name="b3")

        self.w4 = tf.Variable(tf.random.normal([16, 30], stddev=0.1), name="w4")
        self.b4 = tf.Variable(tf.zeros([30]), name="b4")

        # Stała szybkość uczenia dla algorytmu (learning rate)
        self.learning_rate = 0.01

    @tf.function(input_signature=[tf.TensorSpec([None, 30], tf.float32)])
    def infer(self, x):
        # Forward pass (wnioskowanie) - manualne mnożenie macierzy
        x1 = tf.nn.relu(tf.matmul(x, self.w1) + self.b1)
        x2 = tf.nn.relu(tf.matmul(x1, self.w2) + self.b2)
        x3 = tf.nn.relu(tf.matmul(x2, self.w3) + self.b3)
        output = tf.nn.sigmoid(tf.matmul(x3, self.w4) + self.b4)
        return {"output": output}

    @tf.function(input_signature=[tf.TensorSpec([None, 30], tf.float32)])
    def train(self, x):
        with tf.GradientTape() as tape:
            x_recon = self.infer(x)["output"]
            # Błąd średniokwadratowy (MSE)
            loss = tf.reduce_mean(tf.square(x - x_recon))

        # Zbieramy wagi do uaktualnienia
        trainable_vars = [self.w1, self.b1, self.w2, self.b2, self.w3, self.b3, self.w4, self.b4]

        # Ręczne obliczenie i nałożenie gradientów (klasyczny SGD)
        gradients = tape.gradient(loss, trainable_vars)
        for var, grad in zip(trainable_vars, gradients):
            var.assign_sub(self.learning_rate * grad)

        return {"loss": loss}

# 1. Zapisujemy czysty model TF (SavedModel) z sygnaturami ODT
model = PureDenseAutoencoder()
tf.saved_model.save(
    model,
    "saved_model_temp",
    signatures={
        'train': model.train.get_concrete_function(),
        'infer': model.infer.get_concrete_function(),
    }
)

# 2. Bezpośrednia konwersja SavedModel -> TFLite
converter = tf.lite.TFLiteConverter.from_saved_model("saved_model_temp")
converter.target_spec.supported_ops = [
    tf.lite.OpsSet.TFLITE_BUILTINS,
    tf.lite.OpsSet.SELECT_TF_OPS
]
converter.experimental_enable_resource_variables = True

tflite_model = converter.convert()

with open("model_5g_pure_tf_odt.tflite", "wb") as f:
    f.write(tflite_model)

print("Pomyślnie wygenerowano model_5g_pure_tf_odt.tflite!")