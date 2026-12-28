package com.arabybot.keycloak;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Set;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.entity.ContentType;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;

/**
 * ArabyBot's one-time-code API: send a code, check a code.
 * The code is made, sent and compared there; Keycloak never sees the right one.
 */
final class OtpApi {

    static final String DEFAULT_BASE_URL = "https://app.arabybot.com";

    /** No answer, or an answer that is not the API's. */
    static final String UNREACHABLE = "unreachable";

    /** The languages ArabyBot has its message in. In any other, the message goes out in the one chosen in the OTP app. */
    private static final Set<String> LANGUAGES = Set.of("ar", "en", "fr");

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final RequestConfig LIMITS = RequestConfig.custom()
            .setConnectTimeout(5_000)
            .setConnectionRequestTimeout(5_000)
            .setSocketTimeout(20_000)
            .setRedirectsEnabled(false)
            .build();

    private final CloseableHttpClient http;
    private final String baseUrl;
    private final String publicKey;
    private final String secret;

    OtpApi(CloseableHttpClient http, String baseUrl, String publicKey, String secret) {
        this.http = http;
        this.baseUrl = baseUrl;
        this.publicKey = publicKey;
        this.secret = secret;
    }

    Answer send(String phone, String language) {
        ObjectNode request = JSON.createObjectNode().put("phone", phone);
        if (LANGUAGES.contains(language)) {
            request.put("lang", language);
        }
        return call("/wa_otp_api/send", request);
    }

    Answer verify(String requestId, String code) {
        return call("/wa_otp_api/verify", JSON.createObjectNode().put("request_id", requestId).put("code", code));
    }

    private Answer call(String path, ObjectNode fields) {
        try {
            byte[] body = JSON.writeValueAsBytes(fields);
            HttpPost request = new HttpPost(baseUrl + path);
            request.setConfig(LIMITS);
            request.setHeader("Accept", "application/json");
            request.setHeader("User-Agent", "arabybot-keycloak/1.1.0");
            request.setHeader("X-Public-Key", publicKey);
            if (secret != null && !secret.isBlank()) {
                request.setHeader("X-Signature", "sha256=" + sign(body, secret));
            }
            request.setEntity(new ByteArrayEntity(body, ContentType.APPLICATION_JSON));
            try (CloseableHttpResponse response = http.execute(request)) {
                HttpEntity entity = response.getEntity();
                return read(entity == null ? "" : EntityUtils.toString(entity, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            return Answer.failed(UNREACHABLE);
        }
    }

    static Answer read(String body) {
        JsonNode json;
        try {
            json = JSON.readTree(body);
        } catch (IOException e) {
            return Answer.failed(UNREACHABLE);
        }
        if (json == null || !json.isObject()) {
            return Answer.failed(UNREACHABLE);
        }
        boolean ok = json.path("success").asBoolean(false);
        return new Answer(ok,
                ok ? "" : json.path("error_code").asText(UNREACHABLE),
                json.path("request_id").asText(""),
                json.path("phone").asText(""),
                json.path("expires_in").asInt(300),
                json.path("retry_after").asInt(60));
    }

    static String sign(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is missing from this Java", e);
        }
    }

    /** @param error the API's error_code, empty when the call worked */
    record Answer(boolean ok, String error, String requestId, String phone, int expiresIn, int retryAfter) {

        static Answer failed(String error) {
            return new Answer(false, error, "", "", 0, 60);
        }
    }
}
