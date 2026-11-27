# Real-time printing host integration

QQQ Printing 1.1.2 (the released library is [1.1.2](https://git.kof22.com/QRun-IO/qbit-printing/releases/tag/v1.1.2))
implements native printing extension **2.4.0** (wire envelope v1), paired with Windows
connector **1.2.1**; connector 1.0.1 remains compatible. Upgrade the server before the connector; a real-time connector
rejects a server that advertises only extension 1.x. There is no timed job/control
polling fallback.

## Connection and authorization

The Windows service initiates `wss://<qqq-origin>/qqq/v1/qbit/printing/device/realtime`
using subprotocol `qqq-printing.v1`. No facility listener or inbound firewall rule
is required. Plain WebSocket is allowed only for explicit loopback development.
Configure the cloud ingress to forward WebSocket upgrades, preserve the original
HTTPS origin and allow the configured heartbeat interval/timeout.

The service discovers authentication through the QQQ UI/UX API and uses the
standard current QQQ session, client channel and approved bound-device proof.
Credentials are not URL parameters. Device proof does not replace the user's
authority. The server validates the current session, user/tenant, channel policy
and operation permissions; socket establishment does not grant permanent rights.
Session expiry, logout, revocation and permission denial require correction or
sign-in through the configured QQQ provider. Reconnect cannot bypass them.

A print station holds the connection with the bearer token of its own identity instead of a
session cookie (exactly one of the two is accepted, and a bearer token only for a station).
The token is verified again on every frame: when it expires the connection ends, and the
station reconnects with a new token. See [print station identity](STATION-IDENTITY.md).

Register the route provider alongside the ordinary native QQQ endpoints:

```java
server.withAdditionalRouteProviders(List.of(existingHttpRoutes,
   new PrintingRealtimeRoutes(printingService)));
```

Use the **same PrintingService instance** in the QBit configuration and route
provider. `PrintingLocalHost.configure` shows the complete launcher integration.
The native HTTP claim route requires a connected socket that has applied the
current desired state and settings. Registering just the older HTTP provider is
insufficient. Close the provider when its host stops.

## Independent control and document lanes

The socket carries small JSON state, commands, inventory, heartbeats, job events
and durable receipts. A job notification triggers a finite HTTP claim drain;
an empty queue waits for another push. No timer repeatedly fetches claims or
commands. Heartbeats, session renewal and reconnect backoff are lifecycle work,
not job polling.

Documents use separate outbound same-origin HTTPS transfers. The Windows service
streams them to protected staging files and checks declared length and SHA-256
before native submission. The socket reader remains active during a slow download.
PDF rendering and ZPL spooling receive the verified file rather than a base64
payload in the control pipe. Limits bound staging, messages and concurrency.

Receipts remain on disk until the server acknowledges their committed IDs. A
reconnect resynchronizes current state/settings and replays retained receipts.
An interrupted native submission remains uncertain and is never automatically
reprinted. A successful spooler submission does not prove paper physically printed.

## Native administrator settings

Printing home links to two standard QQQ processes. They enforce current
administrator and tenant access on the backend as well as in metadata:

- **Printing connection and limits**: PDF/ZPL size, copies, staging space,
  concurrent downloads/prints, bandwidth, request/download timeouts, heartbeat,
  reconnect backoff/jitter, acknowledgment timeout and control message queues.
  Defaults are 100 MiB PDF, 20 MiB ZPL and one download/print lane. Saved policy
  changes have a durable revision and are pushed to connected devices.
- **Printing queue and storage limits**: device/tenant outstanding counts and
  bytes, retained bytes, hourly allocations and printer counts. New admissions
  use the persisted policy inside their SQL transaction. Reducing limits preserves
  existing jobs and history; it does not silently remove documents.

Fields use readable MiB/GiB/seconds with exact conversion, required values and
cross-field validation. Unsupported client ceilings fail explicitly rather than
silently clamping. Storage retention remains in the separate native retention
process, with a one-year default.

HTTP ingress/body limits remain host-owned. The local host derives its upload
body ceiling at startup from the persisted document limits (including base64
expansion for legacy submission). Raising a document limit above the running
transport ceiling requires a host restart or corresponding production ingress
configuration. Download streaming does not base64-expand documents.

## Several application nodes

Unreleased (the next release from `main`); 1.1.2 and earlier support one node only.

An application may run as several nodes (pods) over one database, each with its
own `PrintingService` and its own `PrintingRealtimeRoutes`. A device still holds
one connection, on one node. Nothing about a connection that another node needs
is kept in memory:

| What | Where it lives | What another node does with it |
|---|---|---|
| Jobs, events, the claim | `printing_job`, `printing_event`; the claim runs under the device row lock and its QUEUED to CLAIMED update is guarded by the status | Claims, cancels and events for one device are serialized across nodes. A job is handed out by exactly one transition; every later claim replays the same assignment until the device records RECEIVED |
| Which connection holds the device | `printing_device.realtime_connection_id`, `realtime_connection_node`, `realtime_connection_ready`, `realtime_connection_expires_epoch_ms` | The newest connection takes the row. Only the connection named on the row can renew it, mark it ready or clear it, so a late close never removes a replacement. A node that stopped without clearing its row is forgotten when the lease (the heartbeat timeout, 60 seconds by default) runs out |
| Whether a claim may proceed | the same row, plus `control_applied_revision` against `control_revision` and `realtime_applied_revision` against the settings revision | The node holding the socket answers from the connection itself, as before. Any other node accepts the claim when the row shows a live, ready connection and the device has applied the current desired state and settings; otherwise 409, as before |
| Commit wakeups | `PrintingRealtimeBus`: delivered to this JVM directly, and handed to the application's QQQ realtime bus (`RealtimeBus.get(instance)`) on channel `qbit-printing` | Each node's bus receives the wakeup and wakes the connection it holds. The message carries the tenant and device identifiers only. Browsers cannot subscribe to that channel: QQQ realtime streams accept only `instance`, `user`, `table` and `record` channels |

The route provider joins the application's realtime bus when it starts
(`PrintingRealtimeBus.join(instance)`), so a host adds no wiring. On one node
that bus is QQQ's in-memory bus and behaviour is unchanged. On several nodes
the host configures a shared realtime bus the way it does for the rest of QQQ
(for example qbit-redis `RedisQBitConfig.withRealtime`); without one, each
node's wakeups stay on that node and only the heartbeat reconciliation below
connects them. A service that publishes but has no route provider (a worker
process) joins explicitly with the same call.

**The shared bus is best effort, and printing does not depend on it.** A
wakeup is handed to the bus by a bounded background worker, so the request that
committed never waits for the transport and a transport failure never fails
it (`getForwardFailures()` counts wakeups that could not be handed over). On
every client heartbeat (`PING`, every `heartbeatIntervalSeconds`, 20 by
default, 5 at the least) the connection renews its lease and asks the database
whether anything was committed that it has not been told: a newer desired
state or settings revision than it last sent, a pending command, or a job a
claim would hand out now. If so it runs the ordinary wakeup. A wakeup the bus
lost is therefore late by at most one heartbeat interval, never lost; an idle
device costs a few indexed reads per heartbeat and receives no frame. When the
transport reports that it may have lost messages (its `resync` hint after a
reconnect or an overflow), every connection a node holds reconciles at once.

A device that connects through another node replaces its previous connection:
the row changes hands, the other node is told over the bus and closes the old
socket, and if the bus is down the old socket's next frame finds the row named
another connection and closes then.

Delivery guarantee: a job is delivered to its device at least once (the claim
replays until RECEIVED commits), every event is idempotent by its event id on
any node, and the server never hands out a job that has been received. The
client does not submit a job its journal already holds in a final state, and
reports an interrupted submission as `OUTCOME_UNKNOWN` instead of printing it
again. Together: never two submissions to the spooler for one job.

The socket upgrade answers 503 when the database could not answer during
authorization, so a client retries; 401 and 403 remain what they were (sign-in
required, denied), because a client stops and asks for a person on those.

Hosts that own their schema (no `initialize()` at run time) add the four
columns themselves before running this version; they are nullable or
defaulted, so the previous release keeps working on the new schema:

```sql
ALTER TABLE printing_device ADD COLUMN IF NOT EXISTS realtime_connection_id VARCHAR(36);
ALTER TABLE printing_device ADD COLUMN IF NOT EXISTS realtime_connection_node VARCHAR(200);
ALTER TABLE printing_device ADD COLUMN IF NOT EXISTS realtime_connection_ready INTEGER DEFAULT 0 NOT NULL;
ALTER TABLE printing_device ADD COLUMN IF NOT EXISTS realtime_connection_expires_epoch_ms BIGINT;
```

`realtime_connection_node` (the node id, a pod name in Kubernetes) is shown on
the device record as "Realtime connection node". Lease times are epoch
milliseconds from each node's own clock; nodes are expected to keep ordinary
clock synchronization.

Verified: `PrintingMultiNodeTest` (two services, buses and route providers over
one database and one application bus: wake, claim over HTTP on the node
without the socket, events on either node, the bus losing or refusing every
message, replacement), `PrintingRealtimeBusTest`, and `PrintingClaimPostgresTest`
(racing claims, concurrent acknowledgements and the connection record on
PostgreSQL 17). Not verified: two real processes behind a load balancer, a
node dying mid-claim, Redis as the transport, and a physical printer.

The existing `/printing/v1` routes remain explicit legacy diagnostic compatibility.
They are not a real-time fallback and cannot authorize a native bound device.
The full message and settings contract is in
[the shared protocol](https://git.kof22.com/QRun-IO/qqq-print-protocol).

## Printing API major upgrade

Extension **2.0.0** introduced the major-version change because native HTTP claims require a synchronized
WebSocket. A published 1.0 HTTP-only connector no longer meets that precondition;
this is a breaking behavior change even though request bodies remain wire v1.
The QQQ framework API `/qqq/v1`, extension path `/qbit/printing` and WebSocket
subprotocol `qqq-printing.v1` remain unchanged. Upgrade server and client together;
an incompatible older client must report upgrade-required instead of using polling fallback.
Extension 2.3.0 retained that requirement and added operator/media support; 2.4.0
adds printer approval over the socket (below). The product/library version is
independently 1.1.0.

## Printer approval (extension 2.4.0)

A HELLO may carry up to five capabilities; the fifth, `printer-approval-v1`, is
also accepted and stored by the HTTP control poll. Only on a connection that
advertised it, the server sends a `PRINTERS` frame
(`{ "printers": [ { "printerId", "enabled" } ] }`) with the complete approval
state of every printer in the device's latest accepted inventory: after the ACK
of each accepted INVENTORY, and whenever a printer's `enabled` changes for that
device through any path (the admin route, the native approve/disable/set-approval
processes or application code calling `enablePrinter`). Every approval path
publishes the existing commit wakeup; the connection's serialized writer compares
the current state with the last frame it sent and resends only on a change, so an
unrelated job wakeup does not repeat it. An empty inventory yields
`{ "printers": [] }`. A printer removed in QQQ (`removed_at` set) is left out and
the frame is pushed again; it reappears, not approved, once the device shares the
queue again. The client does not acknowledge the frame; it carries no job
or document data. Connections without the capability never receive it.
