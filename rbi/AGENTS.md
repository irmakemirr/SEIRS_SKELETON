# RBI agent guide

Follow the [repository guide](../AGENTS.md) for working conventions.

- Read [DOMAIN.md](DOMAIN.md) for connection management, radar records, ingest behavior, and the observable API contract.
- Read [TECHNICAL.md](TECHNICAL.md) for entry points, persistence, Compose, and tests.
- Place RBI connection integrations under `connections/local`, `connections/nodal`, or `connections/external` according to their relationship to the station's node.
- Keep each connection group's collection and group-specific behavior in its own package. The three groups share the base CRUD fields and HTTP behavior while their contracts match.
- Check the RKB client and its tests when changing an RBI endpoint consumed by RKB.
- Update the relevant RBI notes alongside behavior or implementation changes.
