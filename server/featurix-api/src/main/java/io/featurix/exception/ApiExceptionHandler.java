package io.featurix.exception;

import java.util.List;

import io.featurix.core.exception.PreconditionFailedException;
import io.featurix.core.environment.ConcurrentEnvironmentUpdateException;
import io.featurix.core.environment.DuplicateEnvironmentNameException;
import io.featurix.core.environment.EnvironmentInUseException;
import io.featurix.core.environment.EnvironmentNotFoundException;
import io.featurix.core.featureflag.ConcurrentFeatureFlagUpdateException;
import io.featurix.core.featureflag.DuplicateFeatureFlagNameException;
import io.featurix.core.featureflag.FeatureFlagNameClashException;
import io.featurix.core.featureflag.FeatureFlagNotFoundException;
import io.featurix.core.featureflag.FeatureFlagSharingException;
import io.featurix.core.featureflag.FeatureFlagValidationException;
import io.featurix.core.featureflag.FeatureFlagEnvironmentChangeException;
import io.featurix.core.featureflag.UnknownFeatureFlagEnvironmentException;
import io.featurix.core.featureflag.UnknownFeatureFlagWorkspaceException;
import io.featurix.core.featureflag.UnknownWorkspaceNameException;
import io.featurix.core.role.AdminRoleDeletionException;
import io.featurix.core.role.AdminRoleGrantRemovalException;
import io.featurix.core.role.AdminRoleNameLockedException;
import io.featurix.core.role.ConcurrentRoleUpdateException;
import io.featurix.core.role.DuplicateRoleNameException;
import io.featurix.core.role.RoleNotFoundException;
import io.featurix.core.role.UnknownResponsibilityException;
import io.featurix.core.team.AdminNotAssignableToTeamException;
import io.featurix.core.user.DuplicateUserIdentityException;
import io.featurix.core.user.UserNotFoundException;
import io.featurix.core.workflow.ConcurrentWorkflowUpdateException;
import io.featurix.core.workflow.DuplicateWorkflowNameException;
import io.featurix.core.workflow.InvalidWorkflowSequenceException;
import io.featurix.core.workflow.WorkflowInUseException;
import io.featurix.core.workflow.WorkflowNotFoundException;
import io.featurix.core.workspace.ConcurrentWorkspaceUpdateException;
import io.featurix.core.workspace.DuplicateWorkspaceNameException;
import io.featurix.core.workspace.GlobalWorkspaceDeletionException;
import io.featurix.core.workspace.GlobalWorkspaceNameLockedException;
import io.featurix.core.workspace.ReservedWorkspaceNameException;
import io.featurix.core.workspace.UnknownDefaultWorkflowException;
import io.featurix.core.workspace.WorkspaceInUseException;
import io.featurix.core.workspace.WorkspaceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.codec.DecodingException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.web.server.UnsupportedMediaTypeStatusException;

/**
 * Maps every error the API raises to an RFC 7807 {@code application/problem+json} response. The field-level rules live
 * in {@link FieldErrors} and {@link InputErrors}; this class only chooses the response. Internal exception details and
 * stack traces are never exposed.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private static final String ENVIRONMENT = "environment";
    private static final String WORKFLOW = "workflow";
    private static final String WORKSPACE = "workspace";
    private static final String FEATURE_FLAG = "feature-flag";
    private static final String ROLE = "role";
    private static final String RESPONSIBILITY = "responsibility";
    private static final String USER = "user";

    /**
     * Maps Bean Validation failures on a request body to a 400 problem with field errors.
     *
     * @param exception binding exception containing validation and binding errors
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(WebExchangeBindException.class)
    public ResponseEntity<ProblemDetail> handleValidation(WebExchangeBindException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.validationFailed(exchange,
                FieldErrors.fromBinding(exception.getBindingResult())));
    }

    /**
     * Maps method-level validation failures to a 400 problem with field errors.
     *
     * @param exception method validation exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetail> handleMethodValidation(HandlerMethodValidationException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.validationFailed(exchange,
                FieldErrors.fromMethodValidation(exception)));
    }

    /**
     * Maps unreadable, malformed or invalid-path-variable requests to a 400 problem, naming the field when one can be
     * pinned down.
     *
     * @param exception server input exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(ServerWebInputException.class)
    public ResponseEntity<ProblemDetail> handleServerWebInput(ServerWebInputException exception,
            ServerWebExchange exchange) {
        return problemResponse(unreadableInput(exception, exchange));
    }

    /**
     * Maps request decoding failures to a 400 problem.
     *
     * @param exception decoding exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(DecodingException.class)
    public ResponseEntity<ProblemDetail> handleDecoding(DecodingException exception, ServerWebExchange exchange) {
        return problemResponse(unreadableInput(exception, exchange));
    }

    /**
     * Maps unsupported request media types to a 400 problem, as the API contract requires.
     *
     * @param exception unsupported media type exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(UnsupportedMediaTypeStatusException.class)
    public ResponseEntity<ProblemDetail> handleUnsupportedMediaType(UnsupportedMediaTypeStatusException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.unsupportedMediaType(exchange));
    }

    /**
     * Maps an unknown environment to a 404 problem.
     *
     * @param exception not found exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(EnvironmentNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(EnvironmentNotFoundException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.notFound(exchange, ENVIRONMENT));
    }

    /**
     * Maps a default workflow that does not exist to a 400 problem naming the field.
     *
     * @param exception unknown default workflow exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(UnknownDefaultWorkflowException.class)
    public ResponseEntity<ProblemDetail> handleUnknownDefaultWorkflow(UnknownDefaultWorkflowException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.validationFailed(exchange, List.of(new FieldError(
                "defaultWorkflowId", "UNKNOWN_WORKFLOW", "No workflow exists with this identifier."))));
    }

    /**
     * Maps a workspace that would take the reserved name of Global to a 409 problem.
     *
     * @param exception reserved name exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(ReservedWorkspaceNameException.class)
    public ResponseEntity<ProblemDetail> handleReservedName(ReservedWorkspaceNameException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.reservedName(exchange));
    }

    /**
     * Maps a workspace update that kept losing to concurrent changes to a 409 problem the client may retry.
     *
     * @param exception concurrent workspace update exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(ConcurrentWorkspaceUpdateException.class)
    public ResponseEntity<ProblemDetail> handleConcurrentWorkspaceUpdate(ConcurrentWorkspaceUpdateException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.concurrentUpdate(exchange, WORKSPACE));
    }

    /**
     * Maps a workspace name already used by another workspace, ignoring case, to a 409 problem.
     *
     * @param exception duplicate workspace name exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(DuplicateWorkspaceNameException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateWorkspaceName(DuplicateWorkspaceNameException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.nameConflict(exchange, WORKSPACE));
    }

    /**
     * Maps an update that tries to rename the Global workspace to a 409 problem.
     *
     * @param exception Global name locked exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(GlobalWorkspaceNameLockedException.class)
    public ResponseEntity<ProblemDetail> handleGlobalNameLocked(GlobalWorkspaceNameLockedException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.globalNameLocked(exchange));
    }

    /**
     * Maps a delete of the Global workspace to a 409 problem.
     *
     * @param exception Global deletion exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(GlobalWorkspaceDeletionException.class)
    public ResponseEntity<ProblemDetail> handleGlobalDeletion(GlobalWorkspaceDeletionException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.globalDeletion(exchange));
    }

    /**
     * Maps an unknown workspace to a 404 problem.
     *
     * @param exception workspace not found exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(WorkspaceNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleWorkspaceNotFound(WorkspaceNotFoundException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.notFound(exchange, WORKSPACE));
    }

    /**
     * Maps an unknown role to a 404 problem.
     *
     * @param exception role not found exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(RoleNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleRoleNotFound(RoleNotFoundException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.notFound(exchange, ROLE));
    }

    /**
     * Maps a user that does not exist to a 404 problem.
     *
     * @param exception user not found exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleUserNotFound(UserNotFoundException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.notFound(exchange, USER));
    }

    /**
     * Maps a repeated identity to a 409 problem.
     *
     * @param exception duplicate identity exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(DuplicateUserIdentityException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateUserIdentity(DuplicateUserIdentityException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.identityConflict(exchange));
    }

    /**
     * Maps the Admin role assigned through a workspace team to a 409 problem.
     *
     * @param exception the refused assignment
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(AdminNotAssignableToTeamException.class)
    public ResponseEntity<ProblemDetail> handleAdminNotAssignableToTeam(AdminNotAssignableToTeamException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.adminNotAssignableToTeam(exchange));
    }

    /**
     * Maps a responsibility that is not one of the predefined names to a 404 problem.
     *
     * @param exception unknown responsibility exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(UnknownResponsibilityException.class)
    public ResponseEntity<ProblemDetail> handleUnknownResponsibility(UnknownResponsibilityException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.notFound(exchange, RESPONSIBILITY));
    }

    /**
     * Maps a role name already used by another role, ignoring case, to a 409 problem.
     *
     * @param exception duplicate role name exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(DuplicateRoleNameException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateRoleName(DuplicateRoleNameException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.nameConflict(exchange, ROLE));
    }

    /**
     * Maps an update that tries to change the name of the Admin role to a 409 problem.
     *
     * @param exception Admin name locked exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(AdminRoleNameLockedException.class)
    public ResponseEntity<ProblemDetail> handleAdminNameLocked(AdminRoleNameLockedException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.adminNameLocked(exchange));
    }

    /**
     * Maps a delete of the Admin role to a 409 problem.
     *
     * @param exception Admin deletion exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(AdminRoleDeletionException.class)
    public ResponseEntity<ProblemDetail> handleAdminDeletion(AdminRoleDeletionException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.adminDeletion(exchange));
    }

    /**
     * Maps a request to remove a grant from the Admin role to a 409 problem.
     *
     * @param exception Admin grant removal exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(AdminRoleGrantRemovalException.class)
    public ResponseEntity<ProblemDetail> handleAdminGrantRemoval(AdminRoleGrantRemovalException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.adminGrantRemoval(exchange));
    }

    /**
     * Maps a role update that kept losing to concurrent changes to a 409 problem the client may retry.
     *
     * @param exception concurrent role update exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(ConcurrentRoleUpdateException.class)
    public ResponseEntity<ProblemDetail> handleConcurrentRoleUpdate(ConcurrentRoleUpdateException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.concurrentUpdate(exchange, ROLE));
    }

    /**
     * Maps an unknown workflow to a 404 problem.
     *
     * @param exception workflow not found exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(WorkflowNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleWorkflowNotFound(WorkflowNotFoundException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.notFound(exchange, WORKFLOW));
    }

    /**
     * Maps a workflow sequence that repeats an environment or names an unknown one to a 400 problem.
     *
     * @param exception invalid sequence exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(InvalidWorkflowSequenceException.class)
    public ResponseEntity<ProblemDetail> handleInvalidSequence(InvalidWorkflowSequenceException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.validationFailed(exchange,
                FieldErrors.fromSequence(exception.issues())));
    }

    /**
     * Maps a duplicate environment name to a 409 problem.
     *
     * @param exception duplicate name exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(DuplicateEnvironmentNameException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateName(DuplicateEnvironmentNameException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.nameConflict(exchange, ENVIRONMENT));
    }

    /**
     * Maps an environment still used by workflows to a 409 problem naming those workflows.
     *
     * @param exception environment in use exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(EnvironmentInUseException.class)
    public ResponseEntity<ProblemDetail> handleEnvironmentInUse(EnvironmentInUseException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.environmentInUse(exchange, exception.workflowNames(), exception.flagNames()));
    }

    /**
     * Maps a delete of a workflow that is the default workflow of a workspace to a 409 problem naming the workspaces.
     *
     * @param exception workflow in use exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(WorkflowInUseException.class)
    public ResponseEntity<ProblemDetail> handleWorkflowInUse(WorkflowInUseException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.workflowInUse(exchange, exception.workspaceNames()));
    }

    /**
     * Maps a delete of a workspace that still owns or has shared into it a feature flag to a 409 problem naming those
     * flags.
     *
     * @param exception workspace in use exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(WorkspaceInUseException.class)
    public ResponseEntity<ProblemDetail> handleWorkspaceInUse(WorkspaceInUseException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.workspaceInUse(exchange, exception.flagNames()));
    }

    /**
     * Maps a duplicate workflow name, ignoring case, to a 409 problem.
     *
     * @param exception duplicate workflow name exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(DuplicateWorkflowNameException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateWorkflowName(DuplicateWorkflowNameException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.nameConflict(exchange, WORKFLOW));
    }

    /**
     * Maps an environment update or delete that kept losing to concurrent changes to a retryable 409 problem.
     *
     * @param exception concurrent update exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(ConcurrentEnvironmentUpdateException.class)
    public ResponseEntity<ProblemDetail> handleConcurrentUpdate(ConcurrentEnvironmentUpdateException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.concurrentUpdate(exchange, ENVIRONMENT));
    }

    /**
     * Maps a workflow update that kept losing to concurrent changes to a 409 problem the client may retry.
     *
     * @param exception concurrent workflow update exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(ConcurrentWorkflowUpdateException.class)
    public ResponseEntity<ProblemDetail> handleConcurrentWorkflowUpdate(ConcurrentWorkflowUpdateException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.concurrentUpdate(exchange, WORKFLOW));
    }

    /**
     * Maps a failed {@code If-Match} precondition to a 412 problem that names only the resource it concerned.
     *
     * @param exception precondition failed exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(PreconditionFailedException.class)
    public ResponseEntity<ProblemDetail> handlePreconditionFailed(PreconditionFailedException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.preconditionFailed(exchange, exception.resource()));
    }

    /**
     * Maps feature flag field rules that failed to a 400 problem with one field error per broken rule.
     *
     * @param exception feature flag validation exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(FeatureFlagValidationException.class)
    public ResponseEntity<ProblemDetail> handleFeatureFlagValidation(FeatureFlagValidationException exception,
            ServerWebExchange exchange) {
        List<FieldError> errors = exception.violations().stream()
                .map(violation -> new FieldError(violation.field(), violation.code(), violation.message()))
                .toList();
        return problemResponse(ProblemFactory.validationFailed(exchange, errors));
    }

    /**
     * Maps a sharing rule broken by one entry of {@code sharedWorkspaces} to a 400 problem naming that entry.
     *
     * @param exception feature flag sharing exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(FeatureFlagSharingException.class)
    public ResponseEntity<ProblemDetail> handleFeatureFlagSharing(FeatureFlagSharingException exception,
            ServerWebExchange exchange) {
        String message = switch (exception.code()) {
            case SHARED_WITH_OWNER -> "The owning workspace cannot also be a sharing target.";
            case DUPLICATE -> "This workspace is already in the sharing list.";
            case GLOBAL_NOT_SHAREABLE -> "The Global workspace cannot be a sharing target.";
        };
        return problemResponse(ProblemFactory.validationFailed(exchange, List.of(new FieldError(
                "sharedWorkspaces[" + exception.index() + "]", exception.code().name(), message))));
    }

    /**
     * Maps a workspace named by a feature flag that does not exist to a 400 problem naming the field, with the index
     * of the entry when the field is a list.
     *
     * @param exception unknown feature flag workspace exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(UnknownFeatureFlagWorkspaceException.class)
    public ResponseEntity<ProblemDetail> handleUnknownFeatureFlagWorkspace(
            UnknownFeatureFlagWorkspaceException exception, ServerWebExchange exchange) {
        String field = exception.index().isPresent()
                ? exception.field() + "[" + exception.index().getAsInt() + "]"
                : exception.field();
        return problemResponse(ProblemFactory.validationFailed(exchange, List.of(new FieldError(
                field, "UNKNOWN_WORKSPACE", "No workspace matches this value."))));
    }

    /**
     * Maps an {@code environmentId} that names no environment to a 400 validation problem on that field.
     *
     * @param exception unknown environment exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(UnknownFeatureFlagEnvironmentException.class)
    public ResponseEntity<ProblemDetail> handleUnknownFeatureFlagEnvironment(
            UnknownFeatureFlagEnvironmentException exception, ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.validationFailed(exchange, List.of(new FieldError(
                "environmentId", "UNKNOWN_ENVIRONMENT", "No environment matches this value."))));
    }

    /**
     * Maps an update that names another environment than the flag's own to a 400 validation problem on that field.
     *
     * @param exception environment change exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(FeatureFlagEnvironmentChangeException.class)
    public ResponseEntity<ProblemDetail> handleFeatureFlagEnvironmentChange(
            FeatureFlagEnvironmentChangeException exception, ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.validationFailed(exchange, List.of(new FieldError(
                "environmentId", "ENVIRONMENT_IMMUTABLE", "The environment of a feature flag cannot be changed."))));
    }

    /**
     * Maps a {@code workspaceName} filter that matches no workspace to a 404 workspace problem naming the field.
     *
     * @param exception unknown workspace name exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(UnknownWorkspaceNameException.class)
    public ResponseEntity<ProblemDetail> handleUnknownWorkspaceName(UnknownWorkspaceNameException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.notFound(exchange, WORKSPACE, List.of(new FieldError(
                "workspaceName", "UNKNOWN_WORKSPACE", "No workspace matches this value."))));
    }

    /**
     * Maps a feature flag name that a workspace would see twice to a 409 problem naming the clash.
     *
     * @param exception name clash exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(FeatureFlagNameClashException.class)
    public ResponseEntity<ProblemDetail> handleFeatureFlagNameClash(FeatureFlagNameClashException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.featureFlagNameClash(exchange, exception.name()));
    }

    /**
     * Maps a feature flag owned-name duplicate found by the database to the same 409 problem as a name clash.
     *
     * @param exception duplicate feature flag name exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(DuplicateFeatureFlagNameException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateFeatureFlagName(DuplicateFeatureFlagNameException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.featureFlagNameClash(exchange, exception.name()));
    }

    /**
     * Maps an unknown feature flag to a 404 problem.
     *
     * @param exception feature flag not found exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(FeatureFlagNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleFeatureFlagNotFound(FeatureFlagNotFoundException exception,
            ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.notFound(exchange, FEATURE_FLAG));
    }

    /**
     * Maps a feature flag update that kept losing to concurrent changes to a 409 problem the client may retry.
     *
     * @param exception concurrent feature flag update exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(ConcurrentFeatureFlagUpdateException.class)
    public ResponseEntity<ProblemDetail> handleConcurrentFeatureFlagUpdate(
            ConcurrentFeatureFlagUpdateException exception, ServerWebExchange exchange) {
        return problemResponse(ProblemFactory.concurrentUpdate(exchange, FEATURE_FLAG));
    }

    /**
     * Preserves the status of other framework errors, such as an unknown route or a method that is not allowed.
     *
     * @param exception framework status exception
     * @param exchange current exchange providing the request instance path
     * @return problem response with the framework status and headers
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleResponseStatus(ResponseStatusException exception,
            ServerWebExchange exchange) {
        ProblemDetail problem = ProblemFactory.requestRejected(exchange, exception.getStatusCode());
        return ResponseEntity.status(exception.getStatusCode())
                .headers(exception.getHeaders())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /**
     * Maps any unexpected failure to a generic 500 problem. The details are logged with the request identifier, never
     * returned to the client.
     *
     * @param exception unexpected exception
     * @param exchange current exchange providing the request instance path
     * @return problem response
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception exception, ServerWebExchange exchange) {
        LOGGER.error("Unhandled error requestId={} processing {} {}", exchange.getRequest().getId(),
                exchange.getRequest().getMethod(), exchange.getRequest().getPath(), exception);
        return problemResponse(ProblemFactory.internalServerError(exchange));
    }

    private static ProblemDetail unreadableInput(Throwable exception, ServerWebExchange exchange) {
        FieldError field = InputErrors.fieldErrorFor(exception);
        if (field == null) {
            return ProblemFactory.malformedRequest(exchange);
        }
        return ProblemFactory.validationFailed(exchange, List.of(field));
    }

    private static ResponseEntity<ProblemDetail> problemResponse(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
