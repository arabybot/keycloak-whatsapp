# WhatsApp codes for Keycloak

[![Test](https://github.com/arabybot/keycloak-whatsapp/actions/workflows/test.yml/badge.svg)](https://github.com/arabybot/keycloak-whatsapp/actions/workflows/test.yml)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

A second login step for [Keycloak](https://www.keycloak.org): after the password, the user gets a one-time code on WhatsApp and types it in. The first time, Keycloak asks for the number and saves it only after a code sent there comes back.

![The step on Keycloak's login page: the number, and the code page in Arabic](docs/login-pages.png)

The codes are made, sent and checked by [ArabyBot](https://arabybot.com) over the official WhatsApp Business API, from your own number or from ArabyBot's shared sender. [The integration's page](https://arabybot.com/integrations/keycloak?lang=en) walks through the set-up in English, Arabic and French.

## What you need

- Keycloak 26.2 or newer. Every change is tested by logging in through 26.2, 26.4, 26.6 and 26.8.
- An ArabyBot account with an OTP app in it. The app gives you a public key (`ab_otp_…`) and a secret (`sk_otp_…`). On the shared sender there is no monthly fee and no Meta account to set up: you top up a balance and pay [a flat price for each code that arrives](https://arabybot.com/services/whatsapp-otp-shared-number?lang=en). From your own number, a plan carries the codes and each costs Meta's authentication rate for the user's country. [A comparison of WhatsApp OTP providers](https://arabybot.com/guides/whatsapp-otp-providers?lang=en) sets the prices side by side.

## Install

Download `keycloak-whatsapp-otp-1.1.0.jar` from [the latest release](https://github.com/arabybot/keycloak-whatsapp/releases/latest), put it in Keycloak's `providers` folder, and restart. If you run an optimized build, run `kc.sh build` first.

In a container:

```dockerfile
FROM quay.io/keycloak/keycloak:26.8 AS build
ADD --chown=keycloak:keycloak https://github.com/arabybot/keycloak-whatsapp/releases/download/v1.1.0/keycloak-whatsapp-otp-1.1.0.jar /opt/keycloak/providers/
RUN /opt/keycloak/bin/kc.sh build

FROM quay.io/keycloak/keycloak:26.8
COPY --from=build /opt/keycloak/ /opt/keycloak/
ENTRYPOINT ["/opt/keycloak/bin/kc.sh"]
```

## Turn it on

In the admin console, inside your realm:

1. **Authentication → Required actions**: switch on *Set up WhatsApp codes (ArabyBot)*. Leave *Set as default action* off.
2. **Authentication → Flows**: duplicate the *browser* flow. In the copy, open the row that ends with *forms*, add the step *WhatsApp code (ArabyBot)* below the password form, and set it to **Required**.
3. Open the gear of the new step, give the settings any name, and fill in the public key and the secret. If most of your users write numbers without a country code, fill in the default one as well, for example `20` for Egypt or `966` for Saudi Arabia.
4. On the copy, choose **Bind flow → Browser flow**.

Sign in with a test user before you bind the flow in a realm people are using.

Once the flow is bound, the file has to stay in place: without it, Keycloak refuses every sign-in to the realm, not only the ones that need a code. Before you remove the add-on, bind the *browser* flow again.

To let each user choose between WhatsApp and an authenticator app, put the step inside the *Conditional 2FA* sub-flow next to *OTP Form*, and set both to **Alternative**.

## Univention Nubus and UCS

The Keycloak app of [Univention Nubus](https://www.univention.com/products/nubus/) on UCS takes the same file. Its container is made anew with every update, so [a small script](nubus/arabybot-whatsapp-otp) puts the file back. The guide is in [German](https://arabybot.com/univention/) and [English](https://arabybot.com/univention/en/).

## What happens to a code

- Keycloak never sees the right code. It gets a request id from ArabyBot, keeps it in the login session on the server, and sends what the user typed to be checked.
- The page shows only the last four digits of the number. Nothing on the page tells the browser the whole number or the request id.
- During a login the number cannot be changed. A number is saved only after a code sent to it comes back.
- A wrong code counts as a failed login in Keycloak's brute force detection. ArabyBot closes a code after three wrong tries (you can change that in the app), and one login can ask for five codes at most.
- Reloading the page does not send another code.
- When a code cannot be sent, nobody is let in. The reason is written to Keycloak's log without the number.
- Requests are signed with your secret (HMAC-SHA256). To keep the secret out of the database, write `${vault.name}` in the field and store it in [Keycloak's vault](https://www.keycloak.org/server/vault).

People can see and remove their number in the account console, and admins on the user's *Credentials* tab.

## If codes do not arrive

Look for `ArabyBot did not send or check a WhatsApp code` in Keycloak's log. The word at the end is the reason:

| Reason | What to do |
|---|---|
| `no_keys` | Fill in the public key on the step in the flow. |
| `invalid_key`, `bad_signature` | Copy the key and the secret again from the OTP app. |
| `ip_blocked` | Add your server's address to the app's allowed list, or empty the list. |
| `insufficient_balance`, `quota_exceeded` | Top up the wallet, or raise the plan. |
| `unreachable` | Keycloak could not reach `app.arabybot.com` on port 443. It uses Keycloak's own outgoing HTTP client, so its proxy settings apply. |

[All the reasons](https://arabybot.com/openapi.json) are in the API's description.

## Your own look and words

The pages use your login theme. To change a sentence, put its key from [the message files](src/main/resources/theme-resources/messages) in your theme or under **Realm settings → Localization**. The pages come in English, Arabic, French and German. The WhatsApp message goes out in the language of the page when that is English, Arabic or French, and otherwise in the language you chose in the OTP app.

## Build it yourself

```sh
mvn verify
```

You need Java 17 or newer, and Docker for the tests that start Keycloak. They talk to a stand-in for ArabyBot, so they send nothing and need no key.

To log in through the Keycloak of Univention Nubus as well, with users and a group from an LDAP directory:

```sh
mvn verify -Dnubus.image=artifacts.software-univention.de/nubus/images/keycloak:26.8.3-nubus1
```

## Licence

Apache License 2.0. Keycloak is a trademark of the Linux Foundation, and WhatsApp of Meta. This add-on is made by ArabyBot and not by either of them.

Questions: support@arabybot.com
