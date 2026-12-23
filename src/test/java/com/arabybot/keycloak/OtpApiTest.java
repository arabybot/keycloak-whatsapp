package com.arabybot.keycloak;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.arabybot.keycloak.OtpApi.Answer;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OtpApiTest {

    @Test
    void readsASentCode() {
        Answer answer = OtpApi.read("{\"success\":true,\"request_id\":\"r-1\",\"expires_in\":120}");
        assertTrue(answer.ok());
        assertEquals("r-1", answer.requestId());
        assertEquals(120, answer.expiresIn());
    }

    @Test
    void readsARefusal() {
        Answer answer = OtpApi.read("{\"success\":false,\"error_code\":\"cooldown\",\"retry_after\":42}");
        assertFalse(answer.ok());
        assertEquals("cooldown", answer.error());
        assertEquals(42, answer.retryAfter());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<html>502</html>", "[]", "null", "{}"})
    void treatsAnythingElseAsNoAnswer(String body) {
        assertEquals(OtpApi.UNREACHABLE, OtpApi.read(body).error());
    }

    /** The known answer from RFC 4231, test case 2. */
    @Test
    void signsLikeTheStandardSays() {
        assertEquals("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
                OtpApi.sign("what do ya want for nothing?".getBytes(StandardCharsets.UTF_8), "Jefe"));
    }

    @Test
    void writesTheWaitAsMinutesAndSeconds() {
        assertEquals("0:42", CodePage.minutesAndSeconds(42));
        assertEquals("15:00", CodePage.minutesAndSeconds(900));
    }
}
