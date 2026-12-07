# RBI technical notes

## Entry points

Backend sources live under `backend/src/main/kotlin/com/seirs/radar/`.

| Area | Start here |
| --- | --- |
| HTTP API and DTOs | `records/http/RadarRecordController.kt` and `records/http/RadarRecordDtos.kt` |
| Record operations and detail decoding hook | `records/application/RadarRecordService.kt` and `records/application/RadarMessageDecoder.kt` |
| Reference ingest | `records/ingest/RadarIngestListeners.kt` and `records/ingest/RadarMessageIngest.kt` |
| Persistence and pagination | `records/persistence/RadarRecordDocument.kt` and `records/persistence/RadarRecordQueryRepository.kt` |

The [reference message codec](message-parser/src/main/kotlin/com/seirs/radar/parser/SimulatorMessageCodec.kt) lives in the sibling `message-parser/` source directory. The backend compiles those sources into its main source set. The ingest adapter maps the parsed header and raw bytes to `NewRadarRecord` and passes it to `RadarRecordService`, which owns persistence.

The browser UI lives in `frontend/public/index.html` and `frontend/public/records.js`.

## Runtime

- The backend uses WebFlux, Kotlin coroutines, and reactive MongoDB. The `radar_records` collection stores payload bytes as binary data and has a compound index for the descending action time and ID sort.
- Reference ingest uses Reactor Netty listeners. TCP `9000` uses a four-byte big-endian length prefix and UDP `9001` treats each datagram as one message. Listener settings live under `radar.ingest` in [application.yml](backend/src/main/resources/application.yml). MRY client code is outside the current reference implementation.
- [Compose](docker-compose.yml) runs the backend, Nginx frontend, and MongoDB 8. MongoDB data persists in the `mongo-data` volume. Nginx proxies `/api/` to `rbi-backend:8080`.
- Use [.env.example](.env.example) to find local port and database settings. RKB reaches RBI via the published backend API port when both stacks run locally.

## Verification

Run `:rbi-backend:test` with the root Gradle wrapper. The controller, service, and ingest integration tests use MongoDB Testcontainers and require Docker. `SimulatorHeaderParserTest` covers reference header parsing independently.
