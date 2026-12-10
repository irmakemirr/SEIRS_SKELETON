# SEIRS agent guide

## Working with the maintainer

- Leave Git commits to the maintainer.
- Write new code, identifiers, comments, and repository documentation in English. Keep language edits to existing files within the requested scope.
- Take product direction from the maintainer's current request. Keep work scoped to the requested feature and ask for direction when an unresolved product decision materially changes the behavior.
- Prefer the simplest change that meets the current need and fits the existing code. Introduce abstractions, infrastructure, and performance tuning when a concrete requirement or measured problem calls for them.

## Repository map

SEIRS is a reference implementation for an intranet project. This repository documents reference behavior. Confirm intranet deployment details and external contracts with the maintainer before implementing them.

| Area | Role | Starting point |
| --- | --- | --- |
| `rbi/` | Connection management and radar record ingestion, storage, and browsing | [RBI agent guide](rbi/AGENTS.md) |
| `rkb/` | Independent application scaffold with an HTTP connection to RBI | [RKB agent guide](rkb/AGENTS.md) |
| `simulator/` | Dockerized MRY stand-in for local RBI development | [RBI simulator setup](rbi/TECHNICAL.md) |
| `common/` | Shared web support and the transport-independent handshake engine | [Common build](common/build.gradle.kts) |
| `message-codec/` | Reference binary message codec and bundled SSM catalog | [Message codec build](message-codec/build.gradle.kts) |
| `document/` | Project architecture documentation | [Container diagram](document/container-diagram.md) |

- Both backends use Kotlin and Spring Boot WebFlux. The root [Gradle build](build.gradle.kts) configures the JDK 25 toolchain. [Gradle settings](settings.gradle.kts) map the backend directories to `:rbi-backend` and `:rkb-backend`.
- Each product has its own Compose stack and Nginx frontend. RKB accesses RBI over HTTP at runtime. Keep product behavior in its owning module and reserve `:common` for behavior genuinely shared by the backends.
- The shared handshake engine, DSL, and rule configuration compiler live under `com.seirs.common.handshake`. The standalone `:message-codec` library owns the reference wire format and catalog lookup. Each integration owns its transport, catalog selection, and configured rules.
- Run the relevant Gradle task from the repository root. Use `./gradlew` on Unix-like shells or `.\gradlew.bat` on Windows. For shared web changes, start with `:common:test` and check affected callers in both backends.

## Keeping this guide current

- When adding or changing a feature, update the affected domain notes for observable behavior and the technical notes for implementation, integration, configuration, or verification changes. Update the root guide and container diagram when a change affects shared ownership or topology.
- Keep these notes grounded in source, configuration, tests, and decisions confirmed by the maintainer. Record open assumptions explicitly.
