package io.featurix.team;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;

@Tag("integration")
class TeamAssignmentWriterIT extends TeamFixtureBase {

    @Autowired
    private DatabaseClient databaseClient;

    private TeamAssignmentWriter writer;

    @BeforeEach
    void create() {
        writer = new TeamAssignmentWriter(databaseClient);
    }

    @Test
    @DisplayName("WST-D-06 insert 1 then 0, delete 1 then 0, one key leaves rows differing in any column")
    void insertAndDeleteAreIdempotent() throws Exception {
        UUID workspace = insertWorkspace("Payments team");
        UUID other = insertWorkspace("Search team");
        UUID dev = insertEnvironment("Dev");
        UUID test = insertEnvironment("Test");
        UUID role = insertRole("Developer");
        UUID user = insertUser("u-1");

        assertEquals(1L, writer.insert(workspace, user, role, dev).block());
        assertEquals(0L, writer.insert(workspace, user, role, dev).block());
        assertEquals(1L, writer.insert(other, user, role, dev).block());
        assertEquals(1L, writer.insert(workspace, user, role, test).block());
        assertEquals(3L, count("SELECT count(*) FROM workspace_team_assignments"));

        assertEquals(1L, writer.delete(workspace, user, role, dev).block());
        assertEquals(0L, writer.delete(workspace, user, role, dev).block());
        assertEquals(2L, count("SELECT count(*) FROM workspace_team_assignments"));
    }

    @Test
    @DisplayName("WST-D-06 isViolatedBy is true for the four team foreign keys and false for others")
    void foreignKeyRecognisers() throws Exception {
        UUID workspace = insertWorkspace("Payments team");
        UUID dev = insertEnvironment("Dev");
        UUID role = insertRole("Developer");
        UUID user = insertUser("u-1");
        UUID gone = UUID.randomUUID();

        Throwable w = assertThrows(Throwable.class, () -> writer.insert(gone, user, role, dev).block());
        Throwable u = assertThrows(Throwable.class, () -> writer.insert(workspace, gone, role, dev).block());
        Throwable r = assertThrows(Throwable.class, () -> writer.insert(workspace, user, gone, dev).block());
        Throwable e = assertThrows(Throwable.class, () -> writer.insert(workspace, user, role, gone).block());

        assertTrue(TeamAssignmentForeignKey.isWorkspaceViolation(w));
        assertTrue(TeamAssignmentForeignKey.isUserViolation(u));
        assertTrue(TeamAssignmentForeignKey.isRoleViolation(r));
        assertTrue(TeamAssignmentForeignKey.isEnvironmentViolation(e));
        assertFalse(TeamAssignmentForeignKey.isUserViolation(w));
        assertFalse(TeamAssignmentForeignKey.isWorkspaceViolation(null));
    }
}
