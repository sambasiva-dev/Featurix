# Contributing to Featurix

Thank you for your interest in contributing to **Featurix**! 🎉  
Every contribution — code, docs, bug reports, ideas — helps make Featurix better for everyone.

Please take a few minutes to read this guide before submitting your first contribution.

---

## Table of Contents

- [Code of Conduct](#code-of-conduct)
- [Ways to Contribute](#ways-to-contribute)
- [Getting Started](#getting-started)
- [Development Setup](#development-setup)
- [Project Structure](#project-structure)
- [Branching Strategy](#branching-strategy)
- [Commit Message Convention](#commit-message-convention)
- [Pull Request Process](#pull-request-process)
- [Coding Standards](#coding-standards)
- [Testing Requirements](#testing-requirements)
- [Reporting Bugs](#reporting-bugs)
- [Requesting Features](#requesting-features)
- [Security Vulnerabilities](#security-vulnerabilities)
- [License](#license)

---

## Code of Conduct

This project follows the [Contributor Covenant Code of Conduct](CODE_OF_CONDUCT.md).  
By participating, you agree to uphold a welcoming and respectful environment for everyone.  
Please report unacceptable behaviour to **conduct@featurix.io**.

---

## Ways to Contribute

You don't need to write code to contribute:

| Type | How |
|---|---|
| 🐛 **Bug report** | Open a GitHub Issue using the Bug Report template |
| 💡 **Feature request** | Open a GitHub Issue using the Feature Request template |
| 📖 **Documentation** | Fix typos, improve examples, or add missing docs |
| 🧪 **Tests** | Improve test coverage or add edge case scenarios |
| 🔧 **Code** | Fix bugs or implement features from the issue tracker |
| 🌍 **Translation** | Help translate the dashboard UI |
| 💬 **Discussion** | Answer questions in GitHub Discussions |

---

## Getting Started

1. **Search existing issues** before opening a new one — it may already be tracked.
2. For significant changes, **open an issue first** to discuss your approach before writing code.
3. For small fixes (typos, minor bugs), you can go straight to a Pull Request.

---

## Development Setup

### Prerequisites

| Tool | Minimum Version |
|---|---|
| Java (JDK) | 17 |
| Maven | 3.8+ |
| Docker & Docker Compose | Latest stable |
| Node.js | 18+ |
| npm | 9+ |

### 1. Fork and clone

```bash
# Fork via GitHub UI, then:
git clone https://github.com/<your-username>/featurix.git
cd featurix

# Add upstream remote
git remote add upstream https://github.com/featurix/featurix.git
```

### 2. Start infrastructure

```bash
docker-compose up -d postgres
```

### 3. Run the backend

```bash
./mvnw spring-boot:run -pl featurix-api
# API available at http://localhost:8080
```

### 4. Run the dashboard

```bash
cd featurix-dashboard
npm install
npm run dev
# Dashboard available at http://localhost:5173
```

### 5. Run all tests

```bash
# Unit tests
./mvnw test

# Unit and integration tests (integration tests need Docker for Testcontainers)
./mvnw verify
```

---

## Project Structure

```
featurix/
├── featurix-core/                  # Evaluation engine & domain models
│   └── src/main/java/io/featurix/core/
├── featurix-persistence/           # R2DBC entities & repositories
│   └── src/main/java/io/featurix/persistence/
├── featurix-api/                   # Spring WebFlux REST API
│   └── src/main/java/io/featurix/api/
├── featurix-spring-boot-starter/   # Auto-config & AOP SDK
│   └── src/main/java/io/featurix/starter/
├── featurix-dashboard/             # Vue.js 3 + Vite frontend
│   └── src/
├── .github/
│   ├── workflows/                  # GitHub Actions CI/CD
│   └── ISSUE_TEMPLATE/             # Bug & feature templates
├── docker-compose.yml
├── LICENSE
├── NOTICE
└── README.md
```

---

## Branching Strategy

We follow **GitHub Flow**:

| Branch | Purpose |
|---|---|
| `main` | Always production-ready. Protected — no direct pushes. |
| `feature/<short-description>` | New features (e.g. `feature/grpc-evaluation`) |
| `fix/<short-description>` | Bug fixes (e.g. `fix/role-matching-null-pointer`) |
| `docs/<short-description>` | Documentation only (e.g. `docs/improve-quickstart`) |
| `chore/<short-description>` | Tooling, deps, CI (e.g. `chore/upgrade-spring-boot`) |

```bash
# Always branch from the latest main
git checkout main
git pull upstream main
git checkout -b feature/your-feature-name
```

---

## Commit Message Convention

We follow **[Conventional Commits](https://www.conventionalcommits.org/)**:

```
<type>(<scope>): <short summary>

[optional body]

[optional footer]
```

### Types

| Type | When to use |
|---|---|
| `feat` | A new feature |
| `fix` | A bug fix |
| `docs` | Documentation changes only |
| `test` | Adding or updating tests |
| `refactor` | Code change that neither fixes a bug nor adds a feature |
| `chore` | Build process, dependency updates, CI changes |
| `perf` | Performance improvements |
| `style` | Formatting, missing semicolons (no logic change) |

### Examples

```bash
feat(core): add HTTP header-based evaluation strategy
fix(api): handle null evaluation context in flag endpoint
docs(readme): add percentage rollout example
test(core): add edge cases for scheduled toggle strategy
chore(deps): upgrade spring-boot to 3.2.5
```

### Breaking Changes

Add `!` after the type or include `BREAKING CHANGE:` in the footer:

```bash
feat(api)!: rename /evaluate endpoint to /resolve

BREAKING CHANGE: The /api/v1/flags/{key}/evaluate endpoint has been
renamed to /api/v1/flags/{key}/resolve to better reflect its purpose.
```

---

## Pull Request Process

### Before submitting

- [ ] Branch is up to date with `upstream/main`
- [ ] All existing tests pass (`./mvnw verify`)
- [ ] New code has test coverage (see [Testing Requirements](#testing-requirements))
- [ ] Code follows the [Coding Standards](#coding-standards)
- [ ] Commit messages follow [Conventional Commits](#commit-message-convention)
- [ ] Documentation updated if behaviour changed
- [ ] `CHANGELOG.md` updated under `[Unreleased]` if applicable

### Submitting

1. Push your branch to your fork
2. Open a Pull Request against `featurix/featurix:main`
3. Fill out the PR template completely
4. Link any related issues using `Closes #123` or `Fixes #456`

### Review process

- At least **1 maintainer approval** is required to merge
- All CI checks must pass
- Maintainers may request changes — please respond within 14 days or the PR may be closed
- Once approved, a maintainer will merge using **Squash and Merge**

---

## Coding Standards

### Java

- **Java 17+** — use records, sealed classes, pattern matching where appropriate
- Follow **Google Java Style Guide** with these adjustments:
  - Indent: 4 spaces (no tabs)
  - Max line length: 120 characters
- Use **Lombok** to reduce boilerplate (`@Data`, `@Builder`, `@RequiredArgsConstructor`)
- Prefer **constructor injection** over field injection
- All public APIs must have **Javadoc**
- Reactive code must use **Project Reactor** (`Mono`, `Flux`) — no blocking calls

```java
// ✅ Good
@Service
@RequiredArgsConstructor
public class FlagEvaluationService {

    private final FlagRepository flagRepository;
    private final FlagEvaluationEngine engine;

    /**
     * Evaluates a feature flag against the given context.
     *
     * @param key the flag key
     * @param ctx the evaluation context
     * @return a Mono emitting the evaluation result
     */
    public Mono<EvaluationResult> evaluate(String key, EvaluationContext ctx) {
        return flagRepository.findByKey(key)
            .map(flag -> engine.evaluate(flag, ctx))
            .switchIfEmpty(Mono.error(new FlagNotFoundException(key)));
    }
}

// ❌ Avoid
@Service
public class FlagEvaluationService {
    @Autowired
    private FlagRepository flagRepository; // field injection
}
```

### Vue.js / Frontend

- Use **Vue 3 Composition API** (`<script setup>`)
- Use **TypeScript** for all new components
- Follow the **Vue Style Guide** (Priority A & B rules)
- Component files: `PascalCase.vue`
- Composables: `useFeatureName.ts`

### General

- No commented-out code in PRs
- No `System.out.println` — use SLF4J logging
- Handle errors explicitly — no empty catch blocks
- Keep methods small and focused (single responsibility)

---

## Testing Requirements

All new code must include tests. We use:

| Layer | Tool | Location |
|---|---|---|
| Unit tests | JUnit 5 + Mockito | `src/test/java` |
| Integration tests | Testcontainers + Spring Boot Test | `src/test/java` (tagged `@Tag("integration")`) |
| API tests | WebTestClient + MockMvc | `featurix-api/src/test` |
| Frontend tests | Vitest + Vue Test Utils | `featurix-dashboard/src/__tests__` |

### Coverage expectations

| Module | Minimum coverage |
|---|---|
| `featurix-core` | 90% |
| `featurix-api` | 80% |
| `featurix-persistence` | 75% |
| `featurix-spring-boot-starter` | 80% |

### Example unit test

```java
@Test
@DisplayName("Role-based strategy returns true when user role matches")
void roleBasedStrategy_matchingRole_returnsEnabled() {
    TargetingRule rule = TargetingRule.builder()
        .operator(Operator.IN)
        .attribute("role")
        .values(List.of("BETA_TESTER", "ADMIN"))
        .enabled(true)
        .build();

    FeatureFlag flag = FeatureFlag.builder()
        .key("new-ui")
        .enabled(true)
        .rules(List.of(rule))
        .build();

    EvaluationContext ctx = EvaluationContext.builder()
        .userId("user-1")
        .attribute("role", "BETA_TESTER")
        .build();

    assertTrue(engine.evaluate(flag, ctx));
}
```

---

## Reporting Bugs

Use the **[Bug Report](.github/ISSUE_TEMPLATE/bug_report.md)** issue template.

Please include:
- Featurix version
- Java version and OS
- Steps to reproduce
- Expected vs actual behaviour
- Relevant logs or stack traces

> ⚠️ For security vulnerabilities, **do not open a public issue**. See [Security Vulnerabilities](#security-vulnerabilities).

---

## Requesting Features

Use the **[Feature Request](.github/ISSUE_TEMPLATE/feature_request.md)** issue template.

Good feature requests include:
- The problem you're trying to solve
- Your proposed solution
- Alternative solutions you considered
- Whether you'd be willing to implement it

---

## Security Vulnerabilities

Please **do not** report security vulnerabilities as public GitHub issues.

Instead, email **security@featurix.io** with:
- Description of the vulnerability
- Steps to reproduce
- Potential impact
- Any suggested fix (optional)

We will acknowledge receipt within **48 hours** and aim to release a patch within **14 days** for critical issues.

---

## License

By contributing to Featurix, you agree that your contributions will be licensed under the **Apache License 2.0**.

You also confirm that:
- You wrote the contribution yourself, or
- You have the right to submit it under the Apache 2.0 license

See [LICENSE](LICENSE) for the full text.

---

Thank you for helping make Featurix better! 🚀  
If you have any questions, open a [GitHub Discussion](https://github.com/featurix/featurix/discussions) and we'll be happy to help.
