package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.util.List;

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

/** A failed access lookup on a workspace or team route is a 500 problem, never an allow, and changes nothing. */
class WorkspaceFailClosedIT extends TeamFixtures {

    @MockitoBean
    private UserRepository failing;

    @BeforeEach
    void lookupFails() {
        when(failing.findAccessRows(anyString())).thenReturn(Flux.error(new IllegalStateException("leak-canary-7")));
    }

    @Test
    @DisplayName("WST-F-05 six workspace and team write routes answer 500 problem+json and change nothing")
    void sixRoutes() {
        // the bootstrap token never reads the profile, so fixtures can be built with it while the lookup is broken
        teamWorld();
        String token = tokens.withIdentity(TestTokens.IDENTITY_CLAIM, "u-1");
        String workflow = text("SELECT id::text FROM workflows LIMIT 1");
        String body = "{\"name\":\"Billing team\",\"description\":\"d\",\"defaultWorkflowId\":\"" + workflow + "\"}";
        String a = teamAssignmentPath(p, randomId(), randomId(), randomId());
        long workspaces = scalar("SELECT count(*) FROM workspaces");
        String etag = getAs(bootstrap(), WORKSPACES + "/" + p).headers().getETag();

        List<Reply> replies = List.of(postAs(token, WORKSPACES, body), putAs(token, WORKSPACES + "/" + p, body),
                deleteAs(token, WORKSPACES + "/" + p), putAs(token, a, null), deleteAs(token, a),
                getAs(token, teamPath(p)));

        for (Reply reply : replies) {
            assertEquals(500, reply.status(), reply.text());
            assertEquals(MediaType.APPLICATION_PROBLEM_JSON, reply.headers().getContentType());
            assertFalse(reply.text().contains("leak-canary-7"));
        }
        assertEquals(workspaces, scalar("SELECT count(*) FROM workspaces"));
        assertEquals(0L, scalar("SELECT count(*) FROM workspace_team_assignments"));
        assertEquals(etag, getAs(bootstrap(), WORKSPACES + "/" + p).headers().getETag());
        assertEquals(204, deleteAs(bootstrap(), WORKSPACES + "/" + s).status());
    }

    @Test
    @DisplayName("WST-F-06 each failed workspace request logs exactly one line with request id, method and path, and no canary")
    void oneLogLinePerFailure() {
        Logger logger = (Logger) LoggerFactory.getLogger("io.featurix.security.AccessCheckFailureHandler");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            String token = tokens.withIdentity(TestTokens.IDENTITY_CLAIM, "u-1");

            assertEquals(500, postAs(token, WORKSPACES, "{}").status());
            assertEquals(500, getAs(token, WORKSPACES + "/" + randomId() + "/team").status());

            java.util.List<ILoggingEvent> events = appender.list.stream()
                    .filter(e -> e.getLevel().isGreaterOrEqual(Level.WARN)).toList();
            assertEquals(2, events.size(), events.toString());
            assertTrue(events.get(0).getFormattedMessage().contains("method=POST"));
            assertTrue(events.get(1).getFormattedMessage().contains("path=/api/v1/workspaces/"));
            for (ILoggingEvent event : events) {
                assertTrue(event.getFormattedMessage().contains("requestId="));
                assertFalse(event.getFormattedMessage().contains("leak-canary-7"));
                assertFalse(event.getFormattedMessage().contains(token));
            }
        } finally {
            logger.detachAppender(appender);
        }
    }
}
