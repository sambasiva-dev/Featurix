# Components (C3)

```mermaid
flowchart TD
    subgraph ApiModule ["featurix-api"]
        App["FeaturixApiApplication<br/>Clock bean"]
        Ctrl["EnvironmentController"]
        Svc["EnvironmentService"]
        Mapper["EnvironmentMapper<br/>MapStruct"]
        Models["EnvironmentRequest, EnvironmentResponse"]
        Advice["ApiExceptionHandler, ProblemFactory, FieldError"]
        Json["WebJsonConfiguration"]
    end
    subgraph PersistenceModule ["featurix-persistence"]
        Repo["EnvironmentRepository"]
        Entity["EnvironmentEntity"]
        Changelog["Liquibase changelog"]
    end
    subgraph CoreModule ["featurix-core"]
        Domain["Environment"]
        Errors["FeaturixDomainException and subtypes"]
        Engine["Evaluation engine - PLANNED"]
    end
    Ctrl --> Svc
    Ctrl --> Mapper
    Ctrl --> Models
    App -->|"provides Clock"| Svc
    Svc --> Repo
    Svc --> Mapper
    Svc --> Errors
    Mapper --> Entity
    Mapper --> Domain
    Repo --> Entity
    Advice --> Errors
    Json -->|"strict JSON codecs"| Ctrl
    Svc -.->|"PLANNED"| Engine

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Engine planned;
```
