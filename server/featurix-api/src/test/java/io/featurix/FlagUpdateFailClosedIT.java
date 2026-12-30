package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import io.featurix.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;

/** A failed access lookup in the flag update guard is a 500 problem, never an allow. */
class FlagUpdateFailClosedIT extends AbstractAccessIT {

    @MockitoBean
    private UserRepository userRepository;

    @Test
    @DisplayName("WST-F-01 a failed profile lookup on a flag update is a 500 problem; bootstrap is unaffected")
    void failedLookup() {
        when(userRepository.findAccessRows(anyString())).thenReturn(Flux.error(new IllegalStateException("down")));
        String path = "/api/v1/features/" + randomId();

        Reply reply = putAs(tokens.withIdentity("oid", "u-1"), path, "{\"name\":\"payments-api\"}");

        assertEquals(500, reply.status(), reply.text());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, reply.headers().getContentType());
        assertFalse(reply.text().contains("down"));
        int control = putAs(bootstrap(), path, "{\"name\":\"payments-api\"}").status();
        assertFalse(control >= 500 || control == 403, "bootstrap control: " + control);
    }
}
