package com.arabybot.keycloak;

import com.arabybot.keycloak.OtpApi.Answer;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;
import org.keycloak.forms.login.LoginFormsProvider;
import org.keycloak.models.RealmModel;
import org.keycloak.models.utils.FormMessage;

/** The two pages, and what they say when something goes wrong. */
final class CodePage {

    static final String CODE = "code";
    static final String PHONE = "phone";
    static final String RESEND = "resend";
    static final String CHANGE = "change";

    private static final Logger LOG = Logger.getLogger(CodePage.class);

    private CodePage() {
    }

    /** Asks for the code. Without a code on its way it only offers to send one. */
    static Response code(LoginFormsProvider form, String phone, boolean waiting, boolean canChange,
            FormMessage error) {
        return show(form
                .setAttribute("arabybotPhone", PhoneNumber.masked(phone))
                .setAttribute("arabybotWaiting", waiting)
                .setAttribute("arabybotCanChange", canChange), error, "arabybot-whatsapp-code.ftl");
    }

    static Response phone(LoginFormsProvider form, String typed, FormMessage error) {
        return show(form.setAttribute("arabybotTyped", typed == null ? "" : typed), error,
                "arabybot-whatsapp-phone.ftl");
    }

    private static Response show(LoginFormsProvider form, FormMessage error, String template) {
        if (error != null) {
            form.addError(error);
        }
        return form.createForm(template);
    }

    static boolean isWrongCode(Answer answer) {
        return "invalid_code".equals(answer.error()) || "too_many_attempts".equals(answer.error());
    }

    /** Turns the API's reason into words for the person, and into a log line for the admin when it is theirs to fix. */
    static FormMessage error(Answer answer, RealmModel realm) {
        return switch (answer.error()) {
            case "" -> null;
            case "invalid_code" -> new FormMessage(CODE, "arabybotWrongCode");
            case "too_many_attempts", "expired", "already_resolved", "not_found" ->
                new FormMessage(CODE, "arabybotCodeOver");
            case "cooldown", "rate_limit_phone" ->
                new FormMessage(null, "arabybotWait", minutesAndSeconds(answer.retryAfter()));
            case PendingCode.TOO_MANY_SENDS -> new FormMessage(null, "arabybotTooManySends");
            case "invalid_phone", "missing_phone", "country_not_served" ->
                new FormMessage(PHONE, "arabybotWrongPhone");
            default -> {
                LOG.warnf("ArabyBot did not send or check a WhatsApp code in realm %s: %s",
                        realm.getName(), answer.error());
                yield new FormMessage(null, "arabybotNotSent");
            }
        };
    }

    static String minutesAndSeconds(int seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }
}
