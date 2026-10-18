package com.example.connection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Map;

public class TextUtilsPureTest {

    @Test
    public void extractsHiddenServiceStateFields() {
        String nri = "NetworkRegistrationInfo{ domain=PS transportType=WWAN registrationState=ROAMING "
                + "rejectCause=0 nrState=NOT_RESTRICTED emergencyEnabled=false isUsingCarrierAggregation=true}";
        Map<String, String> f = TextUtilsPure.extractFields(nri,
                "registrationState", "nrState", "isUsingCarrierAggregation", "missing");
        assertEquals("ROAMING", f.get("registrationState"));
        assertEquals("NOT_RESTRICTED", f.get("nrState"));
        assertEquals("true", f.get("isUsingCarrierAggregation"));
        assertTrue(!f.containsKey("missing"));
    }

    @Test
    public void ignoresMemberPrefixAndCase() {
        Map<String, String> f = TextUtilsPure.extractFields("{mIsEmergencyOnly=true, mNrFrequencyRange=0}",
                "isEmergencyOnly", "nrFrequencyRange");
        assertEquals("true", f.get("isEmergencyOnly"));
        assertEquals("0", f.get("nrFrequencyRange"));
    }

    @Test
    public void ignoresRedactedValues() {
        Map<String, String> f = TextUtilsPure.extractFields("nrState=**** registrationState=HOME",
                "nrState", "registrationState");
        assertTrue(!f.containsKey("nrState"));
        assertEquals("HOME", f.get("registrationState"));
    }

    @Test
    public void doesNotMatchKeySuffix() {
        Map<String, String> f = TextUtilsPure.extractFields("xnrState=BAD nrState=CONNECTED", "nrState");
        assertEquals("CONNECTED", f.get("nrState"));
    }

    @Test
    public void normalizesPlmn() {
        assertEquals("260-02", TextUtilsPure.normalizePlmn("260", "002"));
        assertEquals("260-02", TextUtilsPure.normalizePlmn("260", "02"));
        assertEquals("310-260", TextUtilsPure.normalizePlmn("310", "260"));
        assertEquals("001-01", TextUtilsPure.normalizePlmn("001", "01"));
        assertNull(TextUtilsPure.normalizePlmn("000", "000"));
        assertNull(TextUtilsPure.normalizePlmn(null, "01"));
        assertEquals("230-02", TextUtilsPure.normalizePlmn("23002"));
        assertEquals("260-03", TextUtilsPure.normalizePlmn("260003"));
        assertNull(TextUtilsPure.normalizePlmn(""));
    }

    @Test
    public void sanitizesPhoneLabels() {
        assertEquals("Rozowy", TextUtilsPure.sanitizeLabel("Różowy"));
        assertEquals("Blekitny", TextUtilsPure.sanitizeLabel("Błękitny"));
        assertEquals("Pomaranczowy", TextUtilsPure.sanitizeLabel("Pomarańczowy"));
        assertEquals("Moj_telefon", TextUtilsPure.sanitizeLabel(" Mój telefon "));
        assertEquals("phone", TextUtilsPure.sanitizeLabel("   "));
    }
}
