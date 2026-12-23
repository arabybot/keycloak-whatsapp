package com.arabybot.keycloak;

import com.arabybot.keycloak.OtpApi.Answer;
import jakarta.ws.rs.core.MultivaluedMap;
import java.util.Optional;
import org.keycloak.Config;
import org.keycloak.authentication.Authenticator;
import org.keycloak.authentication.CredentialRegistrator;
import org.keycloak.authentication.InitiatedActionSupport;
import org.keycloak.authentication.RequiredActionContext;
import org.keycloak.authentication.RequiredActionFactory;
import org.keycloak.authentication.RequiredActionProvider;
import org.keycloak.events.Details;
import org.keycloak.events.EventType;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.models.utils.FormMessage;
import org.keycloak.sessions.AuthenticationSessionModel;

/** Asks a user for a WhatsApp number once, and saves it only after a code sent there comes back. */
public class WhatsAppSetupAction implements RequiredActionProvider, RequiredActionFactory, CredentialRegistrator {

    static final String ID = "ARABYBOT_WHATSAPP_SETUP";

    private static final String NOTES = "arabybot-setup";

    @Override
    public void requiredActionChallenge(RequiredActionContext context) {
        PendingCode pending = new PendingCode(context.getAuthenticationSession(), NOTES);
        if (pending.isWaiting()) {
            askForCode(context, pending, null);
        } else {
            askForPhone(context, "", null);
        }
    }

    @Override
    public void processAction(RequiredActionContext context) {
        MultivaluedMap<String, String> form = context.getHttpRequest().getDecodedFormParameters();
        PendingCode pending = new PendingCode(context.getAuthenticationSession(), NOTES);
        if (form.containsKey(CodePage.PHONE)) {
            readPhone(context, pending, form.getFirst(CodePage.PHONE));
        } else if (form.containsKey(CodePage.CHANGE) || pending.phone() == null) {
            pending.forget();
            askForPhone(context, "", null);
        } else if (form.containsKey(CodePage.RESEND)) {
            Answer answer = send(context, pending, pending.phone());
            askForCode(context, pending, CodePage.error(answer, context.getRealm()));
        } else {
            check(context, pending, form.getFirst(CodePage.CODE));
        }
    }

    private void readPhone(RequiredActionContext context, PendingCode pending, String typed) {
        Optional<String> phone = PhoneNumber.read(typed,
                WhatsAppAuthenticatorFactory.countryCode(context.getRealm()));
        if (phone.isEmpty()) {
            askForPhone(context, typed, new FormMessage(CodePage.PHONE, "arabybotWrongPhone"));
            return;
        }
        Answer answer = send(context, pending, phone.get());
        if (answer.ok()) {
            askForCode(context, pending, null);
        } else {
            askForPhone(context, typed, CodePage.error(answer, context.getRealm()));
        }
    }

    private void check(RequiredActionContext context, PendingCode pending, String typed) {
        String phone = pending.phone();
        Answer answer = api(context).map(api -> pending.verify(api, typed))
                .orElseGet(() -> Answer.failed("no_keys"));
        if (!answer.ok()) {
            FormMessage error = CodePage.error(answer, context.getRealm());
            if (pending.phone() == null) {
                askForPhone(context, "+" + phone, new FormMessage(null, error.getMessage(), error.getParameters()));
            } else {
                askForCode(context, pending, error);
            }
            return;
        }
        WhatsAppCredentialProvider.of(context.getSession()).createCredential(context.getRealm(), context.getUser(),
                WhatsAppCredentialModel.create(phone));
        context.getEvent().event(EventType.UPDATE_CREDENTIAL)
                .detail(Details.CREDENTIAL_TYPE, WhatsAppCredentialModel.TYPE);
        pending.forget();
        context.success();
    }

    private Answer send(RequiredActionContext context, PendingCode pending, String phone) {
        return api(context)
                .map(api -> pending.send(api, phone,
                        WhatsAppAuthenticator.language(context.getSession(), context.getUser())))
                .orElseGet(() -> Answer.failed("no_keys"));
    }

    private static Optional<OtpApi> api(RequiredActionContext context) {
        KeycloakSession session = context.getSession();
        WhatsAppAuthenticatorFactory factory = (WhatsAppAuthenticatorFactory) session.getKeycloakSessionFactory()
                .getProviderFactory(Authenticator.class, WhatsAppAuthenticatorFactory.ID);
        return factory.api(session, context.getRealm());
    }

    private static void askForPhone(RequiredActionContext context, String typed, FormMessage error) {
        context.challenge(CodePage.phone(context.form(), typed, error));
    }

    private static void askForCode(RequiredActionContext context, PendingCode pending, FormMessage error) {
        context.challenge(CodePage.code(context.form(), pending.phone(), pending.isWaiting(), true, error));
    }

    @Override
    public void evaluateTriggers(RequiredActionContext context) {
        // the login step asks for this action, or the user starts it from the account page
    }

    @Override
    public InitiatedActionSupport initiatedActionSupport() {
        return InitiatedActionSupport.SUPPORTED;
    }

    @Override
    public String getCredentialType(KeycloakSession session, AuthenticationSessionModel login) {
        return WhatsAppCredentialModel.TYPE;
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getDisplayText() {
        return "Set up WhatsApp codes (ArabyBot)";
    }

    @Override
    public boolean isOneTimeAction() {
        return true;
    }

    @Override
    public RequiredActionProvider create(KeycloakSession session) {
        return this;
    }

    @Override
    public void init(Config.Scope config) {
        // the keys live on the login step
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
        // nothing to prepare
    }

    @Override
    public void close() {
        // one instance serves every login
    }
}
