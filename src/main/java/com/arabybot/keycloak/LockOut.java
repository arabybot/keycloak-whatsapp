package com.arabybot.keycloak;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Set;
import org.keycloak.authentication.AuthenticationFlowContext;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.credential.OTPCredentialModel;
import org.keycloak.services.managers.BruteForceProtector;

/**
 * Makes a wrong WhatsApp code count in Keycloak's brute force detection, on every supported release.
 *
 * <p>Since Keycloak 26.6 the detection ignores login steps it does not ship, so failing the step is not enough. This
 * reports the code as what it is, a one-time code. The two calls changed their parameters between releases, which is why
 * they are looked up by name.
 */
final class LockOut {

    private static final String KIND = OTPCredentialModel.TYPE;

    private LockOut() {
    }

    static boolean isLocked(AuthenticationFlowContext context) {
        RealmModel realm = context.getRealm();
        UserModel user = context.getUser();
        return realm.isBruteForceProtected()
                && (context.getProtector().isTemporarilyDisabled(context.getSession(), realm, user)
                        || context.getProtector().isPermanentlyLockedOut(context.getSession(), realm, user));
    }

    static void countWrongCode(AuthenticationFlowContext context) {
        if (!context.getRealm().isBruteForceProtected()) {
            return;
        }
        for (Method method : BruteForceProtector.class.getMethods()) {
            if (method.getName().equals("failedLogin")) {
                Class<?>[] types = method.getParameterTypes();
                if (types.length == 4) {
                    call(method, context.getProtector(), context.getRealm(), context.getUser(),
                            context.getConnection(), context.getUriInfo());
                    return;
                }
                if (types.length == 5) {
                    call(method, context.getProtector(), context.getRealm(), context.getUser(),
                            context.getConnection(), context.getUriInfo(),
                            types[4] == String.class ? KIND : Set.of(KIND));
                    return;
                }
            }
        }
        throw new IllegalStateException("This Keycloak release counts failed logins in a way the add-on does not know");
    }

    /** Names the kind of code that was right, where Keycloak keeps a separate count of wrong ones to clear. */
    static void success(AuthenticationFlowContext context) {
        for (Method method : AuthenticationFlowContext.class.getMethods()) {
            if (method.getName().equals("success") && method.getParameterCount() == 1) {
                call(method, context, KIND);
                return;
            }
        }
        context.success();
    }

    private static void call(Method method, Object target, Object... arguments) {
        try {
            method.invoke(target, arguments);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
