package com.arabybot.keycloak;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Just enough of a browser to walk through login pages: cookies, redirects and one form per page. */
final class Browser {

    private static final Pattern FORM_ACTION = Pattern.compile("<form[^>]*\\saction=\"([^\"]+)\"");
    private static final Pattern ADDRESS_BAR = Pattern.compile("history\\.replaceState\\([^;]*\"(http[^\"]+)\"\\)");

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    /** Every cookie comes from the one server and is for the one realm, so a name is enough to tell them apart. */
    private final Map<String, String> cookies = new TreeMap<>();

    private String page = "";
    private URI address;

    String open(String url) {
        return go(HttpRequest.newBuilder(URI.create(url)).GET());
    }

    /** Opens what the page put in the address bar, which is what a real browser loads again. */
    String reload() {
        Matcher shown = ADDRESS_BAR.matcher(page);
        if (!shown.find()) {
            throw new AssertionError("This page does not set its address:\n" + page);
        }
        return open(shown.group(1));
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
                .POST(BodyPublishers.ofString(body.toString())));
    }

    /** The address the login ended on, once it has left Keycloak. */
    URI address() {
        return address;
    }

    private String go(HttpRequest.Builder unsent) {
        if (!cookies.isEmpty()) {
            StringJoiner all = new StringJoiner("; ");
            cookies.forEach((name, value) -> all.add(name + "=" + value));
            unsent.header("Cookie", all.toString());
        }
        HttpRequest request = unsent.build();
        try {
            HttpResponse<String> response = http.send(request, BodyHandlers.ofString());
            response.headers().allValues("Set-Cookie").forEach(this::keep);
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
            return go(HttpRequest.newBuilder(address).GET());
        } catch (IOException e) {
            throw new AssertionError(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private void keep(String cookie) {
        String pair = cookie.split(";", 2)[0];
        String name = pair.substring(0, pair.indexOf('='));
        String value = pair.substring(pair.indexOf('=') + 1);
        if (value.isEmpty() || cookie.toLowerCase(Locale.ROOT).contains("max-age=0")) {
            cookies.remove(name);
        } else {
            cookies.put(name, value);
        }
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
