package io.featurix.core.team;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import io.featurix.core.role.RoleRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TeamRulesTest {

    @Test
    @DisplayName("WST-U-09 Admin is refused, any other role passes")
    void adminIsRefused() {
        AdminNotAssignableToTeamException refusal = assertThrows(AdminNotAssignableToTeamException.class,
                () -> TeamRules.requireAssignable(RoleRules.ADMIN_ID));
        assertFalse(refusal.getMessage().contains("io.featurix"));
        assertDoesNotThrow(() -> TeamRules.requireAssignable(UUID.randomUUID()));
    }
}
