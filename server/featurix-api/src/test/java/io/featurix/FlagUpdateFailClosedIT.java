package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import io.featurix.featureflag.repository.FeatureFlagRepository;
import io.featurix.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

/** A failed access lookup in the flag update guard is a 500 problem, never an allow. */
class FlagUpdateFailClosedIT extends AbstractAccessIT {

    @MockitoBean
    private UserRepository userRepository;

    @MockitoSpyBean
    private FeatureFlagRepository featureFlagRepository;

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

    @Test
    @DisplayName("WST-F-04 a failed placement lookup is a 500 for a non-administrator, a control is untouched")
    void failedPlacementLookup() {
        String editor = tokens.withIdentity("oid", "ed-1");
        java.util.UUID dev = java.util.UUID.randomUUID();
        when(userRepository.findAccessRows("ed-1")).thenReturn(Flux.just(
                new io.featurix.user.entity.AccessRow(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), dev,
                        "Edit-Flag")));
        when(userRepository.findAccessRows("adm-1")).thenReturn(Flux.just(
                new io.featurix.user.entity.AccessRow(java.util.UUID.randomUUID(),
                        io.featurix.core.role.RoleRules.ADMIN_ID, dev, null)));
        doReturn(Mono.error(new IllegalStateException("down"))).when(featureFlagRepository)
                .findPlacementById(org.mockito.ArgumentMatchers.any());
        String path = "/api/v1/features/" + randomId();

        Reply failed = putAs(editor, path, "{\"name\":\"payments-api\"}");
        int stored = putAs(tokens.withIdentity("oid", "adm-1"), path, "{\"name\":\"payments-api\"}").status();

        assertEquals(500, failed.status(), failed.text());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, failed.headers().getContentType());
        assertFalse(failed.text().contains("down"));
        assertFalse(stored >= 500 || stored == 403, "stored administrator control: " + stored);
    }
}
