package io.featurix.featureflag.repository;

import org.springframework.data.relational.core.mapping.Column;

/**
 * A flag name paired with the name it is qualified by when a refusal lists it: the environment name when a workspace
 * is deleted, the owning workspace name when an environment is deleted.
 *
 * @param name stored flag name
 * @param qualifier current name of the environment or the workspace
 */
public record FlagUsage(@Column("name") String name, @Column("qualifier") String qualifier) {
}
