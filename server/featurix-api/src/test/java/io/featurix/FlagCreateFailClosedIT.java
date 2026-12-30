package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.featurix.user.repository.UserRepository;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;

/** A failed access lookup in the flag create filter is a 500 problem, never an allow. */
class FlagCreateFailClosedIT extends AbstractAccessIT {

    @MockitoBean
    private UserRepository userRepository;

    @BeforeEach
    void lookupFails() {
        when(userRepository.findAccessRows(anyString())).thenReturn(Flux.error(new IllegalStateException("down")));
    }

    @Test
    @DisplayName("UAC-D-21 a failed lookup on a flag create is a 500 problem and stores nothing")
    void failedLookupOnAFlagCreate() {
        Reply reply = postAs(tokens.withIdentity("oid", "u-1"), "/api/v1/features",
                "{\"name\":\"payments-api\",\"environmentId\":\"" + randomId() + "\"}");

        assertEquals(500, reply.status(), reply.text());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, reply.headers().getContentType());
        assertFalse(reply.json().has("stackTrace"));
        assertFalse(reply.text().contains("down"));
        assertEquals(0L, scalar("SELECT count(*) FROM feature_flags"));
    }

    @Test
    @DisplayName("WST-F-03 and WST-F-06 the 500 names the path, leaks no identity or token, and logs one line with request id, method and path")
    void problemAndLog() {
        Logger logger = (Logger) LoggerFactory.getLogger("io.featurix.security.AccessCheckFailureHandler");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            String token = tokens.withIdentity("oid", "secret-identity-9");
            String body = "{\"name\":\"payments-api\",\"workspaceId\":\"" + randomId() + "\",\"environmentId\":\""
                    + randomId() + "\"}";

            Reply reply = postAs(token, "/api/v1/features", body);

            assertEquals(500, reply.status());
            assertEquals("/api/v1/features", reply.json().path("instance").asString());
            assertFalse(reply.text().contains("secret-identity-9"));
            assertFalse(reply.text().contains(token));
            java.util.List<ILoggingEvent> events = appender.list.stream()
                    .filter(e -> e.getLevel().isGreaterOrEqual(Level.WARN)).toList();
            assertEquals(1, events.size(), events.toString());
            String line = events.get(0).getFormattedMessage();
            assertTrue(line.contains("requestId=") && line.contains("method=POST")
                    && line.contains("path=/api/v1/features"), line);
            assertFalse(line.contains("secret-identity-9") || line.contains(token) || line.contains("down"), line);
        } finally {
            logger.detachAppender(appender);
        }
    }
}
