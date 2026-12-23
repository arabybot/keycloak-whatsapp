package com.arabybot.keycloak;

import com.arabybot.keycloak.OtpApi.Answer;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Optional;
import org.keycloak.authentication.AuthenticationFlowContext;
import org.keycloak.authentication.AuthenticationFlowError;
import org.keycloak.authentication.Authenticator;
import org.keycloak.authentication.CredentialValidator;
import org.keycloak.authentication.RequiredActionFactory;
import org.keycloak.authentication.RequiredActionProvider;
import org.keycloak.events.Errors;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.utils.FormMessage;
import org.keycloak.sessions.AuthenticationSessionModel;

/** The login step: send a code to the number the user proved before, and ask for it. */
class WhatsAppAuthenticator implements Authenticator, CredentialValidator<WhatsAppCredentialProvider> {

    private static final String NOTES = "arabybot-login";

    private final WhatsAppAuthenticatorFactory factory;

    WhatsAppAuthenticator(WhatsAppAuthenticatorFactory factory) {
        this.factory = factory;
    }

    /** Also runs when the page is reloaded, so it sends only when no code is on its way. */
    @Override
    public void authenticate(AuthenticationFlowContext context) {
        PendingCode pending = new PendingCode(context.getAuthenticationSession(), NOTES);
        Optional<String> phone = phone(context);
        if (phone.isEmpty()) {
            context.attempted();
        } else if (pending.isWaiting() || isLocked(context)) {
            context.challenge(page(context, phone.get(), pending, null));
        } else {
            send(context, phone.get(), pending);
        }
    }

    @Override
    public void action(AuthenticationFlowContext context) {
        MultivaluedMap<String, String> form = context.getHttpRequest().getDecodedFormParameters();
        PendingCode pending = new PendingCode(context.getAuthenticationSession(), NOTES);
        Optional<String> phone = phone(context);
        if (phone.isEmpty()) {
            context.attempted();
        } else if (isLocked(context)) {
            context.getEvent().user(context.getUser()).error(Errors.USER_TEMPORARILY_DISABLED);
            context.forceChallenge(page(context, phone.get(), pending,
                    new FormMessage(CodePage.CODE, "arabybotWrongCode")));
        } else if (form.containsKey(CodePage.RESEND)) {
            send(context, phone.get(), pending);
        } else {
            check(context, phone.get(), pending, form.getFirst(CodePage.CODE));
        }
    }

    private void send(AuthenticationFlowContext context, String phone, PendingCode pending) {
        Answer answer = factory.api(context.getSession(), context.getRealm())
                .map(api -> pending.send(api, phone, language(context.getSession(), context.getUser())))
                .orElseGet(() -> Answer.failed("no_keys"));
        context.challenge(page(context, phone, pending, CodePage.error(answer, context.getRealm())));
    }

    private void check(AuthenticationFlowContext context, String phone, PendingCode pending, String typed) {
        Answer answer = factory.api(context.getSession(), context.getRealm())
                .map(api -> phone.equals(pending.phone()) ? pending.verify(api, typed) : Answer.failed("expired"))
                .orElseGet(() -> Answer.failed("no_keys"));
        if (answer.ok()) {
            pending.forget();
            context.success();
            return;
        }
        FormMessage error = CodePage.error(answer, context.getRealm());
        if (CodePage.isWrongCode(answer)) {
            context.getEvent().user(context.getUser()).error(Errors.INVALID_USER_CREDENTIALS);
            context.failureChallenge(AuthenticationFlowError.INVALID_CREDENTIALS,
                    page(context, phone, pending, error));
        } else {
            context.challenge(page(context, phone, pending, error));
        }
    }

    private static Response page(AuthenticationFlowContext context, String phone,
            PendingCode pending, FormMessage error) {
        return CodePage.code(context.form(), phone, pending.isWaiting(), false, error);
    }

    private Optional<String> phone(AuthenticationFlowContext context) {
        return Optional.ofNullable(getCredentialProvider(context.getSession())
                        .getDefaultCredential(context.getSession(), context.getRealm(), context.getUser()))
                .map(WhatsAppCredentialModel::getPhone)
                .filter(phone -> !phone.isEmpty());
    }

    private static boolean isLocked(AuthenticationFlowContext context) {
        return context.getRealm().isBruteForceProtected()
                && (context.getProtector().isTemporarilyDisabled(context.getSession(), context.getRealm(),
                                context.getUser())
                        || context.getProtector().isPermanentlyLockedOut(context.getSession(), context.getRealm(),
                                context.getUser()));
    }

    /** The message goes out in the language the login pages are shown in. */
    static String language(KeycloakSession session, UserModel user) {
        return session.getContext().resolveLocale(user).getLanguage();
    }

    @Override
    public boolean requiresUser() {
        return true;
    }

    @Override
    public boolean configuredFor(KeycloakSession session, RealmModel realm, UserModel user) {
        return user.credentialManager().getStoredCredentialsByTypeStream(WhatsAppCredentialModel.TYPE)
                .findAny().isPresent();
    }

    @Override
    public void setRequiredActions(KeycloakSession session, RealmModel realm, UserModel user) {
        AuthenticationSessionModel login = session.getContext().getAuthenticationSession();
        if (!login.getRequiredActions().contains(WhatsAppSetupAction.ID)) {
            login.addRequiredAction(WhatsAppSetupAction.ID);
        }
    }

    @Override
    public List<RequiredActionFactory> getRequiredActions(KeycloakSession session) {
        return List.of((RequiredActionFactory) session.getKeycloakSessionFactory()
                .getProviderFactory(RequiredActionProvider.class, WhatsAppSetupAction.ID));
    }

    @Override
    public WhatsAppCredentialProvider getCredentialProvider(KeycloakSession session) {
        return WhatsAppCredentialProvider.of(session);
    }

    @Override
    public void close() {
        // one instance serves every login
    }
}
