# RBI technical notes

## Entry points

Backend sources live under `backend/src/main/kotlin/com/seirs/radar/`.

| Area | Start here |
| --- | --- |
| HTTP API and DTOs | `presentation/RadarRecordController.kt` and `presentation/RadarRecordDtos.kt` |
| Record operations and payload decoding | `application/RadarRecordService.kt` and `application/RadarMessageDecoder.kt` |
| Ingest and parsing | `external/ingest/RadarIngestListeners.kt`, `external/ingest/SimulatorHeaderParser.kt`, and `application/RadarMessageIngest.kt` |
| Persistence and pagination | `data/RadarRecordDocument.kt`, `data/RadarRecordRepository.kt`, and `data/RadarRecordQueryRepository.kt` |
| Browser UI | `frontend/public/index.html` and `frontend/public/records.js` |

## Runtime

- The backend uses WebFlux, Kotlin coroutines, and reactive MongoDB. The `radar_records` collection stores payload bytes as binary data and has a compound index for the descending action time and ID sort.
- Reference ingest uses Reactor Netty listeners. TCP `9000` uses a four-byte big-endian length prefix and UDP `9001` treats each datagram as one message. Listener settings live under `radar.ingest` in [application.yml](backend/src/main/resources/application.yml). MRY client code is outside the current reference implementation.
- [Compose](docker-compose.yml) runs the backend, Nginx frontend, and MongoDB 8. MongoDB data persists in the `mongo-data` volume. Nginx proxies `/api/` to `rbi-backend:8080`.
- Use [.env.example](.env.example) to find local port and database settings. RKB reaches RBI via the published backend API port when both stacks run locally.

## Verification

Run `:rbi-backend:test` with the root Gradle wrapper. The controller, service, and ingest integration tests use MongoDB Testcontainers and require Docker. `SimulatorHeaderParserTest` covers the reference parser independently.
