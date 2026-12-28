package io.featurix.featureflag.repository;

import java.util.UUID;

import org.springframework.data.relational.core.mapping.Column;

/**
 * A flag that a target workspace already sees under a name being written: owned by the target, or shared into it.
 *
 * @param id identifier of the flag that holds the name
 * @param workspaceId owning workspace of that flag
 * @param visibleWorkspaceId the target workspace whose view holds the name
 */
public record VisibleFlag(
        @Column("id") UUID id,
        @Column("workspace_id") UUID workspaceId,
        @Column("visible_workspace_id") UUID visibleWorkspaceId) {
}
