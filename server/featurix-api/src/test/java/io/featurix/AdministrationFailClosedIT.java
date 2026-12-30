package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import io.featurix.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;

/** A failed access lookup refuses the request with a 500 problem, stores nothing, and never allows. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdministrationFailClosedIT extends AbstractAccessIT {

    @MockitoBean
    private UserRepository userRepository;

    @BeforeEach
    void lookupFails() {
        when(userRepository.findAccessRows(anyString())).thenReturn(Flux.error(new IllegalStateException("down")));
    }

    @Test
    @DisplayName("UAC-D-21 a failed lookup on an administration write is a 500 problem and stores nothing")
    void failedLookupOnAnAdministrationWrite() {
        long before = roleCount();

        Reply reply = postAs(tokens.withIdentity("oid", "u-1"), ROLES, VALID_ROLE_BODY);

        assertEquals(500, reply.status(), reply.text());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, reply.headers().getContentType());
        assertEquals(500, reply.json().path("status").asInt());
        assertFalse(reply.json().has("stackTrace"));
        assertFalse(reply.text().contains("down"));
        assertEquals(before, roleCount());
    }

    @Test
    @DisplayName("UAC-D-21 a failed lookup on a user read is a 500 problem with no data")
    void failedLookupOnAUserRead() {
        Reply reply = getAs(tokens.withIdentity("oid", "u-1"), USERS);

        assertEquals(500, reply.status(), reply.text());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, reply.headers().getContentType());
        assertFalse(reply.text().contains("identity"));
    }

    @Test
    @DisplayName("UAC-D-21 bootstrap needs no lookup, so it is unaffected")
    void bootstrapNeedsNoLookup() {
        assertEquals(201, postAs(bootstrap(), ROLES, VALID_ROLE_BODY).status());
    }
}
