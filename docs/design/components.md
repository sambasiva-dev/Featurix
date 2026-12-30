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
        SecWriter["ProblemResponseWriter, FailureReasonMapper, FailureReason<br/>closed reason list for logs, incl. NOT_AN_ADMINISTRATOR, USER_NOT_REGISTERED, MISSING_GRANT"]
        SecAuth["AccessAuthorizer<br/>bootstrap check, identity claim, loadProfile (direct plus team rows), placement, core rules"]
        SecAdmin["AdministrationAccessManager<br/>writes on roles, users, environments, workflows"]
        SecUserRead["UserReadAccessManager<br/>GET /users/** and GET team"]
        SecWsWrite["WorkspaceWriteAccessManager<br/>POST, DELETE workspaces"]
        SecWsEdit["WorkspaceEditAccessManager<br/>PUT workspace, team writes"]
        SecFlagUpd["FlagUpdateGuardFilter<br/>PUT /features/id, buffers only a team-only caller's body"]
        SecBuf["BufferedJsonBody<br/>shared buffering, parse, replay"]
        SecGuard["FlagCreateGuardFilter<br/>POST /features, buffers non-admin body up to 256 KB, reads environmentId and workspaceId"]
        SecDenial["Denial<br/>reason attribute shared by managers and filters"]
        TCtl["WorkspaceTeamController<br/>/api/v1/workspaces/id/team"]
        TSvc["WorkspaceTeamService<br/>TransactionalOperator, FOR KEY SHARE lock order"]
        TMapper["TeamMapper<br/>TeamResponse, TeamAssignmentResponse, TeamUserResponse"]
        SecFail["AccessCheckFailedException, AccessCheckFailureHandler<br/>500 problem+json, fail closed"]
        UCtl["UserController<br/>/api/v1/users, assignments"]
        USvc["UserService<br/>TransactionalOperator, user then role then environment locks"]
        UMapper["UserMapper<br/>MapStruct"]
        UModels["UserRequest, UserResponse, UserAssignmentResponse, IdNameResponse"]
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
        Changelog["Liquibase changelog<br/>001 environments, 002 workflows, 003 workspaces, 004 feature flags, 005 roles, 006 users, 007 flag environment, 008 workspace team assignments"]
        FRepo["FeatureFlagRepository<br/>visible-name query, list and row reads"]
        FEnt["FeatureFlagEntity<br/>value held as driver Json"]
        FShare["FeatureFlagShareWriter<br/>DELETE then INSERT"]
        FFk["FeatureFlagWorkspaceForeignKey<br/>recognises owner and share failure"]
        RRepo["RoleRepository, RoleEntity, RoleGrantRow<br/>joined reads, lockById, row-count deletes"]
        RWriter["RoleGrantWriter, RoleGrantInsert<br/>ON CONFLICT DO NOTHING, rows affected"]
        RFk["RoleGrantForeignKey<br/>recognises environment failure on a grant insert"]
        URepo["UserRepository, UserEntity, AccessRow, UserAssignmentRow<br/>findAccessRows(identity) as UNION ALL of direct and team rows, lockSharedById, joined reads"]
        UWriter["UserWriter, AssignmentWriter<br/>ON CONFLICT DO NOTHING, rows affected"]
        UFk["AssignmentForeignKey<br/>recognises user, role or environment failure"]
        FEnvFk["FeatureFlagEnvironmentForeignKey<br/>recognises environment failure on a flag"]
        TRepo["TeamRepository, TeamRow<br/>one joined read of a team"]
        TWriter["TeamAssignmentWriter<br/>ON CONFLICT DO NOTHING, rows affected"]
        TFk["TeamAssignmentForeignKey<br/>recognises the four team FK failures"]
        FPlace["FeatureFlagRepository.findPlacementById, FlagPlacement<br/>environment and owner of one flag"]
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
        ARules["AccessRules, AccessProfile, AccessDecision, DenialReason<br/>io.featurix.core.access, pure rules, administrator test by Admin id; team rows in a separate list"]
        TDom["TeamAssignment, WorkspaceTeam, TeamRules, AdminNotAssignableToTeamException<br/>io.featurix.core.team"]
        UDom["User, UserAssignment, UserRules, user exceptions<br/>effective grants, identity limits"]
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
    SecChain --> UCtl
    SecChain -->|"writes on roles, users, environments, workflows"| SecAdmin
    SecChain -->|"GET users, GET team"| SecUserRead
    SecChain -->|"POST, DELETE workspaces"| SecWsWrite
    SecChain -->|"PUT workspace, team writes"| SecWsEdit
    SecChain -->|"PUT features by id, after AUTHORIZATION"| SecFlagUpd
    SecChain -->|"POST features, after AUTHORIZATION"| SecGuard
    SecChain -->|"allowed team routes"| TCtl
    SecAdmin --> SecAuth
    SecUserRead --> SecAuth
    SecWsWrite --> SecAuth
    SecWsEdit --> SecAuth
    SecFlagUpd --> SecAuth
    SecGuard --> SecAuth
    SecFlagUpd --> SecBuf
    SecGuard --> SecBuf
    SecGuard -->|"AccessRules.flagWrite, no authorizer method"| ARules
    SecFlagUpd -->|"flagWriteSomewhere, flagWrite, permitsThroughTeam, flagUpdateTarget"| ARules
    SecAdmin --> SecDenial
    SecUserRead --> SecDenial
    SecWsWrite --> SecDenial
    SecWsEdit --> SecDenial
    SecFlagUpd --> SecDenial
    SecGuard --> SecDenial
    SecDenial --> SecDenied
    SecAdmin -->|"lookup error"| SecFail
    SecAuth -->|"loadProfile, the only caller; direct plus team rows"| URepo
    SecAuth -->|"placement: environment and owner of the stored flag"| FPlace
    SecAuth --> ARules
    TCtl --> TSvc
    TCtl --> TMapper
    TSvc --> TRepo
    TSvc --> TWriter
    TSvc -->|"lockSharedById, workspace then user then role then environment"| WsRepo
    TSvc --> URepo
    TSvc --> RRepo
    TSvc --> Repo
    TSvc -->|"23503 backstop to 404"| TFk
    TSvc -->|"requireAssignable"| TDom
    TFk --> FkShared
    TMapper --> TDom
    Json -->|"strict JSON codecs"| TCtl
    Advice -->|"maps Admin-not-assignable to 409"| TDom
    SecProps -->|"identityClaim, bootstrapRole"| SecAuth
    UCtl --> USvc
    UCtl --> UMapper
    UCtl --> UModels
    UMapper --> UDom
    UMapper --> UModels
    App -->|"provides Clock"| USvc
    USvc --> URepo
    USvc --> UWriter
    USvc -->|"lockAllByIdIn before an assignment write"| Repo
    USvc -->|"lockById before an assignment write"| RRepo
    USvc -->|"recognises user, role or environment failure only"| UFk
    USvc --> UDom
    UFk --> FkShared
    FEnvFk --> FkShared
    Svc -->|"namesUsingEnvironment when a delete is refused"| FSvc
    Svc -->|"recognises flag in-use failure only"| FEnvFk
    FSvc -->|"lockAllByIdIn on create; environment join on read"| Repo
    Json -->|"strict JSON codecs"| UCtl
    Advice -->|"maps user exceptions"| UDom
    SecChain -->|"GET health, open"| Health
    SecChain --> SecDec
    SecDec --> SecVal
    SecChain --> SecConv
    SecChain -->|"no or bad token"| SecEntry
    SecChain -->|"authenticated but not allowed"| SecDenied
    SecEntry --> SecWriter
    SecDenied --> SecWriter
    SecWriter -->|"unauthorized, forbidden"| Fields
    SecProps --> SecDec
    SecProps --> SecVal
    SecProps --> SecConv

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Engine planned;
```
