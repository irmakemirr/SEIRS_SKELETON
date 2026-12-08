# RBI technical notes

## Entry points

Backend sources live under `backend/src/main/kotlin/com/seirs/radar/`.

| Area | Start here |
| --- | --- |
| HTTP API and DTOs | `records/http/RadarRecordController.kt` and `records/http/RadarRecordDtos.kt` |
| Record operations and detail decoding hook | `records/application/RadarRecordService.kt` and `records/application/RadarMessageDecoder.kt` |
| Reference ingest | `records/ingest/RadarIngestListeners.kt` and `records/ingest/RadarMessageIngest.kt` |
| MRY TCP connection and endpoint storage | `external/mry/MryConnection.kt` and `external/mry/persistence/MryEndpointStore.kt` |
| MRY handshake configuration and SSM mapping | `external/mry/handshake/MryHandshakeConfiguration.kt` and `external/mry/handshake/SsmMessageCatalog.kt` |
| Shared handshake DSL and state machine | [`common` handshake package](../common/src/main/kotlin/com/seirs/common/handshake) |
| MRY status API | `external/mry/http/MryConnectionStatusController.kt` |
| Persistence and pagination | `records/persistence/RadarRecordDocument.kt` and `records/persistence/RadarRecordQueryRepository.kt` |

The [reference message codec](message-parser/src/main/kotlin/com/seirs/radar/parser/ReferenceMessageCodec.kt) lives in the sibling `message-parser/` source directory. The backend compiles those sources into its main source set. The ingest adapter maps the parsed header and raw bytes to `NewRadarRecord` and passes it to `RadarRecordService`, which owns persistence.

The browser UI lives in `frontend/public/index.html` and `frontend/public/records.js`.

## Runtime

- The backend uses WebFlux, Kotlin coroutines, and reactive MongoDB. The `radar_records` collection stores payload bytes as binary data and has a compound index for the descending action time and ID sort.
- Reference ingest uses Reactor Netty listeners. TCP `9000` uses a four-byte big-endian length prefix and UDP `9001` treats each datagram as one message. Listener settings live under `radar.ingest` in [application.yml](backend/src/main/resources/application.yml).
- [Compose](docker-compose.yml) runs the backend, Nginx frontend, and MongoDB 8. MongoDB data persists in the `mongo-data` volume. Nginx proxies `/api/` to `rbi-backend:8080`.
- Use [.env.example](.env.example) to find local port and database settings. RKB reaches RBI via the published backend API port when both stacks run locally.

## MRY handshake in the reference environment

RBI reads the MRY address from the `mry_connection_settings` collection in its MongoDB database, using the document with `_id: "mry"`. On first use, `RADAR_MRY_HOST` and `RADAR_MRY_PORT` seed that document. The reference defaults are `127.0.0.1:9100` for a host-based run and `simulator:9100` in Compose. Subsequent starts reuse the persisted address. RBI retries failed connections and logs `CONNECTED`, `HANDSHAKE`, and `DISCONNECTED`.

Update the document atomically in MongoDB to change the address while RBI is running. In `mongosh`, select the RBI `radar` database and run the following command.

```javascript
db.mry_connection_settings.updateOne(
  { _id: "mry" },
  { $set: { host: "simulator", port: 9100 } },
  { upsert: true },
)
```

RBI checks for changes once per `radar.mry.endpoint-refresh-interval`, which defaults to one second. A changed address closes the previous socket and starts a new handshake. An unchanged address leaves the existing socket in place.

Use the shared network settings from `simulator/.env.example` in `simulator/.env`. Match `SIM_LISTENER_PORT` to the port stored in MongoDB. Run `docker compose up -d` from `rbi/` first, then from `simulator/`. The simulator joins `rbi_default` and accepts connections once listening is enabled in the UI.

Standalone simulator runs use the default Compose network settings. The TCP listener binds to loopback by default, and UDP messages can reach RBI's published UDP port through `host.docker.internal`.

The simulator browser tab schedules periodic sends. Each one-shot or periodic send calls `POST /api/messages/{id}/send`. The simulator backend sends one message per request. TCP sends use the connection accepted by the listener and return an error while RBI is disconnected. The browser keeps sending at the configured interval after errors, and delivery resumes when RBI reconnects. Closing the tab stops its schedules. UDP uses its own destination.

Use the simulator's TCP presets. The example sequence expects `mry.open`, `mry.identify`, and `mry.ready` within five seconds of `mry.open`. The threshold expects any two distinct IDs from `mry.hello`, `mry.status`, and `mry.capabilities` within three seconds of its first match. RBI resolves reference message codes and optional subcodes to IDs from [SSM.json](backend/src/main/resources/SSM.json). The bundled catalog defines the reference simulator messages. The intranet catalog format and message IDs require confirmation before integrating the intranet parser.

Configure IDs, durations, and thresholds under `radar.mry.handshake` in [application.yml](backend/src/main/resources/application.yml). Each expectation uses `ssm-message-id` and advances silently by default. Set `echo: true` to return the incoming bytes, or set `reply-ssm-message-id` to reference a response in `SSM.json`. An SSM response inherits radar ID and type from the request and is sent with direction `SENT`. The simulator displays the latest response in hex.

The configuration compiles into the Kotlin DSL when the client is constructed. When a message advances multiple rules, a configured reply takes precedence over an echo. An expired attempt clears the affected rule so its next match can open a new window.

`GET /api/v1/mry-connection` exposes the current MRY connection status. The radar records page reads it through its own origin. The simulator reads the same status from RBI using `SIM_RBI_BASE_URL` while a TCP client is attached. Both pages show a check when RBI reports `HANDSHAKE`.

## Verification

Run `:common:test` and `:rbi-backend:test` with the root Gradle wrapper. The RBI integration tests use MongoDB Testcontainers and require Docker. `MryConnectionTest` checks catalog matching, replies, and endpoint changes on loopback TCP sockets. `MryEndpointStoreIT` verifies endpoint persistence in MongoDB.
