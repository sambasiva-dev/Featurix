package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;

/** I-47 to I-49: failures are logged with their reason, and no log line, anywhere, carries a token. */
class SecurityLoggingIT extends AbstractSecurityIT {

    private ListAppender<ILoggingEvent> appender;
    private Logger root;

    @BeforeEach
    void attachAppender() {
        root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        root.detachAppender(appender);
        appender.stop();
    }

    private List<ILoggingEvent> events() {
        return new ArrayList<>(appender.list);
    }

    /** Everything one event can leak: message, arguments, MDC and the whole throwable chain. */
    private static String everythingIn(ILoggingEvent event) {
        StringBuilder text = new StringBuilder(event.getFormattedMessage()).append('\n').append(event.getMessage());
        if (event.getArgumentArray() != null) {
            for (Object argument : event.getArgumentArray()) {
                text.append('\n').append(argument);
            }
        }
        for (Map.Entry<String, String> mdc : event.getMDCPropertyMap().entrySet()) {
            text.append('\n').append(mdc.getKey()).append('=').append(mdc.getValue());
        }
        if (event.getThrowableProxy() != null) {
            text.append('\n').append(ThrowableProxyUtil.asString(event.getThrowableProxy()));
        }
        return text.toString();
    }

    private static boolean isWarnOrHigher(ILoggingEvent event) {
        return event.getLevel().isGreaterOrEqual(Level.WARN);
    }

    private void assertNoSegmentLogged(String token) {
        String[] segments = token.split("\\.", -1);
        for (ILoggingEvent event : events()) {
            String text = everythingIn(event);
            assertFalse(text.contains(token), "token logged: " + text);
            for (String segment : segments) {
                if (segment.length() >= 3) {
                    assertFalse(Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(segment) + "(?![A-Za-z0-9_-])")
                            .matcher(text).find(), "token segment " + segment + " logged: " + text);
                }
            }
        }
    }

    @Test
    @DisplayName("I-47 expiry failure is logged with its reason")
    void i47ExpiryFailureIsLoggedWithItsReason() {
        Reply reply = getAs(tokens.expired(120), PATH);

        assertEquals(401, reply.status());
        assertTrue(events().stream().anyMatch(event -> isWarnOrHigher(event)
                        && event.getFormattedMessage().contains("reason=expired")
                        && event.getFormattedMessage().contains("method=GET")
                        && event.getFormattedMessage().contains("path=" + PATH)),
                () -> "no expiry WARN in " + events().stream().map(ILoggingEvent::getFormattedMessage).toList());
    }

    @Test
    @DisplayName("I-48 the token never appears in logs, neither a made-up one nor a real signed one")
    void i48TokenNeverAppearsInLogs() {
        String signed = tokens.expired(120);
        for (String token : List.of("abc.def.ghi", signed)) {
            int before = events().size();

            Reply reply = send(HttpMethod.GET, PATH, bearer(token), null);

            assertEquals(401, reply.status());
            assertTrue(events().subList(before, events().size()).stream().anyMatch(SecurityLoggingIT::isWarnOrHigher),
                    "an empty log must not pass: no WARN for " + token.substring(0, 3));
            assertNoSegmentLogged(token);
        }
    }

    @Test
    @DisplayName("I-49 a forbidden role write is logged with its reason and no token segment")
    void i49ForbiddenRoleWriteIsLoggedWithItsReason() {
        String token = tokens.reader();

        Reply reply = postAs(token, ROLES, VALID_ROLE_BODY);

        assertEquals(403, reply.status());
        assertTrue(events().stream().anyMatch(
                        event -> event.getFormattedMessage().contains("reason=missing role featurix-admin")),
                () -> "no forbidden WARN in " + events().stream().map(ILoggingEvent::getFormattedMessage).toList());
        assertNoSegmentLogged(token);
    }
}
