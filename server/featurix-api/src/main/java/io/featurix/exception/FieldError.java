package io.featurix.exception;

/**
 * A single field-level validation error included in an RFC 7807 problem details response.
 *
 * @param field path or name of the offending field
 * @param code deterministic machine-readable error code
 * @param message human-readable explanation
 */
public record FieldError(String field, String code, String message) {
}
