# FleetMan API contracts for partner systems

FleetMan (YowLink group G4) manages vehicles, drivers, their availability and the missions they carry out.
These two contracts let the other YowLink systems use those services:

| File | Format | What it describes |
|---|---|---|
| [`fleetman-partner-api.v1.yaml`](fleetman-partner-api.v1.yaml) | OpenAPI 3.1 | REST API: read capacity, request an assignment, follow missions, report incidents, read KPIs |
| [`fleetman-events.v1.asyncapi.yaml`](fleetman-events.v1.asyncapi.yaml) | AsyncAPI 3.0 | Kafka events FleetMan publishes (and those it consumes) |
| [`fleetman-partner-api.v1.html`](fleetman-partner-api.v1.html) | HTML | Readable version of the REST contract (open it in a browser) |

Status: **version 1, draft to agree with the consuming groups**. Every operation and event says whether it
already exists in FleetMan (`backed` / `published`) or has to be built (`planned`). Nothing in a `planned`
item is available yet.

## 1. Who uses what

| Partner | Calls (REST) | Listens to (Kafka) |
|---|---|---|
| G1 central core | `GET /availability`, `POST /assignment-requests`, `GET /missions/{id}` | `fleet.assignment-request.decided`, `fleet.mission.status-changed` |
| TiiBnTick (G4) | `PUT /missions/{id}/links`, `GET /missions/{id}` | `fleet.mission.stop-updated` |
| G3 Geofence | `PUT /missions/{id}/links`, `POST /incidents` | `fleet.mission.status-changed`, `fleet.vehicle.status-changed` |
| G6 AI core | `GET /missions`, `GET /kpis/fleets/{id}`, `POST /reassignment-suggestions` | `fleet.mission.status-changed`, `fleet.incident.reported` |

## 2. Getting access

1. The partner team asks the FleetMan team for a client, naming the operations it needs.
2. FleetMan registers the client in the Yowyob Kernel and returns a **client id and secret** with the
   matching **scopes** (`availability.read`, `assignment.write`, ...).
3. A company using FleetMan authorises the partner for its fleets. A partner only ever sees the fleets of
   the companies that authorised it.

## 3. Calling the API

Base URL: `https://traefikdev.yowyob.com/fleet-management/api/partner/v1` (always through the API gateway).

Get a token (OAuth 2.0 client credentials), then send it on every call. The token URL below is an
assumption to confirm with the Kernel team (see section 8):

```bash
TOKEN=$(curl -s -X POST https://kernel-core.yowyob.com/kernel-api/oauth2/token \
  -d grant_type=client_credentials -d client_id=$CLIENT_ID -d client_secret=$CLIENT_SECRET \
  -d scope="availability.read assignment.write mission.read" | jq -r .access_token)

curl -H "Authorization: Bearer $TOKEN" \
  "$BASE/availability?from=2026-11-25T08:00:00%2B01:00&to=2026-11-25T12:00:00%2B01:00&fleetId=$FLEET"
```

### Rules every partner must follow

| Rule | Why |
|---|---|
| Send an `Idempotency-Key` (a new UUID per action) on every `POST`/`PUT`, and reuse the same key when you retry | A retry after a timeout or a lost answer returns the stored answer instead of doing the action twice |
| Send `X-Correlation-Id` with your own flow id | FleetMan echoes it in the events the request triggers |
| Branch on the error `code`, never on the `detail` text | Codes are stable; texts are in French and may change |
| Ignore unknown fields | FleetMan may add fields within version 1 |
| On `429`, wait `Retry-After` seconds | Rate limit per partner, or the same key still being processed |
| Times: ISO-8601 with offset for slots, UTC for instants | `2026-11-25T08:00:00+01:00`, `2026-11-25T07:00:00Z` |

### Errors

Errors use RFC 9457 Problem Details with a FleetMan `code`:

```json
{ "type": "about:blank", "title": "Conflict", "status": 409, "code": "TRP_013",
  "detail": "Ce véhicule est déjà engagé (trajet ou affectation à un autre conducteur) sur ce créneau horaire." }
```

| Status | Meaning | Examples of `code` |
|---|---|---|
| 400 | Invalid input (`fields` lists each invalid field) | |
| 401 | Missing or expired token | `AUTH_001`, `AUTH_005` |
| 403 | Scope missing or resource outside the authorised companies | |
| 404 | Unknown or not visible | |
| 409 | State does not allow it (slot taken, mission already departed) | `TRP_013` vehicle busy, `TRP_014` driver busy |
| 422 | A FleetMan rule refuses it | `DRV_011` licence category, `DRV_026` other fleet |
| 429 | Too many requests | |

## 4. Example: G1 gets a delivery carried out

1. `GET /availability?from=…&to=…&fleetId=…` shows the free vehicles and drivers on the slot.
2. `POST /assignment-requests` with an `Idempotency-Key`, the slot, the mission (object, departure, stops
   with parcel ids) and optionally a preferred vehicle and driver. Answer `202`, status `PENDING`.
3. The fleet manager accepts or refuses it in FleetMan; FleetMan re-checks every rule at that moment.
4. FleetMan publishes `fleet.assignment-request.decided` (`ACCEPTED` with the `missionId`, or `REFUSED` with
   a `refusalCode`). G1 can also read `GET /assignment-requests/{id}`.
5. G1 follows the mission with `fleet.mission.status-changed` (departed, arrived, completed) and
   `GET /missions/{id}`.

FleetMan keeps the last word on its resources: nothing is assigned without its agreement.

## 5. Events

Topics: `operation-events-topic` (maintenances, incidents), `fleet-mission-events` (missions, assignment
requests), `fleet-resource-events` (vehicles). Each record carries the versioned envelope
(`eventId`, `eventType`, `eventVersion`, `occurredAt`, `source`, `tenantId`, `correlationId`, `payload`) and
the headers `event-id`, `event-type`, `event-version`, `content-type`.

- Route on `eventType` + `eventVersion`; skip versions you do not know.
- De-duplicate on `eventId` (delivery is at least once).
- After a gap, re-read the state through the REST API.

Details and examples: [`fleetman-events.v1.asyncapi.yaml`](fleetman-events.v1.asyncapi.yaml) and
[`../events.md`](../events.md).

## 6. Versioning commitments

- The version is in the URL (`/api/partner/v1`) and in each event (`eventVersion`).
- Within a version FleetMan only adds optional fields, operations or events.
- A breaking change (field removed or renamed, meaning changed) creates `v2`. `v1` keeps working for at
  least one semester, and partners are told before.

## 7. Implementation status

| Item | Status |
|---|---|
| Fleets, vehicles, drivers, availability, missions (read), positions, incidents (read and report), KPIs | Backed by existing FleetMan services: only the partner routes, scopes and field mapping remain |
| Assignment requests, mission links, reassignment suggestions | Planned |
| Events `fleet.maintenance.created`, `fleet.incident.reported` | Published today |
| Events on missions, assignment requests, vehicle status | Planned |

## 8. To agree with the other groups

- Names and fields of the planned events (G1 has its own naming; one shared convention is needed).
- How G1 identifies orders (`externalRef`), and the expiry of an undecided request.
- The identifiers TiiBnTick (parcels) and G3 (tracked objects) will send in `links`.
- The token issuance through the Kernel (client credentials) for machine clients.
