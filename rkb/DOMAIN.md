# RKB domain

RKB is an application scaffold. Its current feature lets users check whether RKB can reach the RBI backend and see the status RBI reports.

- `GET /api/v1/rbi-status` returns HTTP 200 with `reachable: true` and the health status read from RBI when the upstream call succeeds.
- When the upstream call fails with an `UpstreamServiceException`, the endpoint returns HTTP 200 with `reachable: false` and `status: "UNREACHABLE"`.
- RKB's own `/actuator/health` is independent of RBI reachability.
