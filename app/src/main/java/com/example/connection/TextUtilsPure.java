package com.example.connection;

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Czyste funkcje pomocnicze (bez zależności od Androida) - testowalne w JUnit.
 */
public final class TextUtilsPure {

    private TextUtilsPure() {}

    /**
     * Wyciąga wartości ukrytych pól z toString() obiektów telefonii
     * (ServiceState, NetworkRegistrationInfo), np. "nrState=CONNECTED" lub "mIsEmergencyOnly=false".
     * Prefiks "m" pola jest ignorowany. Zwraca pierwsze wystąpienie każdego klucza.
     */
    public static Map<String, String> extractFields(String text, String... keys) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        for (String key : keys) {
            Pattern p = Pattern.compile("(?<![A-Za-z0-9_])m?" + Pattern.quote(key) + "\\s*=\\s*([^,\\s}\\]]+)",
                    Pattern.CASE_INSENSITIVE);
            Matcher m = p.matcher(text);
            // Android w buildach "user" maskuje część pól (np. nrState=****) - to nie jest wartość
            if (m.find() && !m.group(1).matches("\\*+")) out.put(key, m.group(1));
        }
        return out;
    }

    /**
     * Normalizacja PLMN do postaci "MCC-MNC". Część modemów raportuje 2-cyfrowe MNC
     * jako 3-cyfrowe z wiodącym zerem (np. 260-002 zamiast 260-02). W Europie (MCC 2xx)
     * MNC są 2-cyfrowe, więc wiodące zero jest usuwane. Wartości puste/zerowe -> null.
     */
    public static String normalizePlmn(String mcc, String mnc) {
        if (mcc == null || mnc == null) return null;
        mcc = mcc.trim();
        mnc = mnc.trim();
        if (mcc.isEmpty() || mnc.isEmpty()) return null;
        if (mcc.equals("000") || mcc.matches("0+") && mnc.matches("0+")) return null;
        if (mcc.startsWith("2") && mnc.length() == 3 && mnc.startsWith("0")) mnc = mnc.substring(1);
        return mcc + "-" + mnc;
    }

    /** Normalizacja PLMN podanego jako ciąg cyfr (np. "26002" lub "260002"). */
    public static String normalizePlmn(String numeric) {
        if (numeric == null) return null;
        numeric = numeric.trim().replace("-", "");
        if (numeric.length() < 5 || !numeric.matches("\\d+")) return null;
        return normalizePlmn(numeric.substring(0, 3), numeric.substring(3));
    }

    /** Etykieta telefonu bezpieczna dla nazw plików: "Różowy" -> "Rozowy", "Mój telefon" -> "Moj_telefon". */
    public static String sanitizeLabel(String label) {
        if (label == null) return "phone";
        String s = label.trim().replace('ł', 'l').replace('Ł', 'L');
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        s = s.replaceAll("[^A-Za-z0-9_-]+", "_").replaceAll("_+", "_").replaceAll("^_|_$", "");
        return s.isEmpty() ? "phone" : s;
    }
}
