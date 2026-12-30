package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import io.featurix.user.repository.UserRepository;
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
}
