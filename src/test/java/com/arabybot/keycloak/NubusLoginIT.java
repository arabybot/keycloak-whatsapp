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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.resource.AuthenticationManagementResource;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.common.util.MultivaluedHashMap;
import org.keycloak.representations.idm.AuthenticationExecutionInfoRepresentation;
import org.keycloak.representations.idm.AuthenticatorConfigRepresentation;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.ComponentRepresentation;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.RequiredActionProviderSimpleRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * Logs in through the Keycloak that comes with Univention Nubus. The realm, the read-only LDAP directory and the flow
 * for one group are set up with the values that "univention-keycloak init" and "univention-keycloak 2fa enable" use.
 */
@EnabledIfSystemProperty(named = "nubus.image", matches = ".+")
class NubusLoginIT {

    private static final String REALM = "ucs";
    private static final String PASSWORD = "univention";
    private static final String BASE = "dc=example,dc=org";
    private static final String ROLE = "2FA role";
    private static final String GROUP = "Domain Admins";
    private static final String THEIRS = "2fa-browser";
    private static final String OURS = "whatsapp-2fa";

    private static Network network;
    private static GenericContainer<?> ldap;
    private static StubArabyBot arabyBot;
    private static KeycloakContainer keycloak;
    private static RealmResource realm;
    private static ComponentRepresentation directory;

    @BeforeAll
    static void start() throws Exception {
        network = Network.newNetwork();
        ldap = new GenericContainer<>("osixia/openldap:1.5.0")
                .withNetwork(network).withNetworkAliases("ldap")
                .withEnv("LDAP_DOMAIN", "example.org").withEnv("LDAP_ADMIN_PASSWORD", PASSWORD).withEnv("LDAP_TLS", "false")
                .withExposedPorts(389)
                .waitingFor(Wait.forLogMessage(".*slapd starting.*", 1));
        ldap.start();
        StringBuilder entries = new StringBuilder("dn: cn=users," + BASE + "\nobjectClass: organizationalRole\ncn: users\n\n"
                + "dn: cn=groups," + BASE + "\nobjectClass: organizationalRole\ncn: groups\n\n");
        for (String uid : List.of("anna", "arab", "berta", "carla")) {
            entries.append("dn: uid=").append(uid).append(",cn=users,").append(BASE)
                    .append("\nobjectClass: inetOrgPerson\nuid: ").append(uid).append("\ncn: ").append(uid)
                    .append("\nsn: Muster\ngivenName: ").append(uid).append("\nmail: ").append(uid)
                    .append("@example.org\nuserPassword: ").append(PASSWORD).append("\n\n");
        }
        entries.append("dn: cn=" + GROUP + ",cn=groups," + BASE + "\nobjectClass: posixGroup\ncn: " + GROUP
                + "\ngidNumber: 5000\nmemberUid: anna\nmemberUid: arab\nmemberUid: carla\n");
        ldap.copyFileToContainer(org.testcontainers.images.builder.Transferable.of(entries.toString()), "/tmp/people.ldif");
        var added = ldap.execInContainer("ldapadd", "-x", "-H", "ldap://localhost", "-D", "cn=admin," + BASE, "-w", PASSWORD,
                "-f", "/tmp/people.ldif");
        assertEquals(0, added.getExitCode(), added.getStderr());

        arabyBot = new StubArabyBot();
        Testcontainers.exposeHostPorts(arabyBot.port());
        keycloak = new KeycloakContainer(System.getProperty("nubus.image"))
                .withNetwork(network)
                .withAccessToHost(true)
                .withProviderLibsFrom(List.of(new File(System.getProperty("extension.jar"))))
                .withEnv("KC_SPI_AUTHENTICATOR__ARABYBOT_WHATSAPP_OTP__BASE_URL",
                        "http://host.testcontainers.internal:" + arabyBot.port());
        keycloak.start();
        setUpRealm();
        setUpGroupFlow();
        addWhatsApp();
    }

    @AfterAll
    static void stop() {
        if (keycloak != null) {
            keycloak.stop();
        }
        if (arabyBot != null) {
            arabyBot.close();
        }
        if (ldap != null) {
            ldap.stop();
        }
    }

    private static MultivaluedHashMap<String, String> settings(String... pairs) {
        MultivaluedHashMap<String, String> all = new MultivaluedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            all.putSingle(pairs[i], pairs[i + 1]);
        }
        return all;
    }

    private static void setUpRealm() {
        RealmRepresentation ucs = new RealmRepresentation();
        ucs.setRealm(REALM);
        ucs.setId(REALM);
        ucs.setEnabled(true);
        ucs.setLoginTheme("UCS");
        ucs.setInternationalizationEnabled(true);
        ucs.setSupportedLocales(Set.of("en", "de", "fr", "ar"));
        ucs.setDefaultLocale("de");
        keycloak.getKeycloakAdminClient().realms().create(ucs);
        realm = keycloak.getKeycloakAdminClient().realm(REALM);

        directory = new ComponentRepresentation();
        directory.setName("ldap-provider");
        directory.setProviderId("ldap");
        directory.setProviderType("org.keycloak.storage.UserStorageProvider");
        directory.setParentId(realm.toRepresentation().getId());
        directory.setConfig(settings("pagination", "true", "fullSyncPeriod", "-1", "startTls", "false",
                "connectionPooling", "true", "usersDn", BASE, "cachePolicy", "MAX_LIFESPAN", "maxLifespan", "300000",
                "useKerberosForPasswordAuthentication", "false", "importEnabled", "false", "enabled", "true",
                "bindCredential", PASSWORD, "bindDn", "cn=admin," + BASE, "changedSyncPeriod", "-1",
                "usernameLDAPAttribute", "uid", "vendor", "other", "uuidLDAPAttribute", "entryUUID",
                "allowKerberosAuthentication", "false", "connectionUrl", "ldap://ldap:389", "syncRegistrations", "false",
                "authType", "simple", "debug", "false", "searchScope", "2", "useTruststoreSpi", "never",
                "usePasswordModifyExtendedOp", "true", "trustEmail", "false", "priority", "0", "userObjectClasses", "person",
                "rdnLDAPAttribute", "uid", "editMode", "READ_ONLY", "validatePasswordPolicy", "false",
                "batchSizeForSync", "1000", "customUserSearchFilter", "(uid=*)"));
        directory.setId(CreatedResponseUtil.getCreatedId(realm.components().add(directory)));

        ComponentRepresentation groups = new ComponentRepresentation();
        groups.setName("univention-groups");
        groups.setProviderId("group-ldap-mapper");
        groups.setProviderType("org.keycloak.storage.ldap.mappers.LDAPStorageMapper");
        groups.setParentId(directory.getId());
        groups.setConfig(settings("membership.attribute.type", "UID", "group.name.ldap.attribute", "cn",
                "preserve.group.inheritance", "false", "membership.user.ldap.attribute", "uid",
                "groups.dn", "cn=groups," + BASE, "mode", "READ_ONLY",
                "user.roles.retrieve.strategy", "LOAD_GROUPS_BY_MEMBER_ATTRIBUTE", "ignore.missing.groups", "false",
                "membership.ldap.attribute", "memberUid", "memberof.ldap.attribute", "memberOf",
                "group.object.classes", "posixGroup", "groups.path", "/", "drop.non.existing.groups.during.sync", "false"));
        String mapper = CreatedResponseUtil.getCreatedId(realm.components().add(groups));
        realm.userStorage().syncMapperData(directory.getId(), mapper, "fedToKeycloak");

        RoleRepresentation role = new RoleRepresentation();
        role.setName(ROLE);
        realm.roles().create(role);
        GroupRepresentation admins = realm.groups().groups(GROUP, 0, 1).get(0);
        realm.groups().group(admins.getId()).roles().realmLevel().add(List.of(realm.roles().get(ROLE).toRepresentation()));

        ClientRepresentation app = new ClientRepresentation();
        app.setClientId("app");
        app.setPublicClient(true);
        app.setRedirectUris(List.of(KeycloakLoginIT.APP));
        realm.clients().create(app).close();
    }

    private static AuthenticationExecutionInfoRepresentation row(String flow, String provider) {
        return realm.flows().getExecutions(flow).stream().filter(row -> provider.equals(row.getProviderId()))
                .reduce((first, last) -> last).orElseThrow(() -> new AssertionError(provider + " is not in " + flow));
    }

    private static String conditionalPart(String flow) {
        return realm.flows().getExecutions(flow).stream().map(AuthenticationExecutionInfoRepresentation::getDisplayName)
                .filter(name -> name != null && name.endsWith("Browser - Conditional 2FA")).findFirst().orElseThrow();
    }

    private static void set(String flow, String provider, String requirement) {
        AuthenticationExecutionInfoRepresentation row = row(flow, provider);
        row.setRequirement(requirement);
        realm.flows().updateExecutions(flow, row);
    }

    /** What "univention-keycloak 2fa enable" leaves behind: a code from an app, for the members of one group. */
    private static void setUpGroupFlow() {
        AuthenticationManagementResource flows = realm.flows();
        flows.copy("browser", Map.of("newName", THEIRS)).close();
        flows.addExecution(conditionalPart(THEIRS), new HashMap<>(Map.of("provider", "conditional-user-role")));
        set(THEIRS, "conditional-user-role", "REQUIRED");
        set(THEIRS, "auth-otp-form", "REQUIRED");
        set(THEIRS, "conditional-user-configured", "DISABLED");
        AuthenticatorConfigRepresentation config = new AuthenticatorConfigRepresentation();
        config.setAlias("2fa-role-mapping");
        config.setConfig(Map.of("condUserRole", ROLE, "negate", ""));
        flows.newExecutionConfig(row(THEIRS, "conditional-user-role").getId(), config).close();
    }

    /** The steps of our guide: duplicate that flow, switch the app's code off, add WhatsApp, bind the copy. */
    private static void addWhatsApp() {
        AuthenticationManagementResource flows = realm.flows();
        flows.copy(THEIRS, Map.of("newName", OURS)).close();
        set(OURS, "auth-otp-form", "DISABLED");
        flows.addExecution(conditionalPart(OURS), Map.of("provider", WhatsAppAuthenticatorFactory.ID));
        set(OURS, WhatsAppAuthenticatorFactory.ID, "REQUIRED");
        AuthenticatorConfigRepresentation keys = new AuthenticatorConfigRepresentation();
        keys.setAlias("arabybot");
        keys.setConfig(Map.of(WhatsAppAuthenticatorFactory.PUBLIC_KEY, StubArabyBot.PUBLIC_KEY,
                WhatsAppAuthenticatorFactory.SECRET, StubArabyBot.SECRET, WhatsAppAuthenticatorFactory.COUNTRY_CODE, "49"));
        flows.newExecutionConfig(row(OURS, WhatsAppAuthenticatorFactory.ID).getId(), keys).close();
        RequiredActionProviderSimpleRepresentation action = flows.getUnregisteredRequiredActions().stream()
                .filter(candidate -> WhatsAppSetupAction.ID.equals(candidate.getProviderId())).findFirst().orElseThrow();
        flows.registerRequiredAction(action);
        RealmRepresentation update = realm.toRepresentation();
        update.setBrowserFlow(OURS);
        realm.update(update);
        realm.flows().getExecutions(OURS).forEach(row -> System.out.println("ROW " + "  ".repeat(row.getLevel())
                + row.getDisplayName() + " | " + row.getRequirement() + (row.getAuthenticationConfig() == null ? "" : " | has settings")));
    }

    @BeforeEach
    void clean() {
        arabyBot.sentTo.clear();
        arabyBot.languages.clear();
        arabyBot.refused.clear();
    }

    private static String signIn(Browser browser, String user, String language) {
        browser.open(keycloak.getAuthServerUrl() + "/realms/" + REALM + "/protocol/openid-connect/auth"
                + "?client_id=app&response_type=code&scope=openid&redirect_uri=" + KeycloakLoginIT.APP + "&ui_locales=" + language);
        return browser.submit("username", user, "password", PASSWORD);
    }

    private static void assertSignedIn(Browser browser) {
        assertTrue(String.valueOf(browser.address()).startsWith(KeycloakLoginIT.APP + "?"), "ended on " + browser.address());
        assertTrue(browser.address().getQuery().contains("code="), "no login code came back");
    }

    private static long numbers(String user) {
        UserRepresentation person = realm.users().searchByUsername(user, true).get(0);
        return realm.users().get(person.getId()).credentials().stream().map(CredentialRepresentation::getType)
                .filter(WhatsAppCredentialModel.TYPE::equals).count();
    }

    private static String keep(String name, String page) throws IOException {
        Path folder = Files.createDirectories(Path.of("target", "pages"));
        Files.write(folder.resolve("nubus-" + name + ".html"), page.getBytes(StandardCharsets.UTF_8));
        return page;
    }

    @ParameterizedTest
    @CsvSource({"anna,false", "carla,true"})
    void asksAMemberOfTheGroup(String user, String imported) throws IOException {
        directory = realm.components().component(directory.getId()).toRepresentation();
        directory.getConfig().putSingle("importEnabled", imported);
        realm.components().component(directory.getId()).update(directory);

        Browser first = new Browser();
        String page = keep(imported + "-phone", signIn(first, user, "de"));
        assertTrue(page.contains("WhatsApp-Nummer hinzufügen"), page);
        page = keep(imported + "-code", first.submit("phone", "0151 23456789"));
        assertTrue(page.contains("Code aus WhatsApp eingeben"), page);
        assertEquals(List.of("4915123456789"), arabyBot.sentTo);
        page = keep(imported + "-wrong", first.submit("code", "000000"));
        assertTrue(page.contains("Dieser Code ist nicht richtig"), page);
        first.submit("code", StubArabyBot.RIGHT_CODE);
        assertSignedIn(first);
        assertEquals(1, numbers(user), "the number is stored for a user who lives in LDAP");

        Browser second = new Browser();
        page = keep(imported + "-again", signIn(second, user, "de"));
        assertTrue(page.contains("Wir haben einen Code per WhatsApp gesendet an"), page);
        second.submit("code", StubArabyBot.RIGHT_CODE);
        assertSignedIn(second);
        assertEquals(List.of("", ""), arabyBot.languages, "there is no German message, so the OTP app's language counts");
    }

    @Test
    void leavesEverybodyElseAlone() {
        Browser browser = new Browser();
        String page = signIn(browser, "berta", "de");
        assertFalse(page.contains("WhatsApp"), page);
        assertSignedIn(browser);
        assertTrue(arabyBot.sentTo.isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"en,Add your WhatsApp number,Enter the code from WhatsApp", "ar,أضف رقمك على واتساب,أدخل الرمز الذي وصلك على واتساب"})
    void speaksOtherLanguages(String language, String numberPage, String codePage) throws IOException {
        Browser browser = new Browser();
        String page = keep(language + "-phone", signIn(browser, "arab", language));
        assertTrue(page.contains(numberPage), page);
        page = keep(language + "-code", browser.submit("phone", "+4915123456789"));
        assertTrue(page.contains(codePage), page);
        assertEquals(List.of(language), arabyBot.languages);
    }
}
