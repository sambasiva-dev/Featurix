package io.featurix.role;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.featurix.core.role.Responsibility;
import io.featurix.core.role.Role;
import io.featurix.core.role.RoleGrant;
import io.featurix.role.model.GrantEnvironmentResponse;
import io.featurix.role.model.GrantResponse;
import io.featurix.role.model.RoleResponse;
import org.junit.jupiter.api.Test;

class RoleMapperTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");

    @Test
    void versionIsNeverMappedToTheResponse() {
        UUID devId = UUID.randomUUID();
        Role role = new Role(UUID.randomUUID(), "Auditor", "Reads everything",
                List.of(new RoleGrant(Responsibility.MANAGE_FLAG, devId, "Dev")), NOW, NOW, 7L);

        RoleResponse response = new RoleMapperImpl().toResponse(role);

        assertEquals(role.id(), response.id());
        assertEquals("Auditor", response.name());
        assertEquals(List.of(new GrantResponse("Manage-Flag",
                new GrantEnvironmentResponse(devId, "Dev"))), response.grants());
        assertEquals(List.of("Edit-Flag", "Manage-Flag", "View-Flag"),
                response.effectiveGrants().stream().map(GrantResponse::responsibility).toList());
        assertFalse(Arrays.stream(RoleResponse.class.getRecordComponents())
                .anyMatch(component -> component.getName().equals("version")));
    }
}
