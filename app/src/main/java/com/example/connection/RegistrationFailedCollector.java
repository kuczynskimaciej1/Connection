package com.example.connection;

import android.telephony.CellIdentity;
import org.json.JSONException;
import org.json.JSONObject;

public class RegistrationFailedCollector {

    private volatile CellIdentity cellIdentity;
    private volatile String chosenPlmn;
    private volatile int domain = -1;
    private volatile int causeCode = -1;
    private volatile int additionalCauseCode = -1;

    public void update(CellIdentity cellIdentity, String chosenPlmn, int domain, int causeCode, int additionalCauseCode) {
        this.cellIdentity = cellIdentity;
        this.chosenPlmn = chosenPlmn;
        this.domain = domain;
        this.causeCode = causeCode;
        this.additionalCauseCode = additionalCauseCode;
    }

    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();

        if (domain == -1 && chosenPlmn == null) {
            return json; // Brak zdarzeń błędów rejestracji
        }

        JsonUtils.putSafe(json, "cell_identity", cellIdentity != null ? cellIdentity.toString() : null);
        JsonUtils.putSafe(json, "chosen_plmn", chosenPlmn);
        JsonUtils.putSafe(json, "domain", domain);
        JsonUtils.putSafe(json, "cause_code", causeCode);
        JsonUtils.putSafe(json, "additional_cause_code", additionalCauseCode);

        return json;
    }
}