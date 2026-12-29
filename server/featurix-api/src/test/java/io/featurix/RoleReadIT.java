package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

class RoleReadIT extends AbstractRoleIT {

    @Test
    void retrieveReturnsBodyAndQuotedVersionEtag() {
        fourEnvironments();
        Response created = createRole("Auditor", "Reads everything");
        assertEquals(200, putRole(created.id(), roleBody("Reviewer", "Reviews flags")).status());

        Response read = getRole(created.id());

        assertEquals(200, read.status());
        assertEquals(Set.of("id", "name", "description", "grants", "effectiveGrants", "createdAt", "updatedAt"),
                read.body().propertyNames().stream().collect(Collectors.toSet()));
        assertEquals(created.id(), UUID.fromString(read.id()).toString());
        assertEquals("\"2\"", read.etag());
        assertEquals("Reviewer", read.text("name"));
        assertFalse(Instant.parse(read.text("createdAt")).isAfter(Instant.parse(read.text("updatedAt"))));
    }
}
