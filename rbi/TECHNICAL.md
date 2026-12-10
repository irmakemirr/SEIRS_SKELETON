# RBI technical notes

## Entry points

Backend sources live under `backend/src/main/kotlin/com/seirs/radar/`.

| Area | Start here |
| --- | --- |
| RBI connection integrations | [`connections/`](backend/src/main/kotlin/com/seirs/radar/connections) |
| HTTP API and DTOs | `records/http/RadarRecordController.kt` and `records/http/RadarRecordDtos.kt` |
| Record operations and detail decoding hook | `records/application/RadarRecordService.kt` and `records/application/RadarMessageDecoder.kt` |
| Reference ingest | `records/ingest/RadarIngestListeners.kt` and `records/ingest/RadarMessageIngest.kt` |
| Local connections and MongoDB storage | `connections/local/application/LocalConnections.kt` and `connections/local/persistence/LocalConnectionStore.kt` |
| Connection CRUD API and shared record shape | `connections/http/ConnectionCrudController.kt` and `connections/persistence/ConnectionStore.kt` |
| Local TCP transport and connection wiring | `connections/local/application/LocalTcpConnection.kt` and `connections/local/application/LocalConnectionsConfiguration.kt` |
| Reference message codec and catalog | [`message-codec` library](../message-codec/) |
| Shared handshake DSL, rule compiler, and state machine | [`common` handshake package](../common/src/main/kotlin/com/seirs/common/handshake) |
| Local connection events | `connections/local/http/LocalConnectionController.kt` and `frontend/public/connections.js` |
| Persistence and pagination | `records/persistence/RadarRecordDocument.kt` and `records/persistence/RadarRecordQueryRepository.kt` |

The ingest adapter uses `:message-codec` to parse reference SSM headers, maps the parsed header and raw bytes to `NewRadarRecord`, and passes it to `RadarRecordService`, which owns persistence.

The records UI lives in `frontend/public/index.html` and `frontend/public/records.js`. **Connection management** links to `frontend/public/local-connections.html`, `nodal-connections.html`, and `external-connections.html`. The three screens use the shared `connections.js` for the base form and table.

Nginx serves the static frontend with `Cache-Control: no-cache` so browsers revalidate their copies. The connection screens reference a versioned script URL. Update its version when releasing a breaking change to the connection API or event stream.

The `connections/` package in `:rbi-backend` groups integrations into `local`, `nodal`, and `external`. Each group owns its own application logic, HTTP API, and persistence. MRY is handled in `connections/local/application`.

## Runtime

- The backend uses WebFlux, Kotlin coroutines, and reactive MongoDB. The `radar_records` collection stores payload bytes as binary data and has a compound index for the descending action time and ID sort.
- Reference ingest uses Reactor Netty listeners. TCP `9000` uses a four-byte big-endian length prefix and UDP `9001` treats each datagram as one message. Listener settings live under `radar.ingest` in [application.yml](backend/src/main/resources/application.yml). Set `radar.ingest.ip` to a numeric bind address. The default is `0.0.0.0`.
- [Compose](docker-compose.yml) runs the backend, Nginx frontend, and MongoDB 8. MongoDB data persists in the `mongo-data` volume. Nginx proxies `/api/` to `rbi-backend:8080`.
- Use [.env.example](.env.example) to find local port and database settings. RKB reaches RBI via the published backend API port when both stacks run locally.

## Connection storage and events

The connections use separate MongoDB collections `local_connections`, `nodal_connections`, and `external_connections`. The base document fields are `_id` (exposed as `id`), `unitId`, `name`, `ip`, `port`, `type`, and `sub-type`. RBI creates a string UUID for each new record. Operators enter `unitId` as text, which preserves leading zeroes. The runtime uses numeric IP addresses directly and tracks active local sessions by database ID.

The application starts with the records present in the three current collections. The local adapter opens a TCP session for each local record and uses the compiled rules for its type and sub-type. Editing the type or sub-type opens a new session with the resulting profile. TCP up reports `HANDSHAKE_PENDING`, including when the session has no assigned rules. Frame ingestion runs throughout the session. For the reference simulator, enter its container IP on the shared RBI network and the port shown by its TCP listener. Container IPs can change when Compose recreates a container.

Each group exposes `GET` and `POST` at `/api/v1/{group}-connections` and `GET`, `PUT`, and `DELETE` at `/api/v1/{group}-connections/{id}`, where `group` is `local`, `nodal`, or `external`. The write body contains `unitId`, `name`, `ip`, `port`, `type`, and optional `sub-type`. Both `POST` and `PUT` require a numeric IPv4 or IPv6 address and a port between 1 and 65535. To migrate an older record with a hostname, replace only its `ip` value with the verified address through MongoDB and restart RBI. Validation errors contain a `detail` message for the form.

Each screen reads its configured list through REST at page load and after a successful write from that screen. `GET /api/v1/local-connections/events` returns `text/event-stream`. Each data event contains one `id` and `status`. A new subscription receives the current status for each active record, then individual changes. The browser updates status cells by ID and gets the configured rows from REST. SSE comments keep idle proxy connections open.

## MRY handshake in the reference environment

See the [connection startup sequence proposal](STARTUP-SEQUENCE.md) for the reusable session lifecycle and message lookup design.

Use the shared network settings from `simulator/.env.example` in `simulator/.env`. Run `docker compose up -d` from `rbi/` first, then from `simulator/`. Set Listen IP in the simulator to its interface address or `0.0.0.0` for all IPv4 interfaces. The Local connection record uses the simulator's reachable container IP and the same TCP port. The simulator joins `rbi_default` and accepts connections once listening is enabled in the UI.

The simulator uses `SIM_LISTENER_IP` and `SIM_LISTENER_PORT` as initial TCP listener values. The UDP target takes a numeric IP through the UI or `SIM_TARGET_IP`. For a shared Compose network, use RBI's container IP for the UDP target and in `SIM_RBI_BASE_URL`. A standalone run without Compose uses loopback defaults.

The simulator browser tab schedules periodic sends. Each one-shot or periodic send calls `POST /api/messages/{id}/send`. The simulator backend sends one message per request. TCP sends use the connection accepted by the listener and return an error while RBI is disconnected. The browser keeps sending at the configured interval after errors, and delivery resumes when RBI reconnects. Closing the tab stops its schedules. UDP uses its own destination.

Use the simulator's TCP presets. The example sequence expects `mry.open`, `mry.identify`, and `mry.ready` within five seconds of `mry.open`. The threshold expects any two distinct IDs from `mry.hello`, `mry.status`, and `mry.capabilities` within three seconds of its first match. The codec library resolves reference message codes and optional subcodes to IDs from its bundled [SSM.json](../message-codec/src/main/resources/com/seirs/messagecodec/SSM.json). The bundled catalog defines the reference simulator messages. The intranet catalog format and message IDs require confirmation before integrating the intranet parser.

In [application.yml](backend/src/main/resources/application.yml), define each profile under `handshake_sequence → category → type → subtype → rules`. RBI reads `local` for its local TCP sessions. The `external` and `nodal` branches are available for future transport integrations. Match the stored type and sub-type exactly. Use quoted bracket keys such as `"[Radar 3]"` and `"[Variant.A]"` to preserve spaces and punctuation. A blank sub-type selects the `default` key. A populated sub-type requires its own matching key. The bundled simulator profile lives under `local → MRY → default`.

Each expectation uses `ssm-message-id` and advances silently by default. Set `echo: true` to return the incoming bytes, or set `reply-ssm-message-id` to reference a response in `SSM.json`. An SSM response inherits radar ID and type from the request and is sent with direction `SENT`. The simulator displays the latest response in hex.

At startup, RBI loads the codec library's bundled catalog and calls the shared handshake rule compiler for each local profile. RBI supplies the catalog functions that validate expected and response IDs. When a message advances multiple rules, a configured reply takes precedence over an echo. An expired attempt clears the affected rule so its next match can open a new window.

The simulator uses `SIM_RBI_BASE_URL` to read `GET /api/v1/mry-connection`. The compatibility endpoint prefers the MRY record with ID `mry` when present and otherwise uses the first MRY record by name and ID. It retains `DISCONNECTED`, `CONNECTED`, and `HANDSHAKE` as its response values.

## Verification

Run `:message-codec:test`, `:common:test`, and `:rbi-backend:test` with the root Gradle wrapper. The RBI integration tests use MongoDB Testcontainers and require Docker. `MryConnectionTest` checks catalog matching, replies, endpoint replacement, subtype profile selection, and SSE status updates on loopback TCP sockets. `ConnectionCrudIT` verifies CRUD, collection isolation, empty state behavior, and local SSE updates.
