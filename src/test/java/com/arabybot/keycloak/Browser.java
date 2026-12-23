package com.arabybot.keycloak;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Just enough of a browser to walk through login pages: cookies, redirects and one form per page. */
final class Browser {

    private static final Pattern FORM_ACTION = Pattern.compile("<form[^>]*\\saction=\"([^\"]+)\"");

    private final HttpClient http = HttpClient.newBuilder()
            .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private String page = "";
    private URI address;

    String open(String url) {
        return go(HttpRequest.newBuilder(URI.create(url)).GET().build());
    }

    String reload() {
        return open(address.toString());
    }

    /** Sends the form on the page with these names and values, in pairs. */
    String submit(String... fields) {
        Matcher form = FORM_ACTION.matcher(page);
        if (!form.find()) {
            throw new AssertionError("No form on this page:\n" + page);
        }
        StringJoiner body = new StringJoiner("&");
        for (int i = 0; i < fields.length; i += 2) {
            body.add(encode(fields[i]) + "=" + encode(fields[i + 1]));
        }
        return go(HttpRequest.newBuilder(URI.create(form.group(1).replace("&amp;", "&")))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(BodyPublishers.ofString(body.toString()))
                .build());
    }

    /** The address the login ended on, once it has left Keycloak. */
    URI address() {
        return address;
    }

    private String go(HttpRequest request) {
        try {
            HttpResponse<String> response = http.send(request, BodyHandlers.ofString());
            address = request.uri();
            String next = response.headers().firstValue("Location").orElse(null);
            if (next == null) {
                page = response.body();
                return page;
            }
            address = request.uri().resolve(next);
            if (address.toString().startsWith(KeycloakLoginIT.APP)) {
                page = "";
                return page;
            }
            return go(HttpRequest.newBuilder(address).GET().build());
        } catch (IOException e) {
            throw new AssertionError(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
