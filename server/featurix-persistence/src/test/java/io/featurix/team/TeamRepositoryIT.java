package io.featurix.team;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;

@Tag("integration")
class TeamRepositoryIT extends TeamFixtureBase {

    @Autowired
    private DatabaseClient databaseClient;

    private TeamRepository teams;
    private TeamAssignmentWriter writer;

    @BeforeEach
    void create() {
        teams = new TeamRepository(databaseClient);
        writer = new TeamAssignmentWriter(databaseClient);
    }

    @Test
    @DisplayName("WST-D-05 unknown workspace is no row, an empty team one all-null row")
    void unknownAndEmpty() throws Exception {
        UUID workspace = insertWorkspace("Payments team");

        assertEquals(List.of(), teams.findByWorkspaceId(UUID.randomUUID()).collectList().block());
        List<TeamRow> empty = teams.findByWorkspaceId(workspace).collectList().block();

        assertNotNull(empty);
        assertEquals(1, empty.size());
        assertEquals(workspace, empty.getFirst().workspaceId());
        assertNull(empty.getFirst().userId());
        assertNull(empty.getFirst().roleId());
        assertNull(empty.getFirst().environmentId());
    }

    @Test
    @DisplayName("WST-D-05 ordering by identity, then user id, role, environment; current names after a rename")
    void orderingAndNames() throws Exception {
        UUID workspace = insertWorkspace("Payments team");
        UUID dev = insertEnvironment("Dev");
        UUID test = insertEnvironment("Test");
        UUID role = insertRole("Developer");
        UUID bravo = insertUser("bravo");
        UUID alphaUpper = insertUser("Alpha");
        UUID alphaLower = insertUser("alpha");
        writer.insert(workspace, bravo, role, dev).block();
        writer.insert(workspace, alphaUpper, role, test).block();
        writer.insert(workspace, alphaUpper, role, dev).block();
        writer.insert(workspace, alphaLower, role, dev).block();
        execute("UPDATE environments SET name = 'Development' WHERE id = '" + dev + "'");

        List<TeamRow> rows = teams.findByWorkspaceId(workspace).collectList().block();

        assertNotNull(rows);
        assertEquals(4, rows.size());
        List<String> first = rows.stream().limit(3).map(row -> row.identity() + "@" + row.environmentName()).toList();
        // Same identity ignoring case ties on id, so the two alpha identities are adjacent, bravo is last.
        assertEquals("bravo@Development", rows.get(3).identity() + "@" + rows.get(3).environmentName());
        assertEquals(3, first.stream().filter(value -> value.toLowerCase().startsWith("alpha")).count());
        assertEquals(List.of("Development", "Test"), rows.stream()
                .filter(row -> row.userId().equals(alphaUpper)).map(TeamRow::environmentName).toList());
        assertEquals("Developer", rows.getFirst().roleName());
    }
}
