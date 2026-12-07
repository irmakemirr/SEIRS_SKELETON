# RBI technical notes

## Entry points

Backend sources live under `backend/src/main/kotlin/com/seirs/radar/`.

| Area | Start here |
| --- | --- |
| HTTP API and DTOs | `records/http/RadarRecordController.kt` and `records/http/RadarRecordDtos.kt` |
| Record operations and detail decoding hook | `records/application/RadarRecordService.kt` and `records/application/RadarMessageDecoder.kt` |
| Reference ingest | `records/ingest/RadarIngestListeners.kt` and `records/ingest/RadarMessageIngest.kt` |
| MRY TCP connection and settings | `external/mry/MryConnection.kt` and `external/mry/MryConnectionProperties.kt` |
| MRY handshake configuration and state machine | `external/mry/handshake/MryHandshakeConfiguration.kt`, `HandshakeRules.kt`, and `Handshake.kt` |
| MRY status API | `external/mry/http/MryConnectionStatusController.kt` |
| Persistence and pagination | `records/persistence/RadarRecordDocument.kt` and `records/persistence/RadarRecordQueryRepository.kt` |

The [reference message codec](message-parser/src/main/kotlin/com/seirs/radar/parser/ReferenceMessageCodec.kt) lives in the sibling `message-parser/` source directory. The backend compiles those sources into its main source set. The ingest adapter maps the parsed header and raw bytes to `NewRadarRecord` and passes it to `RadarRecordService`, which owns persistence.

The browser UI lives in `frontend/public/index.html` and `frontend/public/records.js`.

## Runtime

- The backend uses WebFlux, Kotlin coroutines, and reactive MongoDB. The `radar_records` collection stores payload bytes as binary data and has a compound index for the descending action time and ID sort.
- Reference ingest uses Reactor Netty listeners. TCP `9000` uses a four-byte big-endian length prefix and UDP `9001` treats each datagram as one message. Listener settings live under `radar.ingest` in [application.yml](backend/src/main/resources/application.yml). MRY client code is outside the current reference implementation.
- [Compose](docker-compose.yml) runs the backend, Nginx frontend, and MongoDB 8. MongoDB data persists in the `mongo-data` volume. Nginx proxies `/api/` to `rbi-backend:8080`.
- Use [.env.example](.env.example) to find local port and database settings. RKB reaches RBI via the published backend API port when both stacks run locally.

## MRY handshake in the reference environment

For host-based runs, start listening from the simulator UI on port `9100`. RBI connects to the loopback listener by default and retries in the background while it is unavailable. Use `RADAR_MRY_PORT` when selecting a different port. The RBI log reports `CONNECTED`, `HANDSHAKE`, and `DISCONNECTED`.

The Dockerized simulator stands in for MRY in the reference environment. Set `RADAR_MRY_HOST=simulator` and `RADAR_MRY_PORT` in `rbi/.env`. Use the shared network settings from `simulator/.env.example` in `simulator/.env`. Match `SIM_LISTENER_PORT` to `RADAR_MRY_PORT`. Run `docker compose up -d` from `rbi/` first, then from `simulator/`. The simulator joins `rbi_default` and accepts connections once listening is enabled in the UI.

Standalone simulator runs use the default Compose network settings. The TCP listener binds to loopback by default, and UDP messages can reach RBI's published UDP port through `host.docker.internal`.

The simulator browser tab schedules periodic sends. Each one-shot or periodic send calls `POST /api/messages/{id}/send`. The simulator backend sends one message per request. TCP sends use the connection accepted by the listener and return an error while RBI is disconnected. The browser keeps sending at the configured interval after errors, and delivery resumes when RBI reconnects. Closing the tab stops its schedules. UDP uses its own destination.

Send TCP messages in **Fields + body** mode and set the message type. The example sequence expects `SIM_OPEN`, `SIM_IDENTIFY`, and `SIM_READY` within five seconds of `SIM_OPEN`. The threshold expects any two distinct types from `SIM_HELLO`, `SIM_STATUS`, and `SIM_CAPABILITIES` within three seconds of its first match.

Configure message types, durations, thresholds, and replies under `radar.mry.handshake` in [application.yml](backend/src/main/resources/application.yml). An expectation advances silently by default. Set `echo: true` to return the incoming payload bytes, or set `reply` to the ID of a custom reply. Each custom reply defines its message name, type, code, optional subcode, and optional hex body. It inherits radar ID and radar type from the request. The codec encodes the complete reference message with direction `SENT` before TCP framing. The simulator displays the latest reply in hex.

The configuration compiles into the Kotlin DSL when the client is constructed. When a message advances multiple rules, a configured reply takes precedence over an echo. An expired attempt clears the affected rule so its next match can open a new window.

`GET /api/v1/mry-connection` exposes the current MRY connection status. The radar records page reads it through its own origin. The simulator reads the same status from RBI using `SIM_RBI_BASE_URL` while a TCP client is attached. Both pages show a check when RBI reports `HANDSHAKE`.

## Verification

Run `:rbi-backend:test` with the root Gradle wrapper. The controller, service, and ingest integration tests use MongoDB Testcontainers and require Docker. `ReferenceMessageCodecTest` covers reference header parsing and `MryConnectionTest` checks the configured replies on a loopback TCP socket.
