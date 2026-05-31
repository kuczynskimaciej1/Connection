import tensorflow as tf
from tensorflow.keras import layers, Model
import numpy as np
import random

class OnlineFMLAutoencoder:
    def __init__(self, window_size=10, num_features=3, learning_rate=0.001, buffer_size=1000):
        self.window_size = window_size
        self.num_features = num_features
        self.buffer_size = buffer_size
        self.replay_buffer = [] # Bufor do zapobiegania katastroficznemu zapominaniu

        self.model = self._build_model(learning_rate)

    def _build_model(self, learning_rate):
        """
        Buduje lekką architekturę 1D CNN inspirowaną MobileNetV3.
        Wykorzystuje SeparableConv1D do minimalizacji rozmiaru payloadu dla sieci NTN.
        """
        inputs = layers.Input(shape=(self.window_size, self.num_features))

        # --- ENKODER (Kompresja sygnału) ---
        # Używamy konwolucji separowalnych - mniej parametrów, oszczędność baterii i CPU
        x = layers.SeparableConv1D(filters=16, kernel_size=3, padding='same', activation='relu')(inputs)
        x = layers.MaxPooling1D(pool_size=2)(x) # Redukcja wymiaru czasu z 10 do 5

        x = layers.SeparableConv1D(filters=8, kernel_size=3, padding='same', activation='relu')(x)
        # Przestrzeń ukryta (Latent Space) - kształt: (5, 8)

        # --- DEKODER (Rekonstrukcja sygnału) ---
        x = layers.UpSampling1D(size=2)(x) # Powrót do wymiaru czasu 10
        x = layers.SeparableConv1D(filters=16, kernel_size=3, padding='same', activation='relu')(x)

        # Warstwa wyjściowa rekonstruująca 3 parametry (RSRP, RSRQ, SNR).
        # Aktywacja 'sigmoid', ponieważ dane z Androida są znormalizowane do zakresu [0, 1].
        decoded = layers.Conv1D(filters=self.num_features, kernel_size=3, padding='same', activation='sigmoid')(x)

        model = Model(inputs, decoded, name="5G_NTN_1D_CNN_Autoencoder")
        model.compile(optimizer=tf.keras.optimizers.Adam(learning_rate=learning_rate), loss='mse')

        return model

    def detect_anomaly(self, data_window):
        """
        Wnioskowanie (Inference). Zwraca błąd rekonstrukcji (MSE).
        data_window: numpy array o kształcie (10, 3)
        """
        data_expanded = np.expand_dims(data_window, axis=0)
        reconstruction = self.model.predict(data_expanded, verbose=0)

        # Obliczenie błędu MSE dla okna
        mse = np.mean(np.square(data_expanded - reconstruction))
        return mse

    def online_train_step(self, new_data_window, epochs=1, batch_size=16):
        """
        Ciągłe douczanie (Online Continual Learning) na krawędzi (Edge).
        new_data_window: numpy array o kształcie (10, 3) zebrany przez urządzenie w stanie normalnym.
        """
        # 1. Dodaj nową próbkę do bufora (zarządzanie rozmiarem FIFO)
        self.replay_buffer.append(new_data_window)
        if len(self.replay_buffer) > self.buffer_size:
            self.replay_buffer.pop(0)

        # 2. Przygotuj mini-batch mieszając nowe dane z historycznymi (Experience Replay)
        # Pozwala to modelowi zaadaptować się do nowych warunków bez psucia globalnych wag.
        sample_size = min(len(self.replay_buffer), batch_size)
        training_batch = random.sample(self.replay_buffer, sample_size)

        # Dla FML często nadajemy większą wagę najnowszej próbce
        if new_data_window not in training_batch:
            training_batch[0] = new_data_window

        X_train = np.array(training_batch)

        # 3. Wykonaj krok uczenia (Autoenkoder uczy się odtwarzać wejście)
        history = self.model.fit(X_train, X_train, epochs=epochs, verbose=0)

        return history.history['loss'][0]

    def get_model_weights(self):
        """Zwraca wagi do wysłania na serwer agregujący (Serwer Główny FML)"""
        return self.model.get_weights()

    def set_model_weights(self, global_weights):
        """Aktualizuje lokalny model wagami z serwera po agregacji (np. algorytmem FedAvg)"""
        self.model.set_weights(global_weights)


# --- PRZYKŁAD UŻYCIA ---
if __name__ == "__main__":
    # Inicjalizacja klienta na smartfonie
    learner = OnlineFMLAutoencoder(window_size=10, num_features=3)
    learner.model.summary()

    # Symulacja: Płynące dane z NetworkCollectionService (znormalizowane [0,1])
    for _ in range(50):
        # Symulacja prawidłowego odczytu sieci (np. RSRP, RSRQ, SNR)
        normal_signal = np.random.normal(loc=0.7, scale=0.1, size=(10, 3))
        normal_signal = np.clip(normal_signal, 0.0, 1.0)

        # 1. Sprawdź kondycję (jeśli błąd niski, uczy się dalej)
        anomaly_score = learner.detect_anomaly(normal_signal)

        # 2. Jeśli sieć działa poprawnie, doucz model na nowych danych (Online Learning)
        if anomaly_score < 0.15: # Twój próg z pliku AnomalyDetector.java
            loss = learner.online_train_step(normal_signal)
            print(f"Błąd rekonstrukcji: {anomaly_score:.4f} | Douczono. Strata treningowa: {loss:.4f}")
        else:
            print(f"!!! Wykryto anomalię (Score: {anomaly_score:.4f}) - zamrożenie uczenia.")

    # Na koniec rundy telefon wywołuje `learner.get_model_weights()`
    # i wysyła ten mały pakiet przez satelitę/5G do serwera (agregacja).