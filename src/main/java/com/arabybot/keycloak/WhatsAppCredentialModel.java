package com.arabybot.keycloak;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import org.keycloak.common.util.Time;
import org.keycloak.credential.CredentialModel;

/** A WhatsApp number its owner has proved with a code. */
public class WhatsAppCredentialModel extends CredentialModel {

    public static final String TYPE = "arabybot-whatsapp";

    private static final long serialVersionUID = 1L;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String phone;

    private WhatsAppCredentialModel(String phone) {
        this.phone = phone;
    }

    static WhatsAppCredentialModel create(String phone) {
        WhatsAppCredentialModel model = new WhatsAppCredentialModel(phone);
        try {
            model.setCredentialData(JSON.writeValueAsString(Map.of("phone", phone)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        model.setSecretData("{}");
        model.setType(TYPE);
        model.setUserLabel("WhatsApp " + PhoneNumber.masked(phone));
        model.setCreatedDate(Time.currentTimeMillis());
        return model;
    }

    static WhatsAppCredentialModel from(CredentialModel stored) {
        String phone;
        try {
            phone = JSON.readTree(stored.getCredentialData()).path("phone").asText("");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        WhatsAppCredentialModel model = new WhatsAppCredentialModel(phone);
        model.setId(stored.getId());
        model.setType(TYPE);
        model.setUserLabel(stored.getUserLabel());
        model.setCreatedDate(stored.getCreatedDate());
        model.setCredentialData(stored.getCredentialData());
        model.setSecretData(stored.getSecretData());
        return model;
    }

    public String getPhone() {
        return phone;
    }
}
