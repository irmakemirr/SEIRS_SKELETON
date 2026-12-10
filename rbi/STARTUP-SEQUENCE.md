# Connection startup sequence

This proposal extends the reference handshake into reusable infrastructure for integrations with different startup rules. Each configured link has an independent lifecycle. RBI groups its [connection integrations](DOMAIN.md#connection-management) into local, nodal, and external. The examples below use the reference simulator and synthetic message IDs.

## Reference behavior

The [shared handshake engine](../common/src/main/kotlin/com/seirs/common/handshake/Handshake.kt) already supports an ordered subsequence and a threshold of distinct expected IDs, with one time window per rule. `anyOf` completes when any configured rule completes. Intervening messages can be skipped. When several rules advance on the same message, an explicit response takes precedence over an echo. An expectation can also advance silently.

The [reference local TCP adapter](backend/src/main/kotlin/com/seirs/radar/connections/local/application/LocalTcpConnection.kt) creates a new handshake engine per MRY session, stops evaluating rules once they complete, and continues recording inbound frames throughout. It currently evaluates every rule for each recognized ID while the handshake is pending. It publishes completion after placing a required reply in the outbound queue. The local connection list uses the canonical state names. The simulator status endpoint uses the compatibility values shown below.

| Proposed state | Meaning | Current MRY API value with the corresponding intent |
| --- | --- | --- |
| `NOT_CONNECTED` | The transport session is down. | `DISCONNECTED` |
| `HANDSHAKE_PENDING` | The transport session is up and startup is in progress. | `CONNECTED` |
| `CONNECTED` | The configured startup rules have completed, including any required local writes. | `HANDSHAKE` |

Keep the existing API values at the MRY adapter boundary during migration.

## Session lifecycle

```mermaid
stateDiagram-v2
    state "Not connected" as Down
    state "Handshake pending" as Pending
    state "Connected" as Ready

    [*] --> Down
    Down --> Pending: Transport up and fresh session created
    Pending --> Pending: More messages needed or rule window expired
    Pending --> Ready: Rules satisfied and required writes succeeded
    Pending --> Down: Transport closed during startup
    Ready --> Down: Transport down or session replaced
```

The transport adapter identifies a logical link with a stable `connectionId` and supplies a new `sessionId` for each accepted or opened session. The startup coordinator creates fresh rule progress on transport up. It serializes frame, timer, write-result, and close events for each link and processes them only for the current session. Different links progress independently. Session replacement retires the previous session and its timers before opening fresh progress. Late events from the previous session are discarded.

Rule windows use a monotonic clock and begin at each rule's first match. An expired rule can restart on the same session, including on the frame that discovers the expiry. A separate, optional startup deadline begins at transport up and can expire even if the peer stays silent. A failed required write or an expired startup deadline retires the startup attempt and requests closure through the adapter. The transport close event clears state and publishes `NOT_CONNECTED`. An outbound adapter owns reconnect scheduling. An inbound adapter resumes waiting for the peer.

The adapter feeds handshake candidates from its existing receive path and continues to pass frames to the integration's normal handlers. The reference recorder continues to receive frames during startup. A consumer that requires a ready link can use the canonical state to gate its own work. A profile whose protocol opens with a local message can have the adapter send it after receive handling and session state are ready.

## Message lookup and completion

```mermaid
sequenceDiagram
    participant Peer as Reference peer
    participant Adapter as Transport adapter
    participant Startup as Startup coordinator
    participant Engine as Shared rule engine

    loop For each new transport session
        Adapter->>Startup: Transport up for connectionId and fresh sessionId
        Startup->>Engine: Create progress from the compiled profile
        loop While handshake is pending
            Peer->>Adapter: Inbound frame
            Adapter->>Startup: Connection ID, session ID, and normalized message ID
            Startup->>Engine: Look up candidates and advance eligible rules
            Engine-->>Startup: Rule result and optional reply
            opt Reply required
                Startup->>Adapter: Write reply for this session
                Adapter->>Peer: Reply frame
                Adapter-->>Startup: Local write result
            end
        end
        alt Rules satisfied and required writes succeeded
            Startup-->>Adapter: Connected
        else Required write failed or startup deadline expired
            Startup->>Adapter: Close this session
        else Peer disconnects during startup
            Peer-->>Adapter: Transport closes
        end
        Adapter->>Startup: Transport down for this session
        Startup-->>Adapter: Not connected
    end
```

- Compile an immutable index per profile from the IDs in rule expectations. Each `messageId` maps to its candidate rule indices in declaration order, with one entry per rule even if the ID appears more than once in a sequence. Sessions can share the index and keep separate progress. An ID absent from the profile produces a lookup miss and skips rule evaluation.
- Before evaluating a candidate, clear its progress if its window has expired. An ordered rule still checks its next expected step. A distinct rule can use a per-rule map keyed by ID for the expected action and a session-local set for IDs already seen. Lazy expiry keeps unrelated IDs off the rule path and preserves matching behavior. The startup deadline uses its own timer.
- Preserve ordered-subsequence, distinct-threshold, and `anyOf` behavior as well as reply precedence. The engine returns an action. The adapter retains the original frame or decoded fields needed to build its reply. Use one ordered reply path per session. Keep the link pending while writes required by startup are in flight. Publish connected after the rule match and successful completion of those writes. Local write completion confirms the adapter's write result. A profile that requires peer confirmation includes an explicit inbound expectation for it.
- Validate profiles at load time and use an immutable snapshot for each session. Preserve the existing checks for empty rules, invalid durations or thresholds, and conflicting replies. The integration validates that referenced receive and response IDs exist in its catalog. A replacement session picks up the latest valid profile.

For a synthetic profile with `OPEN → READY` and `atLeastDistinct(2, HELLO, READY, STATUS)`, `READY` selects both rules. The first advances only when it expects `READY`, and the second counts it once per window. `DATA` selects zero rules. After `CONNECTED`, the adapter can skip startup-specific ID extraction as well as lookup.

## Product-line boundary

| Owner | Responsibility |
| --- | --- |
| `:common` handshake package | Rule DSL, compiled lookup, per-session rule evaluation, and match and reply results. |
| `:common` SSM package | Reference codec, catalog lookup, response encoding, and compilation of SSM expectations into handshake rules. |
| Startup coordinator | Reusable per-link session lifecycle, startup deadline, write completion, and state transitions. Keep adapter calls behind a small interface. |
| Integration in RBI | Link identity, catalog and profile selection, transport and retry behavior, frame handling, and normal message handling. |
| Product consuming connection state | Decide which links are required for a feature. Any aggregate readiness should derive from per-link states and the product's configured dependencies. |

Use the reference simulator as the first adapter. Compare the indexed evaluator with the existing tests and verify lookup misses, repeated IDs in ordered rules, shared IDs across rules, and expiry at the exact window boundary. Exercise two concurrent links, silent-peer deadlines, final-response write failure, and reconnect with stale callbacks. Record state transition reasons and pending duration per link to distinguish transport failure from a startup sequence that has stalled.

The maintainer still needs to confirm each integration's initiator, message and reply contract, startup deadline, and any feature that depends on aggregate readiness. This proposal uses the reference recorder's current handling of frames during startup as its baseline.
