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
        FCtrl["FeatureFlagController<br/>/api/v1/features"]
        FSvc["FeatureFlagService<br/>locks, checks, retry, TransactionalOperator"]
        FMapper["FeatureFlagMapper<br/>MapStruct"]
        FModels["FeatureFlagRequest, FeatureFlagResponse"]
        RCtrl["RoleController<br/>/api/v1/roles: CRUD, grant add and remove"]
        RespCtrl["ResponsibilityController<br/>/api/v1/responsibilities, static read-only list"]
        RSvc["RoleService<br/>TransactionalOperator, lock order, retry, Admin rules"]
        RMapper["RoleMapper<br/>MapStruct"]
        RModels["RoleRequest, RoleResponse, GrantResponse, GrantEnvironmentResponse, ResponsibilityResponse"]
        SecChain["SecurityConfiguration<br/>SecurityWebFilterChain, io.featurix.security"]
        SecDec["ReactiveJwtDecoder<br/>Nimbus RS256, JWKS or discovery"]
        SecVal["Validators<br/>timestamp 60 s, issuer, AudienceValidator, TenantValidator"]
        SecConv["RolesAuthorityConverter<br/>roles claim to authorities, exact match"]
        SecProps["SecurityProperties<br/>featurix.security.*, validated"]
        SecEntry["ProblemAuthenticationEntryPoint<br/>401"]
        SecDenied["ProblemAccessDeniedHandler<br/>403"]
        SecWriter["ProblemResponseWriter, FailureReasonMapper, FailureReason<br/>closed reason list for logs"]
        Health["Actuator health<br/>no details"]
    end
    subgraph PersistenceModule ["featurix-persistence"]
        Repo["EnvironmentRepository<br/>incl. lockAllByIdIn, lockAll"]
        Entity["EnvironmentEntity"]
        WRepo["WorkflowRepository<br/>incl. lockById"]
        WWriter["WorkflowStepWriter<br/>one multi-row insert"]
        WFk["WorkflowStepForeignKey<br/>recognises in-use failure"]
        WEntity["WorkflowEntity, WorkflowStepRow"]
        WsRepo["WorkspaceRepository<br/>joined reads, row-count deletes, lockAllByIdIn"]
        WsEntity["WorkspaceEntity, WorkspaceRow"]
        WsFk["WorkspaceDefaultWorkflowForeignKey<br/>recognises default-workflow failure"]
        FkShared["ForeignKeyViolation<br/>shared check, lives in workflow.repository"]
        Changelog["Liquibase changelog<br/>001 environments, 002 workflows, 003 workspaces, 004 feature flags, 005 roles"]
        FRepo["FeatureFlagRepository<br/>visible-name query, list and row reads"]
        FEnt["FeatureFlagEntity<br/>value held as driver Json"]
        FShare["FeatureFlagShareWriter<br/>DELETE then INSERT"]
        FFk["FeatureFlagWorkspaceForeignKey<br/>recognises owner and share failure"]
        RRepo["RoleRepository, RoleEntity, RoleGrantRow<br/>joined reads, lockById, row-count deletes"]
        RWriter["RoleGrantWriter, RoleGrantInsert<br/>ON CONFLICT DO NOTHING, rows affected"]
        RFk["RoleGrantForeignKey<br/>recognises environment failure on a grant insert"]
    end
    subgraph CoreModule ["featurix-core"]
        Domain["Environment record"]
        Errors["FeaturixDomainException and subtypes<br/>incl. EnvironmentInUseException"]
        WDomain["Workflow and WorkflowStep records<br/>workflow exceptions"]
        WRules["WorkflowRules<br/>name, description and sequence limits"]
        WsDomain["Workspace and DefaultWorkflow records<br/>workspace exceptions, WorkflowInUseException, WorkspaceInUseException"]
        WsRules["WorkspaceRules<br/>name and description limits, Global id, reserved name"]
        FFlag["FeatureFlag record, FeatureFlagValue, FeatureFlagType<br/>per-type rules, UnixCronExpression"]
        FFRules["FeatureFlagRules<br/>name, description and share limits"]
        FErrs["Feature flag exceptions<br/>incl. FeatureFlagNameClashException"]
        RDomain["Responsibility, Role, RoleGrant, RoleRules<br/>implication, effective grants, Admin id, default views"]
        RErrs["Role exceptions<br/>incl. Admin protection and unknown responsibility"]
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
    Advice -->|"maps feature flag exceptions"| FErrs
    FCtrl --> FSvc
    FCtrl --> FMapper
    FCtrl --> FModels
    FCtrl --> IfMatch
    FMapper --> FModels
    App -->|"provides Clock"| FSvc
    FSvc --> FRepo
    FSvc --> FShare
    FSvc --> WsRepo
    FSvc --> FEnt
    FSvc --> FFlag
    FSvc --> FFRules
    FSvc --> FErrs
    FSvc --> IfMatch
    FSvc --> Helpers
    FRepo --> FEnt
    FFlag --> FFRules
    FFk --> FkShared
    WSpSvc -->|"namesUsingWorkspace when a workspace delete is refused"| FSvc
    WSpSvc -->|"recognises owner and share failure only"| FFk
    Svc -.->|"PLANNED"| Engine
    RCtrl --> RSvc
    RCtrl --> RMapper
    RCtrl --> RModels
    RCtrl --> IfMatch
    RespCtrl --> RDomain
    App -->|"provides Clock"| RSvc
    RSvc --> RRepo
    RSvc --> RWriter
    RSvc -->|"lockAllByIdIn and lockAll before a grant write"| Repo
    RSvc -->|"recognises environment failure only"| RFk
    RSvc --> RDomain
    RSvc --> RErrs
    RSvc --> IfMatch
    RSvc --> Helpers
    RMapper --> RDomain
    RMapper --> RModels
    RFk --> FkShared
    Json -->|"strict JSON codecs"| RCtrl
    Advice -->|"maps role exceptions"| RErrs
    SecChain -->|"authorised requests"| Ctrl
    SecChain --> WCtrl
    SecChain --> WSpCtrl
    SecChain --> FCtrl
    SecChain --> RCtrl
    SecChain --> RespCtrl
    SecChain -->|"GET health, open"| Health
    SecChain --> SecDec
    SecDec --> SecVal
    SecChain --> SecConv
    SecChain -->|"no or bad token"| SecEntry
    SecChain -->|"missing featurix-admin"| SecDenied
    SecEntry --> SecWriter
    SecDenied --> SecWriter
    SecWriter -->|"unauthorized, forbidden"| Fields
    SecProps --> SecDec
    SecProps --> SecVal
    SecProps --> SecConv

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Engine planned;
```
