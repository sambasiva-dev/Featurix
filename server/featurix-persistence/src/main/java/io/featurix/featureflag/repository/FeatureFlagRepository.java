package io.featurix.featureflag.repository;

import java.util.Collection;
import java.util.UUID;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * R2DBC repository for feature flags. {@code save} follows the {@code @Version} rule: a new row (version zero) is
 * inserted, and an existing row is updated only while its stored version still equals the entity's version, so a stale
 * save fails with an optimistic locking error. No SQL here enforces business rules; the database constraints and the
 * service do.
 */
public interface FeatureFlagRepository extends ReactiveCrudRepository<FeatureFlagEntity, UUID> {

    /**
     * Returns one row per (holding flag, target whose view holds it): a flag owned by a target, or shared into a target.
     * The flag being written is excluded by identifier. A {@code null} excluded identifier excludes nothing, which is the
     * create path. Each row names the holding flag, its owner, and the target workspace whose view holds the name.
     *
     * @param name stored uppercase name
     * @param excludedId identifier of the flag being written, or {@code null} for a create
     * @param environmentId environment of the flag being written: names only clash within one environment
     * @param targets workspaces whose view is checked, non-empty
     * @return the holding flags with the target that sees them, empty when no target sees the name
     */
    @Query("""
            SELECT f.id, f.workspace_id, w.id AS visible_workspace_id
            FROM feature_flags f
            JOIN workspaces w ON w.id IN (:targets)
            WHERE f.name = :name
              AND f.environment_id = :environmentId
              AND (CAST(:excludedId AS uuid) IS NULL OR f.id <> CAST(:excludedId AS uuid))
              AND (f.workspace_id = w.id
                   OR EXISTS (SELECT 1 FROM feature_flag_shares s
                              WHERE s.feature_flag_id = f.id AND s.workspace_id = w.id))
            """)
    Flux<VisibleFlag> findVisibleNameHolders(String name, UUID excludedId, UUID environmentId,
            Collection<UUID> targets);

    /**
     * Returns the distinct (name, environment) pairs a workspace uses: the flags it owns and the flags shared into it,
     * each with the current name of its environment. Ordered in binary code-point order, so the order is the same on
     * every database collation.
     *
     * @param workspaceId workspace identifier
     * @return one entry per distinct pair, in name then environment order
     */
    @Query("""
            SELECT f.name AS name, e.name AS qualifier
            FROM feature_flags f
            JOIN environments e ON e.id = f.environment_id
            WHERE f.workspace_id = :workspaceId
               OR f.id IN (SELECT s.feature_flag_id FROM feature_flag_shares s WHERE s.workspace_id = :workspaceId)
            GROUP BY f.name, e.name
            ORDER BY f.name COLLATE "C", e.name COLLATE "C"
            """)
    Flux<FlagUsage> findUsageOfWorkspace(UUID workspaceId);

    /**
     * Returns the flags that live in an environment, each with the current name of its owning workspace, so a refusal to
     * delete the environment can name them. Ordered in binary code-point order.
     *
     * @param environmentId environment identifier
     * @return one entry per distinct (name, owning workspace) pair
     */
    @Query("""
            SELECT f.name AS name, w.name AS qualifier
            FROM feature_flags f
            JOIN workspaces w ON w.id = f.workspace_id
            WHERE f.environment_id = :environmentId
            GROUP BY f.name, w.name
            ORDER BY f.name COLLATE "C", w.name COLLATE "C"
            """)
    Flux<FlagUsage> findUsageOfEnvironment(UUID environmentId);

    /**
     * Reads only the environment of one flag, for the access check that decides an update before the flag is loaded.
     * No rule lives here.
     *
     * @param id feature flag identifier
     * @return the environment identifier, empty when no flag has the identifier
     */
    @Query("SELECT environment_id FROM feature_flags WHERE id = :id")
    Mono<UUID> findEnvironmentIdById(UUID id);

    /**
     * Reads where one flag lives, for the access check of an update: its environment and its owning workspace. Shares
     * are not read. No rule lives here.
     *
     * @param id feature flag identifier
     * @return the placement, empty when no flag has the identifier
     */
    @Query("SELECT environment_id, workspace_id FROM feature_flags WHERE id = :id")
    Mono<FlagPlacement> findPlacementById(UUID id);

    /**
     * Returns every flag a workspace sees, owned or shared in, with all shares of each returned flag, in one statement.
     * One row per flag and share; a flag with no shares has one row with empty share columns. Ordered by name in binary
     * code-point order, then by flag identifier so that the rows of one flag stay together, then by share position.
     *
     * @param workspaceId workspace identifier
     * @return flat rows for the mapper to group by flag
     */
    @Query("""
            SELECT f.id, f.workspace_id, f.environment_id, en.name AS environment_name, f.name, f.description, f.type,
                   f.value, f.status, f.version, f.created_at, f.updated_at,
                   s.workspace_id AS shared_workspace_id, s.position AS share_position
            FROM feature_flags f
            JOIN environments en ON en.id = f.environment_id
            LEFT JOIN feature_flag_shares s ON s.feature_flag_id = f.id
            WHERE f.id IN (SELECT id FROM feature_flags WHERE workspace_id = :workspaceId
                           UNION
                           SELECT feature_flag_id FROM feature_flag_shares WHERE workspace_id = :workspaceId)
            ORDER BY f.name COLLATE "C", f.id, s.position
            """)
    Flux<FeatureFlagRow> findFlagsUsingWorkspace(UUID workspaceId);

    /**
     * Returns one feature flag with all of its shares, in the same flat shape as the list query: one row per share, or
     * one row with empty share columns when the flag has none. Ordered by share position.
     *
     * @param id feature flag identifier
     * @return flat rows for the mapper; empty when no flag has the identifier
     */
    @Query("""
            SELECT f.id, f.workspace_id, f.environment_id, en.name AS environment_name, f.name, f.description, f.type,
                   f.value, f.status, f.version, f.created_at, f.updated_at,
                   s.workspace_id AS shared_workspace_id, s.position AS share_position
            FROM feature_flags f
            JOIN environments en ON en.id = f.environment_id
            LEFT JOIN feature_flag_shares s ON s.feature_flag_id = f.id
            WHERE f.id = :id
            ORDER BY s.position
            """)
    Flux<FeatureFlagRow> findFlagRowsById(UUID id);
}
