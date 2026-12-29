package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class RoleDeleteIT extends AbstractRoleIT {

    @Test
    void deleteRemovesTheRoleAndItsGrants() {
        fourEnvironments();
        Response auditor = createRole("Auditor", "Reads everything");
        Response keeper = createRole("Keeper", "Keeps its grants");

        Response deleted = deleteRole(auditor.id());

        assertEquals(204, deleted.status());
        assertNull(deleted.body());
        Response gone = getRole(auditor.id());
        assertProblem(gone, 404, ROLES + "/" + auditor.id());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, gone.headers().getContentType());
        assertEquals(0, grantRows(auditor.id()));
        assertEquals(16, grantRows(keeper.id()));
        assertEquals(4, get(PATH).body().size());
    }
}
