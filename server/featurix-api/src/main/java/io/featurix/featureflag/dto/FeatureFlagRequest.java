package io.featurix.featureflag.dto;

import io.featurix.core.featureflag.FeatureFlag;
import tools.jackson.databind.JsonNode;

/**
 * A feature flag request after core has validated the body. Core defaults an absent {@code status} to {@code false}, so
 * the request also records whether {@code status} was submitted; an update uses that to keep the stored status when the
 * caller omitted it.
 *
 * @param flag the validated request
 * @param statusSubmitted {@code true} when the body carried a {@code status} property
 */
public record FeatureFlagRequest(FeatureFlag flag, boolean statusSubmitted) {

    /**
     * Validates a request body in core and records whether {@code status} was present.
     *
     * @param body the parsed JSON body
     * @return the validated request
     * @throws io.featurix.core.featureflag.FeatureFlagValidationException with one violation per broken rule
     */
    public static FeatureFlagRequest parse(JsonNode body) {
        FeatureFlag flag = FeatureFlag.fromJson(body);
        return new FeatureFlagRequest(flag, body.get("status") != null);
    }
}
