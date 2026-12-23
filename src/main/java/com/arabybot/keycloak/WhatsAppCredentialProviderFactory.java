package com.arabybot.keycloak;

import org.keycloak.credential.CredentialProviderFactory;
import org.keycloak.models.KeycloakSession;

public class WhatsAppCredentialProviderFactory implements CredentialProviderFactory<WhatsAppCredentialProvider> {

    static final String ID = "arabybot-whatsapp-credential";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public WhatsAppCredentialProvider create(KeycloakSession session) {
        return new WhatsAppCredentialProvider(session);
    }
}
