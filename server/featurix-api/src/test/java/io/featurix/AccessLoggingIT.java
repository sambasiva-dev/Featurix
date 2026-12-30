package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.featurix.security.ProblemAccessDeniedHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** Each denial logs one WARN line with its reason, and never a token or an identity value. */
class AccessLoggingIT extends AbstractAccessIT {

    private ListAppender<ILoggingEvent> appender;
    private Logger logger;

    @BeforeEach
    void attach() {
        logger = (Logger) LoggerFactory.getLogger(ProblemAccessDeniedHandler.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(appender);
        appender.stop();
    }

    private List<String> warnings() {
        List<String> lines = new ArrayList<>();
        for (ILoggingEvent event : new ArrayList<>(appender.list)) {
            if (event.getLevel() == Level.WARN) {
                lines.add(event.getFormattedMessage());
            }
        }
        return lines;
    }

    @Test
    @DisplayName("UAC-AUT-38 an administration denial logs not an administrator")
    void notAnAdministrator() {
        String token = nouser();

        assertEquals(403, postAs(token, ROLES, VALID_ROLE_BODY).status());

        List<String> lines = warnings();
        assertEquals(1, lines.size(), lines.toString());
        assertTrue(lines.get(0).contains("reason=not an administrator"), lines.get(0));
        assertTrue(lines.get(0).contains("path=/api/v1/roles"), lines.get(0));
    }

    @Test
    @DisplayName("UAC-AUT-39 an unregistered identity logs user not registered and not the identity")
    void userNotRegistered() {
        String token = tokens.withIdentity("oid", "secret-identity-value");

        assertEquals(403, getAs(token, USERS).status());

        List<String> lines = warnings();
        assertEquals(1, lines.size(), lines.toString());
        assertTrue(lines.get(0).contains("reason=user not registered"), lines.get(0));
        assertFalse(lines.get(0).contains("secret-identity-value"), lines.get(0));
        assertFalse(lines.get(0).contains(token), lines.get(0));
    }

    @Test
    @DisplayName("UAC-AUT-40 a registered caller without the grant logs missing grant")
    void missingGrant() {
        String token = bare("bare-secret-identity");
        appender.list.clear();

        assertEquals(403, postAs(token, "/api/v1/features", "{}").status());

        List<String> lines = warnings();
        assertEquals(1, lines.size(), lines.toString());
        assertTrue(lines.get(0).contains("reason=missing grant"), lines.get(0));
        assertFalse(lines.get(0).contains("bare-secret-identity"), lines.get(0));
    }

    @Test
    @DisplayName("WST-D-18 workspace and team denials log user not registered or missing grant, never not an administrator")
    void workspaceDenials() {
        String developer = holder("dev-log-secret", "Developer", environments().get("Dev"), "Manage-Flag");
        appender.list.clear();
        String team = "/api/v1/workspaces/" + randomId() + "/team/assignments/" + randomId() + "/" + randomId()
                + "/environments/" + randomId();

        assertEquals(403, postAs(nouser(), "/api/v1/workspaces", "{}").status());
        assertEquals(403, postAs(cc(), "/api/v1/workspaces", "{}").status());
        assertEquals(403, putAs(developer, team, null).status());
        assertEquals(403, putAs(developer, "/api/v1/workspaces/" + randomId(), "{}").status());

        List<String> lines = warnings();
        assertEquals(4, lines.size(), lines.toString());
        assertTrue(lines.get(0).contains("reason=user not registered"), lines.get(0));
        assertTrue(lines.get(1).contains("reason=user not registered"), lines.get(1));
        assertTrue(lines.get(2).contains("reason=missing grant"), lines.get(2));
        assertTrue(lines.get(3).contains("reason=missing grant"), lines.get(3));
        for (String line : lines) {
            assertFalse(line.contains("not an administrator"), line);
            assertFalse(line.contains("dev-log-secret"), line);
        }
    }

    @Test
    @DisplayName("WST-WSP-09 a refused workspace write is logged once with its reason, method and path, never the token or identity")
    void refusedWorkspaceWriteIsLogged() {
        String token = tokens.withIdentity("oid", "unregistered-secret");
        appender.list.clear();

        assertEquals(403, postAs(token, "/api/v1/workspaces", "{}").status());

        List<String> lines = warnings();
        assertEquals(1, lines.size(), lines.toString());
        assertTrue(lines.get(0).contains("reason=user not registered"), lines.get(0));
        assertTrue(lines.get(0).contains("method=POST"), lines.get(0));
        assertTrue(lines.get(0).contains("path=/api/v1/workspaces"), lines.get(0));
        assertTrue(lines.get(0).contains("requestId="), lines.get(0));
        assertFalse(lines.get(0).contains("unregistered-secret") || lines.get(0).contains(token), lines.get(0));
    }
}
