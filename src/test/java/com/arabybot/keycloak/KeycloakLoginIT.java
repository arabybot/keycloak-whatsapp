package com.arabybot.keycloak;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dasniko.testcontainers.keycloak.KeycloakContainer;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.AuthenticationManagementResource;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.AuthenticationExecutionInfoRepresentation;
import org.keycloak.representations.idm.AuthenticatorConfigRepresentation;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.RequiredActionProviderSimpleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.testcontainers.Testcontainers;

/** Logs people in through a real Keycloak with the built jar inside, against a stand-in for ArabyBot. */
class KeycloakLoginIT {

    static final String APP = "http://localhost:9999/signed-in";

    private static final String REALM = "shop";
    private static final String PASSWORD = "a-password-for-tests";
    private static final String FLOW = "browser with WhatsApp";

    private static StubArabyBot arabyBot;
    private static KeycloakContainer keycloak;
    private static RealmResource realm;

    private String user;

    @BeforeAll
    static void start() throws IOException {
        arabyBot = new StubArabyBot();
        Testcontainers.exposeHostPorts(arabyBot.port());
        String address = "http://host.testcontainers.internal:" + arabyBot.port();
        keycloak = new KeycloakContainer(System.getProperty("keycloak.image"))
                .withAccessToHost(true)
                .withProviderLibsFrom(List.of(new File(System.getProperty("extension.jar"))))
                // The two spellings are for releases before and after 26.3.
                .withEnv("KC_SPI_AUTHENTICATOR_ARABYBOT_WHATSAPP_OTP_BASE_URL", address)
                .withEnv("KC_SPI_AUTHENTICATOR__ARABYBOT_WHATSAPP_OTP__BASE_URL", address);
        keycloak.start();
        setUpRealm(keycloak.getKeycloakAdminClient());
    }

    @AfterAll
    static void stop() {
        if (keycloak != null) {
            keycloak.stop();
        }
        arabyBot.close();
    }

    /** The same steps the readme gives, done through the admin API. */
    private static void setUpRealm(Keycloak admin) {
        RealmRepresentation shop = new RealmRepresentation();
        shop.setRealm(REALM);
        shop.setEnabled(true);
        shop.setInternationalizationEnabled(true);
        shop.setSupportedLocales(Set.of("en", "ar", "de", "fr"));
        shop.setDefaultLocale("en");
        admin.realms().create(shop);
        realm = admin.realm(REALM);

        AuthenticationManagementResource flows = realm.flows();
        flows.copy("browser", Map.of("newName", FLOW)).close();
        flows.addExecution(FLOW + " forms", Map.of("provider", WhatsAppAuthenticatorFactory.ID));
        AuthenticationExecutionInfoRepresentation step = flows.getExecutions(FLOW).stream()
                .filter(execution -> WhatsAppAuthenticatorFactory.ID.equals(execution.getProviderId()))
                .findFirst().orElseThrow();
        step.setRequirement("REQUIRED");
        flows.updateExecutions(FLOW, step);
        AuthenticatorConfigRepresentation config = new AuthenticatorConfigRepresentation();
        config.setAlias("arabybot");
        config.setConfig(Map.of(
                WhatsAppAuthenticatorFactory.PUBLIC_KEY, StubArabyBot.PUBLIC_KEY,
                WhatsAppAuthenticatorFactory.SECRET, StubArabyBot.SECRET,
                WhatsAppAuthenticatorFactory.COUNTRY_CODE, "20"));
        flows.newExecutionConfig(step.getId(), config).close();
        RequiredActionProviderSimpleRepresentation action = flows.getUnregisteredRequiredActions().stream()
                .filter(candidate -> WhatsAppSetupAction.ID.equals(candidate.getProviderId()))
                .findFirst().orElseThrow();
        flows.registerRequiredAction(action);

        RealmRepresentation update = realm.toRepresentation();
        update.setBrowserFlow(FLOW);
        realm.update(update);

        ClientRepresentation app = new ClientRepresentation();
        app.setClientId("app");
        app.setPublicClient(true);
        app.setRedirectUris(List.of(APP));
        realm.clients().create(app).close();
    }

    @BeforeEach
    void newUser() {
        arabyBot.sentTo.clear();
        arabyBot.languages.clear();
        arabyBot.refused.clear();
        arabyBot.nextSendError = null;
        user = "user-" + UUID.randomUUID();
        UserRepresentation person = new UserRepresentation();
        person.setUsername(user);
        person.setEmail(user + "@example.com");
        person.setEmailVerified(true);
        person.setFirstName("Test");
        person.setLastName("Person");
        person.setEnabled(true);
        CredentialRepresentation password = new CredentialRepresentation();
        password.setType(CredentialRepresentation.PASSWORD);
        password.setValue(PASSWORD);
        password.setTemporary(false);
        person.setCredentials(List.of(password));
        realm.users().create(person).close();
    }

    private String signIn(Browser browser, String language) {
        browser.open(keycloak.getAuthServerUrl() + "/realms/" + REALM + "/protocol/openid-connect/auth"
                + "?client_id=app&response_type=code&scope=openid&redirect_uri=" + APP + "&ui_locales=" + language);
        return browser.submit("username", user, "password", PASSWORD);
    }

    private void addNumber(String typed) {
        Browser browser = new Browser();
        signIn(browser, "en");
        browser.submit("phone", typed);
        browser.submit("code", StubArabyBot.RIGHT_CODE);
        assertSignedIn(browser);
        arabyBot.sentTo.clear();
        arabyBot.languages.clear();
    }

    private static void assertSignedIn(Browser browser) {
        assertTrue(browser.address().toString().startsWith(APP + "?"), "ended on " + browser.address());
        assertTrue(browser.address().getQuery().contains("code="), "no login code came back");
    }

    private static void assertShows(String page, String text) {
        assertTrue(page.contains(text), "the page does not say \"" + text + "\":\n" + page);
    }

    private List<CredentialRepresentation> numbers() {
        String id = realm.users().searchByUsername(user, true).get(0).getId();
        return realm.users().get(id).credentials().stream()
                .filter(credential -> WhatsAppCredentialModel.TYPE.equals(credential.getType()))
                .toList();
    }

    @Test
    void addsANumberOnceAndAsksForACodeEveryTime() {
        Browser first = new Browser();
        assertShows(signIn(first, "en"), "Add your WhatsApp number");
        assertTrue(arabyBot.sentTo.isEmpty(), "nothing is sent before a number is typed");

        String page = first.submit("phone", "0100 123 4567");
        assertShows(page, "Enter the code from WhatsApp");
        assertShows(page, "••••\u00a04567");
        assertFalse(page.contains("201001234567"), "the page never shows the whole number");
        assertFalse(page.contains("request-"), "the page never shows the request id");
        assertEquals(List.of("201001234567"), arabyBot.sentTo);
        assertTrue(numbers().isEmpty(), "the number is not saved before the code comes back");

        assertShows(first.submit("code", "000000"), "This code is not right");
        first.submit("code", "٤٨٢٩١٣");
        assertSignedIn(first);
        assertEquals(1, numbers().size());

        Browser second = new Browser();
        page = signIn(second, "en");
        assertShows(page, "Enter the code from WhatsApp");
        assertFalse(page.contains("Use another number"), "a login cannot move to another number");
        assertEquals(2, arabyBot.sentTo.size());
        second.submit("code", StubArabyBot.RIGHT_CODE);
        assertSignedIn(second);
        assertEquals(List.of(), arabyBot.refused.stream().filter(error -> !"invalid_code".equals(error)).toList());
    }

    @Test
    void aLoginCannotSwapTheNumber() {
        addNumber("+201001234567");
        Browser browser = new Browser();
        signIn(browser, "en");
        String page = browser.submit("phone", "+966501234567", "change", "true");
        assertShows(page, "This code is not right");
        assertEquals(List.of("201001234567"), arabyBot.sentTo);
        assertEquals(1, numbers().size());
    }

    @Test
    void doesNotSendAgainWhenThePageIsReloaded() {
        addNumber("+201001234567");
        Browser browser = new Browser();
        signIn(browser, "en");
        assertShows(browser.reload(), "Enter the code from WhatsApp");
        assertEquals(1, arabyBot.sentTo.size());
        browser.submit("code", StubArabyBot.RIGHT_CODE);
        assertSignedIn(browser);
    }

    @Test
    void stopsACodeAfterTooManyTriesAndSendsAnother() {
        addNumber("+201001234567");
        Browser browser = new Browser();
        signIn(browser, "en");
        for (int i = 0; i < 3; i++) {
            assertShows(browser.submit("code", "111111"), "This code is not right");
        }
        String page = browser.submit("code", StubArabyBot.RIGHT_CODE);
        assertShows(page, "This code no longer works");
        assertFalse(page.contains("name=\"code\""), "there is no code to type any more");
        page = browser.submit("resend", "true");
        assertShows(page, "We sent a code on WhatsApp to");
        browser.submit("code", StubArabyBot.RIGHT_CODE);
        assertSignedIn(browser);
    }

    @Test
    void sendsAtMostFiveCodesInOneLogin() {
        addNumber("+201001234567");
        Browser browser = new Browser();
        signIn(browser, "en");
        for (int i = 0; i < 4; i++) {
            browser.submit("resend", "true");
        }
        assertShows(browser.submit("resend", "true"), "You asked for too many codes");
        assertEquals(5, arabyBot.sentTo.size());
    }

    @Test
    void saysHowLongToWait() {
        addNumber("+201001234567");
        Browser browser = new Browser();
        signIn(browser, "en");
        arabyBot.nextSendError = "cooldown";
        assertShows(browser.submit("resend", "true"), "You can ask for another in 0:42");
        browser.submit("code", StubArabyBot.RIGHT_CODE);
        assertSignedIn(browser);
    }

    @Test
    void doesNotLetAnyoneInWhenTheCodeCannotBeSent() {
        addNumber("+201001234567");
        arabyBot.nextSendError = "insufficient_balance";
        Browser browser = new Browser();
        String page = signIn(browser, "en");
        assertShows(page, "We could not send the code");
        assertFalse(browser.address().toString().startsWith(APP));
        assertShows(browser.submit("code", StubArabyBot.RIGHT_CODE), "This code no longer works");
        browser.submit("resend", "true");
        browser.submit("code", StubArabyBot.RIGHT_CODE);
        assertSignedIn(browser);
    }

    @Test
    void refusesANumberThatIsNotOne() {
        Browser browser = new Browser();
        signIn(browser, "en");
        String page = browser.submit("phone", "\"><script>alert(1)</script>");
        assertShows(page, "This number does not look right");
        assertFalse(page.contains("<script>alert(1)"), "what was typed is shown as text");
        assertTrue(arabyBot.sentTo.isEmpty());
    }

    @Test
    void letsAPersonFixTheNumberBeforeItIsSaved() {
        Browser browser = new Browser();
        signIn(browser, "en");
        browser.submit("phone", "+201001234567");
        assertShows(browser.submit("change", "true"), "Add your WhatsApp number");
        browser.submit("phone", "+966501234567");
        browser.submit("code", StubArabyBot.RIGHT_CODE);
        assertSignedIn(browser);
        assertTrue(numbers().get(0).getCredentialData().contains("966501234567"));
    }

    @Test
    void locksOutSomebodyWhoKeepsGuessing() throws InterruptedException {
        RealmRepresentation settings = realm.toRepresentation();
        settings.setBruteForceProtected(true);
        settings.setFailureFactor(2);
        settings.setQuickLoginCheckMilliSeconds(0L);
        realm.update(settings);
        try {
            addNumber("+201001234567");
            Browser browser = new Browser();
            signIn(browser, "en");
            browser.submit("code", "111111");
            browser.submit("code", "111111");
            waitUntilLocked();
            assertShows(browser.submit("code", StubArabyBot.RIGHT_CODE), "This code is not right");
            assertFalse(browser.address().toString().startsWith(APP), "the right code does not open a locked account");
        } finally {
            settings.setBruteForceProtected(false);
            realm.update(settings);
        }
    }

    /** Keycloak counts failures in the background, a moment after the answer. */
    private void waitUntilLocked() throws InterruptedException {
        String id = realm.users().searchByUsername(user, true).get(0).getId();
        for (int i = 0; i < 100; i++) {
            if (Boolean.TRUE.equals(realm.attackDetection().bruteForceUserStatus(id).get("disabled"))) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Keycloak never locked the account");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ar", "de", "fr"})
    void speaksTheLanguageOfTheLogin(String language) {
        addNumber("+201001234567");
        String page = signIn(new Browser(), language);
        assertShows(page, switch (language) {
            case "ar" -> "أدخل الرمز الذي وصلك على واتساب";
            case "de" -> "Code aus WhatsApp eingeben";
            default -> "Saisissez le code reçu sur WhatsApp";
        });
        assertEquals(List.of("de".equals(language) ? "" : language), arabyBot.languages);
    }

    @ParameterizedTest
    @ValueSource(strings = {"keycloak", "keycloak.v2"})
    void drawsBothLoginThemes(String theme) throws IOException {
        RealmRepresentation settings = realm.toRepresentation();
        settings.setLoginTheme(theme);
        realm.update(settings);
        try {
            Browser browser = new Browser();
            keep(theme + "-phone", signIn(browser, "en"));
            String page = keep(theme + "-code", browser.submit("phone", "+201001234567"));
            assertShows(page, "autocomplete=\"one-time-code\"");
            keep(theme + "-wrong", browser.submit("code", "000000"));
            keep(theme + "-arabic", signIn(new Browser(), "ar"));
        } finally {
            settings.setLoginTheme("");
            realm.update(settings);
        }
    }

    /** Saves the page so that a person can open it and look. */
    private static String keep(String name, String page) throws IOException {
        Path folder = Files.createDirectories(Path.of("target", "pages"));
        Files.write(folder.resolve(name + ".html"), page.getBytes(StandardCharsets.UTF_8));
        return page;
    }
}
