package io.featurix.role.model;

import java.util.List;

/**
 * HTTP representation of one predefined responsibility.
 *
 * @param name responsibility name, for example {@code Manage-Flag}
 * @param implies names of the responsibilities this one covers directly, empty when it implies nothing
 */
public record ResponsibilityResponse(String name, List<String> implies) {
}
