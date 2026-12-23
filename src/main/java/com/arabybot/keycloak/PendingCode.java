package com.arabybot.keycloak;

import com.arabybot.keycloak.OtpApi.Answer;
import org.keycloak.common.util.Time;
import org.keycloak.sessions.AuthenticationSessionModel;

/**
 * The code that is on its way to somebody who is logging in. It lives in the login session on the server:
 * the browser is never told the request id, and can only offer a code for the number it was sent to.
 */
final class PendingCode {

    /** Codes one login may ask for. ArabyBot has its own limits per number and per app on top. */
    static final int MAX_SENDS = 5;

    static final String TOO_MANY_SENDS = "too_many_sends";

    private static final String REQUEST = ".request";
    private static final String PHONE = ".phone";
    private static final String UNTIL = ".until";
    private static final String SENDS = ".sends";

    private final AuthenticationSessionModel session;
    private final String name;

    PendingCode(AuthenticationSessionModel session, String name) {
        this.session = session;
        this.name = name;
    }

    String phone() {
        return session.getAuthNote(name + PHONE);
    }

    boolean isWaiting() {
        String until = session.getAuthNote(name + UNTIL);
        return session.getAuthNote(name + REQUEST) != null && until != null
                && Time.currentTime() < Integer.parseInt(until);
    }

    Answer send(OtpApi api, String phone, String language) {
        String before = session.getAuthNote(name + SENDS);
        int sends = before == null ? 0 : Integer.parseInt(before);
        if (sends >= MAX_SENDS) {
            return Answer.failed(TOO_MANY_SENDS);
        }
        Answer answer = api.send(phone, language);
        if (answer.ok()) {
            session.setAuthNote(name + SENDS, String.valueOf(sends + 1));
            session.setAuthNote(name + REQUEST, answer.requestId());
            session.setAuthNote(name + PHONE, phone);
            session.setAuthNote(name + UNTIL, String.valueOf(Time.currentTime() + answer.expiresIn()));
        }
        return answer;
    }

    Answer verify(OtpApi api, String typed) {
        String request = session.getAuthNote(name + REQUEST);
        if (request == null) {
            return Answer.failed("expired");
        }
        String code = PhoneNumber.digits(typed);
        if (!code.matches("[0-9]{4,8}")) {
            return Answer.failed("invalid_code");
        }
        Answer answer = api.verify(request, code);
        if (answer.ok() && !PhoneNumber.digits(answer.phone()).equals(phone())) {
            forget();
            return Answer.failed("expired");
        }
        switch (answer.error()) {
            case "too_many_attempts", "expired", "already_resolved", "not_found" -> forget();
            default -> { }
        }
        return answer;
    }

    /** Drops the code but keeps the count of codes sent. */
    void forget() {
        session.removeAuthNote(name + REQUEST);
        session.removeAuthNote(name + PHONE);
        session.removeAuthNote(name + UNTIL);
    }
}
