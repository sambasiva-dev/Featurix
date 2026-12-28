# Components (C3)

```mermaid
flowchart TD
    subgraph ApiModule ["featurix-api"]
        App["FeaturixApiApplication<br/>Clock bean"]
        Ctrl["EnvironmentController"]
        Svc["EnvironmentService"]
        Mapper["EnvironmentMapper<br/>MapStruct"]
        Models["EnvironmentRequest, EnvironmentResponse"]
        WCtrl["WorkflowController"]
        WSvc["WorkflowService<br/>TransactionalOperator boundary"]
        WMapper["WorkflowMapper<br/>MapStruct"]
        WModels["WorkflowRequest, WorkflowResponse, WorkflowStepResponse"]
        WSpCtrl["WorkspaceController"]
        WSpSvc["WorkspaceService<br/>TransactionalOperator boundary, Global rule"]
        WSpMapper["WorkspaceMapper<br/>MapStruct"]
        WSpModels["WorkspaceRequest, WorkspaceResponse, DefaultWorkflowResponse"]
        IfMatch["IfMatchHeader, ETag<br/>HTTP helpers"]
        Helpers["Identifiers, Timestamps<br/>shared helpers"]
        Advice["ApiExceptionHandler<br/>thin dispatcher"]
        Fields["FieldErrors, InputErrors, ProblemFactory, FieldError"]
        Json["WebJsonConfiguration"]
    end
    subgraph PersistenceModule ["featurix-persistence"]
        Repo["EnvironmentRepository<br/>incl. lockAllByIdIn"]
        Entity["EnvironmentEntity"]
        WRepo["WorkflowRepository<br/>incl. lockById"]
        WWriter["WorkflowStepWriter<br/>one multi-row insert"]
        WFk["WorkflowStepForeignKey<br/>recognises in-use failure"]
        WEntity["WorkflowEntity, WorkflowStepRow"]
        WsRepo["WorkspaceRepository<br/>joined reads, row-count deletes"]
        WsEntity["WorkspaceEntity, WorkspaceRow"]
        WsFk["WorkspaceDefaultWorkflowForeignKey<br/>recognises default-workflow failure"]
        FkShared["ForeignKeyViolation<br/>shared check, lives in workflow.repository"]
        Changelog["Liquibase changelog<br/>001 environments, 002 workflows, 003 workspaces"]
    end
    subgraph CoreModule ["featurix-core"]
        Domain["Environment record"]
        Errors["FeaturixDomainException and subtypes<br/>incl. EnvironmentInUseException"]
        WDomain["Workflow and WorkflowStep records<br/>workflow exceptions"]
        WRules["WorkflowRules<br/>name, description and sequence limits"]
        WsDomain["Workspace and DefaultWorkflow records<br/>workspace exceptions, WorkflowInUseException"]
        WsRules["WorkspaceRules<br/>name and description limits, Global id, reserved name"]
        Engine["Evaluation engine - PLANNED"]
    end
    Ctrl --> Svc
    Ctrl --> Mapper
    Ctrl --> Models
    Ctrl --> IfMatch
    WCtrl --> WSvc
    WCtrl --> WMapper
    WCtrl --> WModels
    WCtrl --> IfMatch
    App -->|"provides Clock"| Svc
    App -->|"provides Clock"| WSvc
    Svc --> Repo
    Svc --> Mapper
    Svc --> Errors
    Svc --> IfMatch
    Svc --> Helpers
    Svc -->|"namesUsingEnvironment when a delete is refused"| WSvc
    Svc -->|"recognises in-use failure only"| WFk
    WSvc -->|"lockAllByIdIn before each save; joined names on read"| Repo
    WSvc --> WRepo
    WSvc --> WWriter
    WSvc --> Helpers
    WSvc --> Errors
    WSvc --> IfMatch
    WMapper --> WDomain
    WMapper --> WModels
    WModels --> WRules
    WDomain --> WRules
    Mapper --> Entity
    Mapper --> Domain
    Repo --> Entity
    WRepo --> WEntity
    Advice --> Errors
    Advice --> Fields
    Json -->|"strict JSON codecs"| Ctrl
    Json -->|"strict JSON codecs"| WCtrl
    Json -->|"strict JSON codecs"| WSpCtrl
    WSpCtrl --> WSpSvc
    WSpCtrl --> WSpMapper
    WSpCtrl --> WSpModels
    WSpCtrl --> IfMatch
    App -->|"provides Clock"| WSpSvc
    WSpSvc -->|"lockById before each save; joined name on read"| WRepo
    WSpSvc --> WsRepo
    WSpSvc --> WsDomain
    WSpSvc --> IfMatch
    WSpSvc --> Helpers
    WSvc -->|"namesUsingWorkflow when a workflow delete is refused"| WSpSvc
    WSvc -->|"recognises default-workflow failure only"| WsFk
    WSpMapper --> WsDomain
    WSpMapper --> WSpModels
    WSpModels --> WsRules
    WsDomain --> WsRules
    WsRepo --> WsEntity
    WsFk --> FkShared
    WFk --> FkShared
    Advice -->|"maps workspace and workflow-in-use exceptions"| WsDomain
    Svc -.->|"PLANNED"| Engine

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Engine planned;
```
