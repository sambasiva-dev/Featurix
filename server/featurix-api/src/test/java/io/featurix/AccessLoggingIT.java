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
}
