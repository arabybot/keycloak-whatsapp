package com.arabybot.keycloak;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.keycloak.Config;
import org.keycloak.authentication.Authenticator;
import org.keycloak.authentication.AuthenticatorFactory;
import org.keycloak.connections.httpclient.HttpClientProvider;
import org.keycloak.models.AuthenticationExecutionModel.Requirement;
import org.keycloak.models.AuthenticatorConfigModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.models.RealmModel;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.provider.ProviderConfigurationBuilder;
import org.keycloak.vault.VaultStringSecret;

/** The step as the admin console shows it, and the one place that knows the keys. */
public class WhatsAppAuthenticatorFactory implements AuthenticatorFactory {

    static final String ID = "arabybot-whatsapp-otp";

    static final String PUBLIC_KEY = "publicKey";
    static final String SECRET = "secret";
    static final String COUNTRY_CODE = "countryCode";

    private static final Requirement[] REQUIREMENTS = {
        Requirement.REQUIRED, Requirement.ALTERNATIVE, Requirement.DISABLED
    };

    private final WhatsAppAuthenticator authenticator = new WhatsAppAuthenticator(this);
    private String baseUrl = OtpApi.DEFAULT_BASE_URL;

    /** The API with this realm's keys, or empty when nobody has filled them in yet. */
    Optional<OtpApi> api(KeycloakSession session, RealmModel realm) {
        return settings(realm).map(settings -> new OtpApi(
                session.getProvider(HttpClientProvider.class).getHttpClient(),
                baseUrl,
                settings.get(PUBLIC_KEY).strip(),
                fromVault(session, settings.get(SECRET))));
    }

    static String countryCode(RealmModel realm) {
        return settings(realm).map(settings -> settings.get(COUNTRY_CODE)).orElse(null);
    }

    /**
     * Setting up a number happens outside the login flow, so the keys are looked up
     * where the admin typed them: on this step, in whichever flow of the realm has it.
     */
    private static Optional<Map<String, String>> settings(RealmModel realm) {
        return realm.getAuthenticationFlowsStream()
                .flatMap(flow -> realm.getAuthenticationExecutionsStream(flow.getId()))
                .filter(execution -> ID.equals(execution.getAuthenticator()))
                .map(execution -> execution.getAuthenticatorConfig())
                .filter(Objects::nonNull)
                .map(realm::getAuthenticatorConfigById)
                .filter(Objects::nonNull)
                .map(AuthenticatorConfigModel::getConfig)
                .filter(config -> config != null && config.get(PUBLIC_KEY) != null
                        && !config.get(PUBLIC_KEY).isBlank())
                .findFirst();
    }

    /** Lets the secret be written as ${vault.name}. */
    private static String fromVault(KeycloakSession session, String secret) {
        if (secret == null || secret.isBlank()) {
            return null;
        }
        try (VaultStringSecret stored = session.vault().getStringSecret(secret.strip())) {
            return stored.get().orElse(secret.strip());
        }
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getDisplayType() {
        return "WhatsApp code (ArabyBot)";
    }

    @Override
    public String getHelpText() {
        return "Sends a one-time code to the user's WhatsApp number and asks for it.";
    }

    @Override
    public String getReferenceCategory() {
        return WhatsAppCredentialModel.TYPE;
    }

    @Override
    public boolean isConfigurable() {
        return true;
    }

    @Override
    public boolean isUserSetupAllowed() {
        return true;
    }

    @Override
    public Requirement[] getRequirementChoices() {
        return REQUIREMENTS.clone();
    }

    @Override
    public List<ProviderConfigProperty> getConfigProperties() {
        return ProviderConfigurationBuilder.create()
                .property()
                .name(PUBLIC_KEY)
                .label("Public key")
                .helpText("The public key of your OTP app in ArabyBot. It starts with ab_otp_.")
                .type(ProviderConfigProperty.STRING_TYPE)
                .add()
                .property()
                .name(SECRET)
                .label("Secret")
                .helpText("The secret of the same OTP app. Every request is signed with it. "
                        + "You can write ${vault.name} to keep it in Keycloak's vault.")
                .type(ProviderConfigProperty.PASSWORD)
                .secret(true)
                .add()
                .property()
                .name(COUNTRY_CODE)
                .label("Default country code")
                .helpText("Added to numbers typed with a leading 0, for example 20 for Egypt or 966 for Saudi Arabia. "
                        + "Leave it empty to ask everyone for the country code.")
                .type(ProviderConfigProperty.STRING_TYPE)
                .add()
                .build();
    }

    @Override
    public Authenticator create(KeycloakSession session) {
        return authenticator;
    }

    @Override
    public void init(Config.Scope config) {
        baseUrl = config.get("baseUrl", OtpApi.DEFAULT_BASE_URL);
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
        // nothing to prepare
    }

    @Override
    public void close() {
        // nothing to release
    }
}
