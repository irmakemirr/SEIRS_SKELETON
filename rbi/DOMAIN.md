# RBI domain

RBI receives radar messages, stores records, and lets users browse and inspect them.

## Radar records

- A record has an identifier, an action time, and a message. The message contains the raw payload and searchable metadata: message name and type, radar type and ID, direction, message code, and an optional subcode.
- Direction is `RECEIVED` or `SENT`. For messages received by the reference listeners, action time comes from the receiver's UTC clock and is stored with millisecond precision.
- A recognized parse failure preserves the raw payload and saves a record with fallback metadata, including `UNPARSED` for the message name and type.

## Record browsing

- `GET /api/v1/radar-records` lists summaries. Repeated values for one filter are alternatives. Filters on different fields are combined. Results are ordered by action time descending, then record ID descending.
- To request the next page, send the response's `nextAnchorId` and `nextAnchorValue` together as `anchorId` and `anchorValue`.
- `GET /api/v1/radar-records/{id}` returns record detail. The service supports payload decoding through a decoder interface and uses a no-op implementation by default.

## Reference and intranet inputs

The reference accepts locally simulated messages. In the intranet project, MRY is an external TCP server listening on port `8081`. Confirm the MRY message contract with the maintainer before using it in an implementation.

In the reference environment, the simulator stands in for MRY. RBI initiates the TCP connection to the endpoint stored in MongoDB. Updating that endpoint while RBI runs replaces the socket and starts a fresh handshake.

Either an ordered subsequence or a threshold of distinct expected SSM message IDs can complete the handshake. Each rule's time window starts with its first matching message. The default is to advance silently. An expectation can explicitly request an echo or identify a response message from the same SSM catalog.

An expired window clears its rule's progress and allows another attempt on the same socket. Once a rule completes, the connection moves from `CONNECTED` to `HANDSHAKE` and stops evaluating startup rules. A new socket starts with fresh rules. Incoming messages continue into the regular record flow throughout the session.
