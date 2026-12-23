package com.arabybot.keycloak;

import org.keycloak.credential.CredentialModel;
import org.keycloak.credential.CredentialProvider;
import org.keycloak.credential.CredentialTypeMetadata;
import org.keycloak.credential.CredentialTypeMetadataContext;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;

/** Keeps the proved number with the user's other credentials, so people and admins see it and can remove it. */
public class WhatsAppCredentialProvider implements CredentialProvider<WhatsAppCredentialModel> {

    private final KeycloakSession session;

    WhatsAppCredentialProvider(KeycloakSession session) {
        this.session = session;
    }

    static WhatsAppCredentialProvider of(KeycloakSession session) {
        return (WhatsAppCredentialProvider) session.getProvider(CredentialProvider.class,
                WhatsAppCredentialProviderFactory.ID);
    }

    @Override
    public String getType() {
        return WhatsAppCredentialModel.TYPE;
    }

    /** One number per person: a new one takes the place of the old one. */
    @Override
    public CredentialModel createCredential(RealmModel realm, UserModel user, WhatsAppCredentialModel credential) {
        user.credentialManager().getStoredCredentialsByTypeStream(getType())
                .map(CredentialModel::getId)
                .toList()
                .forEach(user.credentialManager()::removeStoredCredentialById);
        return user.credentialManager().createStoredCredential(credential);
    }

    @Override
    public boolean deleteCredential(RealmModel realm, UserModel user, String credentialId) {
        return user.credentialManager().removeStoredCredentialById(credentialId);
    }

    @Override
    public WhatsAppCredentialModel getCredentialFromModel(CredentialModel model) {
        return WhatsAppCredentialModel.from(model);
    }

    @Override
    public CredentialTypeMetadata getCredentialTypeMetadata(CredentialTypeMetadataContext context) {
        return CredentialTypeMetadata.builder()
                .type(getType())
                .category(CredentialTypeMetadata.Category.TWO_FACTOR)
                .displayName("arabybot-whatsapp-display-name")
                .helpText("arabybot-whatsapp-help-text")
                .iconCssClass("kcAuthenticatorOTPClass")
                .createAction(WhatsAppSetupAction.ID)
                .removeable(true)
                .build(session);
    }
}
