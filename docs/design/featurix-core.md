# featurix-core — evaluation engine and domain models

Path: `server/featurix-core`. No Spring or Reactor dependency; the only compile dependency is JSpecify.

| Item | Status |
| :-- | :-- |
| `io.featurix.core.environment.Environment` record (includes `version`) | live |
| `io.featurix.core.exception.FeaturixDomainException` (base class) and `io.featurix.core.exception.PreconditionFailedException(resource)`; the 412 text names only that resource | live |
| `io.featurix.core.environment`: `EnvironmentNotFoundException`, `DuplicateEnvironmentNameException`, `ConcurrentEnvironmentUpdateException` | live |
| `io.featurix.core.environment.EnvironmentInUseException` (carries the names of the blocking workflows) | live |
| `io.featurix.core.workflow.Workflow` and `WorkflowStep` records (`Workflow` refuses values outside `WorkflowRules`), `WorkflowSequenceIssue` | live |
| `io.featurix.core.workflow.WorkflowRules`: name 5 to 35 characters and pattern, description up to 255, sequence two to ten; the only source of these limits | live |
| `io.featurix.core.workflow`: `WorkflowNotFoundException`, `DuplicateWorkflowNameException`, `ConcurrentWorkflowUpdateException`, `InvalidWorkflowSequenceException`. All extend `io.featurix.core.exception.FeaturixDomainException` | live |
| Evaluation engine | planned |
