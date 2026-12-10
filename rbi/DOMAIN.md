# RBI domain

RBI manages station connections, receives radar messages, stores records, and lets users browse and inspect them.

## Connection management

RBI groups its connection integrations by their relationship to the station's node.

| Scope | Relationship | Examples |
| --- | --- | --- |
| Local | Integration within the same logical node | MRY, RKB |
| Nodal | Integration with an RBI in another node | Peer RBI |
| External | Integration with a system outside this RBI node topology | JREAP, ASTERIX, AWCIES |

A local integration can run on a separate host within the same logical node. Proposed session behavior is described in the [startup sequence proposal](STARTUP-SEQUENCE.md).

**Connection management** offers separate Local, Nodal, and External screens. Each screen lists, creates, edits, and deletes records in its own group. A record contains a database ID, user-defined unit ID, name, IP address, port, type, and optional sub-type. RBI assigns the database ID at creation and keeps it on edits. Saving a record requires a unit ID and a numeric IPv4 or IPv6 address.

The Local list loads saved configuration on page load and refreshes it after a write from that screen. The server pushes connection status changes separately. Red means `NOT_CONNECTED`, yellow means `HANDSHAKE_PENDING` (Handshake waiting), and green means `CONNECTED`. TCP up starts in Handshake waiting. An assigned handshake must complete before the row turns green. RBI selects a profile by connection category, type, and sub-type. A connection without a matching profile stays in Handshake waiting and keeps receiving messages. The operations team owns handshake rule definitions. Nodal and External screens manage configuration records.

## Super Set Message

RBI uses Super Set Message (SSM) as its message model across connection groups. Binary payloads from TCP frames are parsed according to the applicable message format. The reference implementation decodes the simulator's SSM header and retains the body as raw bytes.

## Radar records

- A record has an identifier, an action time, and a message. The message contains the raw payload and searchable metadata: message name and type, radar type and ID, direction, message code, and an optional subcode.
- Direction is `RECEIVED` or `SENT`. For messages received by the reference listeners, action time comes from the receiver's UTC clock and is stored with millisecond precision.
- A recognized parse failure preserves the raw payload and saves a record with fallback metadata, including `UNPARSED` for the message name and type.

## Record browsing

- `GET /api/v1/radar-records` lists summaries. Repeated values for one filter are alternatives. Filters on different fields are combined. Results are ordered by action time descending, then record ID descending.
- To request the next page, send the response's `nextAnchorId` and `nextAnchorValue` together as `anchorId` and `anchorValue`.
- `GET /api/v1/radar-records/{id}` returns record detail. The service supports payload decoding through a decoder interface and uses a no-op implementation by default.

## Reference and intranet inputs

The reference accepts locally simulated messages. In the intranet project, MRY runs as a separate TCP server listening on port `8081`. Confirm the MRY message contract with the maintainer before using it in an implementation.

In the reference environment, RBI initiates a TCP session for each local record. Creating a record opens a connection, changing its address, port, or type starts a fresh session, and deleting it drops the session.

Either an ordered subsequence or a threshold of distinct expected SSM message IDs can complete the handshake. Each rule's time window starts with its first matching message. The default is to advance silently. An expectation can explicitly request an echo or identify a response message from the same SSM catalog.

An expired window clears its rule's progress and allows another attempt on the same socket. Once a rule completes, the connection moves from `HANDSHAKE_PENDING` to `CONNECTED` and stops evaluating startup rules. A new socket starts with fresh rules. Incoming messages continue into the regular record flow throughout the session, including while a connection is waiting for a profile or handshake.
