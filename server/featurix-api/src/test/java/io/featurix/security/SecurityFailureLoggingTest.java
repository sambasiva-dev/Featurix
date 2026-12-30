package io.featurix.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.featurix.config.WebJsonConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import tools.jackson.databind.json.JsonMapper;

/** U-08: the handlers log only the mapped reason, never the token or the exception text. */
class SecurityFailureLoggingTest {

    private static final JsonMapper JSON = WebJsonConfiguration.createJsonMapper();

    private final List<Logger> loggers = new ArrayList<>();
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachAppender() {
        appender = new ListAppender<>();
        appender.start();
        for (Class<?> type : List.of(ProblemAuthenticationEntryPoint.class, ProblemAccessDeniedHandler.class)) {
            Logger logger = (Logger) LoggerFactory.getLogger(type);
            logger.addAppender(appender);
            loggers.add(logger);
        }
    }

    @AfterEach
    void detachAppender() {
        loggers.forEach(logger -> logger.detachAppender(appender));
        appender.stop();
    }

    @Test
    void entryPointLogsOneWarnWithRequestIdMethodPathAndReason() {
        MockServerWebExchange exchange = exchange();

        new ProblemAuthenticationEntryPoint(JSON).commence(exchange, failure()).block();

        ILoggingEvent event = onlyEvent();
        assertEquals(Level.WARN, event.getLevel());
        String message = event.getFormattedMessage();
        assertTrue(message.contains(exchange.getRequest().getId()), message);
        assertTrue(message.contains("POST"), message);
        assertTrue(message.contains("/api/v1/roles"), message);
        assertTrue(message.contains("reason=invalid token"), message);
        assertNoLeak(event);
    }

    @Test
    void accessDeniedHandlerLogsOneWarnWithTheMissingRoleReason() {
        MockServerWebExchange exchange = exchange();

        new ProblemAccessDeniedHandler(JSON).handle(exchange, new AccessDeniedException("claim=leak-me")).block();

        ILoggingEvent event = onlyEvent();
        assertEquals(Level.WARN, event.getLevel());
        String message = event.getFormattedMessage();
        assertTrue(message.contains(exchange.getRequest().getId()), message);
        assertTrue(message.contains("POST"), message);
        assertTrue(message.contains("/api/v1/roles"), message);
        assertTrue(message.contains("not an administrator"), message);
        assertNoLeak(event);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"NOT_AN_ADMINISTRATOR,not an administrator",
            "USER_NOT_REGISTERED,user not registered", "MISSING_GRANT,missing grant"})
    void aStoredReasonIsTheLoggedReasonAndTheBodyIsTheSame(io.featurix.core.access.DenialReason stored,
            String text) {
        MockServerWebExchange exchange = exchange();
        Denial.record(exchange, stored);

        new ProblemAccessDeniedHandler(JSON).handle(exchange, new AccessDeniedException("claim=leak-me")).block();

        ILoggingEvent event = onlyEvent();
        assertTrue(event.getFormattedMessage().contains("reason=" + text), event.getFormattedMessage());
        assertEquals(403, exchange.getResponse().getStatusCode().value());
        assertNoLeak(event);
    }

    @Test
    void aDenialHelperNeverYieldsAnAllow() {
        MockServerWebExchange exchange = exchange();

        org.springframework.security.authorization.AuthorizationDecision decision =
                Denial.deny(exchange, io.featurix.core.access.DenialReason.MISSING_GRANT);

        assertTrue(!decision.isGranted());
        assertEquals(io.featurix.core.access.DenialReason.MISSING_GRANT, exchange.getAttribute(Denial.ATTRIBUTE));
        assertTrue(!reactor.core.publisher.Mono.<org.springframework.security.authorization.AuthorizationDecision>empty()
                .defaultIfEmpty(Denial.deny(exchange(), io.featurix.core.access.DenialReason.NOT_AN_ADMINISTRATOR))
                .block().isGranted());
    }

    private ILoggingEvent onlyEvent() {
        assertEquals(1, appender.list.size(), appender.list.toString());
        return appender.list.get(0);
    }

    private static void assertNoLeak(ILoggingEvent event) {
        StringBuilder everything = new StringBuilder(event.getMessage()).append(event.getFormattedMessage());
        if (event.getArgumentArray() != null) {
            for (Object argument : event.getArgumentArray()) {
                everything.append(argument);
            }
        }
        event.getMDCPropertyMap().values().forEach(everything::append);
        assertNull(event.getThrowableProxy());
        String text = everything.toString();
        for (String secret : new String[] {"abc.def.ghi", "def.ghi", "leak-me", "Bearer"}) {
            assertFalse(text.contains(secret), "log event must not contain " + secret + ": " + text);
        }
        assertFalse(text.matches("(?s).*\\babc\\b.*"), text);
    }

    private static AuthenticationException failure() {
        AuthenticationException exception = mock(AuthenticationException.class);
        when(exception.getMessage()).thenReturn("claim=leak-me");
        return exception;
    }

    private static MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.method(HttpMethod.POST, "/api/v1/roles")
                .header(HttpHeaders.AUTHORIZATION, "Bearer abc.def.ghi").build());
    }
}
