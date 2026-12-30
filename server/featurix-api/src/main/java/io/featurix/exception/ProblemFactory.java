package io.featurix.exception;

import io.featurix.core.role.RoleRules;
import io.featurix.core.workspace.WorkspaceRules;
import java.net.URI;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.server.ServerWebExchange;

/**
 * Builds RFC 7807 problem details with stable titles, details, types, and request instances. Problems about a resource
 * take its lower-case label, such as {@code environment} or {@code workflow}, so the text names only that resource.
 */
public final class ProblemFactory {

    private static final String TYPE_BASE = "https://featurix.io/problems/";

    private ProblemFactory() {
    }

    /**
     * Creates a 400 problem for one or more field validation errors.
     *
     * @param exchange current exchange providing the request instance path
     * @param errors field-level validation errors
     * @return problem details
     */
    public static ProblemDetail validationFailed(ServerWebExchange exchange, List<FieldError> errors) {
        return create(exchange, HttpStatus.BAD_REQUEST, "validation-failed", "Request validation failed",
                "One or more fields failed validation.", errors);
    }

    /**
     * Creates a 400 problem for an unparseable or missing request body.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail malformedRequest(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.BAD_REQUEST, "malformed-request", "Malformed request",
                "The request body could not be parsed as JSON.", null);
    }

    /**
     * Creates a 400 problem for an unsupported request content type.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail unsupportedMediaType(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.BAD_REQUEST, "unsupported-media-type", "Unsupported content type",
                "The request content type is not supported; expected application/json.", null);
    }

    /**
     * Creates a 404 problem for a resource that does not exist.
     *
     * @param exchange current exchange providing the request instance path
     * @param resource lower-case resource label
     * @return problem details
     */
    public static ProblemDetail notFound(ServerWebExchange exchange, String resource) {
        return notFound(exchange, resource, null);
    }

    /**
     * Creates a 404 problem for a resource that does not exist, naming the field that referred to it.
     *
     * @param exchange current exchange providing the request instance path
     * @param resource lower-case resource label
     * @param errors field-level errors naming the reference that matched nothing, or {@code null} for none
     * @return problem details
     */
    public static ProblemDetail notFound(ServerWebExchange exchange, String resource, List<FieldError> errors) {
        return create(exchange, HttpStatus.NOT_FOUND, resource + "-not-found", capitalized(resource) + " not found",
                "The requested " + resource + " does not exist.", errors);
    }

    /**
     * Creates a 409 problem for a resource that cannot be deleted because workflows still include it. The detail
     * names those workflows, so the client knows what to change first.
     *
     * @param exchange current exchange providing the request instance path
     * @param workflowNames names of the workflows that include the environment
     * @return problem details
     */
    public static ProblemDetail environmentInUse(ServerWebExchange exchange, List<String> workflowNames) {
        return environmentInUse(exchange, workflowNames, List.of());
    }

    /**
     * Creates a 409 problem for a delete of an environment that workflows still include or feature flags still live in.
     * The text names whichever of the two lists is not empty, workflows first.
     *
     * @param exchange current exchange providing the request instance path
     * @param workflowNames names of the workflows that include the environment, may be empty
     * @param flagNames feature flags in the environment as {@code NAME (Workspace)}, may be empty
     * @return problem details
     */
    public static ProblemDetail environmentInUse(ServerWebExchange exchange, List<String> workflowNames,
            List<String> flagNames) {
        StringBuilder detail = new StringBuilder();
        if (!workflowNames.isEmpty()) {
            detail.append("The environment is used by these workflows: ").append(String.join(", ", workflowNames))
                    .append('.');
        }
        if (!flagNames.isEmpty()) {
            if (detail.length() > 0) {
                detail.append(' ');
            }
            detail.append("The environment is used by these feature flags: ").append(String.join(", ", flagNames))
                    .append('.');
        }
        return create(exchange, HttpStatus.CONFLICT, "environment-in-use", "Environment in use", detail.toString(),
                null);
    }

    /**
     * Creates a 409 problem for a delete of a workflow that is the default workflow of one or more workspaces.
     *
     * @param exchange current exchange providing the request instance path
     * @param workspaceNames names of the workspaces that use the workflow as their default
     * @return problem details
     */
    public static ProblemDetail workflowInUse(ServerWebExchange exchange, List<String> workspaceNames) {
        return create(exchange, HttpStatus.CONFLICT, "workflow-in-use", "Workflow in use",
                "The workflow is the default workflow of these workspaces: " + String.join(", ", workspaceNames) + ".",
                null);
    }

    /**
     * Creates a 409 problem for a delete of a workspace that still owns, or has shared into it, one or more feature
     * flags. The detail names those flags by their stored names.
     *
     * @param exchange current exchange providing the request instance path
     * @param flagNames stored names of the feature flags that use the workspace
     * @return problem details
     */
    public static ProblemDetail workspaceInUse(ServerWebExchange exchange, List<String> flagNames) {
        return create(exchange, HttpStatus.CONFLICT, "workspace-in-use", "Workspace in use",
                "The workspace is in use by these feature flags: " + String.join(", ", flagNames) + ".", null);
    }

    /**
     * Creates a 409 problem for a feature flag name that a workspace would see twice. Nothing was changed.
     *
     * @param exchange current exchange providing the request instance path
     * @param name stored, uppercase feature flag name that clashes
     * @return problem details
     */
    public static ProblemDetail featureFlagNameClash(ServerWebExchange exchange, String name) {
        return create(exchange, HttpStatus.CONFLICT, "feature-flag-name-clash", "Feature flag name clash",
                "A workspace would see the feature flag name " + name + " twice. Nothing was changed.", null);
    }

    /**
     * Creates a 409 problem for a workspace that tries to take the reserved name of Global.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail reservedName(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "workspace-name-reserved", "Reserved workspace name",
                "The name " + WorkspaceRules.GLOBAL_NAME + " is reserved.", null);
    }

    /**
     * Creates a 409 problem for an update that tries to change the name of the Global workspace.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail globalNameLocked(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "workspace-name-locked", "Workspace name locked",
                "The name of the " + WorkspaceRules.GLOBAL_NAME + " workspace cannot be changed.", null);
    }

    /**
     * Creates a 409 problem for a delete that targets the Global workspace.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail globalDeletion(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "global-workspace-undeletable", "Global workspace undeletable",
                "The " + WorkspaceRules.GLOBAL_NAME + " workspace cannot be deleted.", null);
    }

    /**
     * Creates a 409 problem for an update that tries to change the name of the Admin role.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail adminNameLocked(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "role-name-locked", "Role name locked",
                "The name of " + RoleRules.ADMIN_NAME + " cannot be changed.", null);
    }

    /**
     * Creates a 409 problem for a delete that targets the Admin role.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail adminDeletion(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "admin-role-undeletable", "Admin role undeletable",
                RoleRules.ADMIN_NAME + " cannot be deleted.", null);
    }

    /**
     * Creates a 409 problem for a request to remove a grant from the Admin role.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail adminGrantRemoval(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "admin-role-grants-locked", "Admin role grants locked",
                RoleRules.ADMIN_NAME + " cannot lose grants.", null);
    }

    /**
     * Creates a 409 problem for a name already used by another resource of the same kind.
     *
     * @param exchange current exchange providing the request instance path
     * @param resource lower-case resource label
     * @return problem details
     */
    public static ProblemDetail nameConflict(ServerWebExchange exchange, String resource) {
        return create(exchange, HttpStatus.CONFLICT, resource + "-name-conflict",
                capitalized(resource) + " name conflict",
                indefinite(resource) + " with the same name already exists.", null);
    }

    /**
     * Creates a 409 problem for a user identity that is already registered. The identity is not repeated in the text.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail identityConflict(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "user-identity-conflict", "User identity conflict",
                "A user with the same identity is already registered.", null);
    }

    /**
     * Creates a 409 problem for the Admin role assigned through a workspace team.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail adminNotAssignableToTeam(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.CONFLICT, "admin-not-assignable-to-team", "Admin not assignable to a team",
                "The Admin role is organization-wide and cannot be assigned through a workspace team.", null);
    }

    /**
     * Creates a 409 problem for an update that kept losing to concurrent changes and may be retried.
     *
     * @param exchange current exchange providing the request instance path
     * @param resource lower-case resource label
     * @return problem details
     */
    public static ProblemDetail concurrentUpdate(ServerWebExchange exchange, String resource) {
        return create(exchange, HttpStatus.CONFLICT, resource + "-concurrent-update", "Concurrent update conflict",
                "The " + resource + " was changed by another request. Retry the update.", null);
    }

    /**
     * Creates a 412 problem for a failed {@code If-Match} precondition. The text names only the given resource.
     *
     * @param exchange current exchange providing the request instance path
     * @param resource lower-case resource label
     * @return problem details
     */
    public static ProblemDetail preconditionFailed(ServerWebExchange exchange, String resource) {
        return create(exchange, HttpStatus.PRECONDITION_FAILED, "precondition-failed", "Precondition failed",
                "The If-Match header does not match the current version of the " + resource + ".", null);
    }

    /**
     * Creates a 401 problem for a request without a valid bearer token. The title and detail are fixed text, so the
     * cause of the rejection cannot be told from the response and nothing from the request is echoed.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail unauthorized(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.UNAUTHORIZED, "unauthorized", "Unauthorized",
                "A valid bearer token is required.", null);
    }

    /**
     * Creates a 403 problem for an authenticated caller who lacks the role the request needs. The title and detail
     * are fixed text.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail forbidden(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.FORBIDDEN, "forbidden", "Forbidden",
                "The caller is not allowed to perform this operation.", null);
    }

    /**
     * Creates a problem for a request the framework rejected, keeping its status.
     *
     * @param exchange current exchange providing the request instance path
     * @param status framework response status
     * @return problem details
     */
    public static ProblemDetail requestRejected(ServerWebExchange exchange, HttpStatusCode status) {
        HttpStatus known = HttpStatus.resolve(status.value());
        String title = known != null ? known.getReasonPhrase() : "Request rejected";
        return create(exchange, status, "request-rejected", title, "The request could not be processed.", null);
    }

    /**
     * Creates a generic 500 problem without internal exception details.
     *
     * @param exchange current exchange providing the request instance path
     * @return problem details
     */
    public static ProblemDetail internalServerError(ServerWebExchange exchange) {
        return create(exchange, HttpStatus.INTERNAL_SERVER_ERROR, "internal-server-error", "Internal Server Error",
                "An unexpected error occurred.", null);
    }

    private static ProblemDetail create(ServerWebExchange exchange, HttpStatusCode status, String type, String title,
            String detail, List<FieldError> errors) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setType(URI.create(TYPE_BASE + type));
        problem.setTitle(title);
        problem.setDetail(detail);
        problem.setInstance(URI.create(exchange.getRequest().getPath().value()));
        if (errors != null && !errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        return problem;
    }

    private static String capitalized(String resource) {
        return Character.toUpperCase(resource.charAt(0)) + resource.substring(1);
    }

    /** "An environment" or "A workflow", chosen by the first letter of the label. */
    private static String indefinite(String resource) {
        return ("aeiou".indexOf(resource.charAt(0)) >= 0 ? "An " : "A ") + resource;
    }
}
