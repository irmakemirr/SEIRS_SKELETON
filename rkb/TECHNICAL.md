# RKB technical notes

## Entry points

Backend sources live under `backend/src/main/kotlin/com/seirs/rkb/`.

| Area | Start here |
| --- | --- |
| Status API | `presentation/RbiStatusController.kt` |
| RBI HTTP calls | `external/rbi/RbiClient.kt` |
| RBI client settings and timeouts | `config/RbiClientConfig.kt` and [application.yml](backend/src/main/resources/application.yml) |
| Browser UI | `frontend/public/index.html` |

## Runtime

- RKB uses WebFlux with a Spring `WebClient` to call RBI's `/actuator/health`. The backend uses `:common` for shared API errors and has no build-time dependency on `:rbi-backend`.
- [Compose](docker-compose.yml) runs the backend and Nginx frontend. Nginx proxies `/api/` to `rkb-backend:8080`. The current stack has no database.
- `RBI_BASE_URL` configures the upstream endpoint. Local Compose uses `host.docker.internal` and RBI's published API port because the two stacks use separate networks. Match `RBI_API_PORT` to the RBI stack when using [.env.example](.env.example).

## Verification

Run `:rkb-backend:test` with the root Gradle wrapper. `RbiStatusControllerIT` uses an in-process HTTP server to stand in for RBI and covers reachability, upstream failure, and RKB's independent health endpoint.
