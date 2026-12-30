# svc-admin-web

<span class="plugin-tags">
  <span class="plugin-tag service">service</span>
</span>

Browser-based admin & monitoring console for a running Mongoose server. Presentation layer over `AdminCommandRegistry` — the same command surface that `svc-admin-telnet` and `svc-admin-rest` drive — plus a dashboard, live JVM monitor over WebSocket, an interactive command terminal, a streaming log tail, and a dispatcher topology graph (with per-processor graphml drilldown).

Frontend is plain HTML/CSS/JS with [htmx 2.0.4](https://htmx.org) + [Alpine.js 3.14.8](https://alpinejs.dev) vendored under `/vendor/`. The Topology + Processor-graph views additionally lazy-load [cytoscape 3.33](https://js.cytoscape.org) + dagre layout the first time they are opened, so the initial bundle stays small. Single jar, no Node toolchain, works offline.

![dashboard](screenshots/admin-web-dashboard.png)

```xml
<dependency>
    <groupId>com.telamin</groupId>
    <artifactId>svc-admin-web</artifactId>
    <version>{{ plugin_version }}</version>
</dependency>
```

## What you get

- **Dashboard** — server identity (pid, runtime, uptime) and live JVM stats (heap, non-heap, threads, GC) pushed over WebSocket. Includes a **Refresh** dropdown (1 / 2 / 5 / 10 / 30 s, plus Off) that throttles the server-side sampler. When mongoose `performanceMonitoring.enabled: true` is set, a **Throughput card** shows live per-feed / per-group / per-processor rates plus a per-queue depth table — every name links into the matching detail page. With monitoring off, the card is replaced with an honest "monitoring is off" hint and the YAML key to flip.
- **Commands** — filterable list of every command registered with `AdminCommandRegistry`, args form, captured stdout/stderr, replay-able history.
- **Console** — interactive terminal: type commands directly, Tab to autocomplete from the registered list, ↑/↓ to recall history.
- **Logs** — bounded ring buffer of recent `java.util.logging` records streamed live; level filter, substring filter, auto-scroll.
- **Services / Agents / Queues** (conditional) — dispatcher introspection. **Services** classifies each entry as `feed` / `sink` / `service`, cross-links to its consumers, exposes a **Configuration** card (reflective public-getter view, sensitive values masked), and — when performance monitoring is on — a per-row **Rate** column on the list plus a **Performance card** on the detail page (rate + total published for feeds).

  ![services list](screenshots/admin-web-services-list.png)

  **Agents** surfaces thread name, state, idle strategy, per-processor feed subscriptions, an inline rate tag on each card head, and a **Performance card** on the detail page (rate + events processed + idle cycles).

  ![agent detail](screenshots/admin-web-agent-detail.png)

  **Queues** renders the `EventFlowManager` topology with a **Consumer column** linking each queue back to its consuming agent group.
- **Topology** (conditional) — lazy-loaded cytoscape DAG of `feed → agent group → processor`. Click a feed/group to open its detail; click a processor to open its compiled graphml in a dedicated viewer. When performance monitoring is on, feed and group nodes **pulse green** for ~800 ms each time their rate ticks above zero — visible heartbeat of the running pipeline.

  ![topology](screenshots/admin-web-topology.png)

- **Processor graph** — full Fluxtion-style graphml viewer for a single processor: layout switcher, font + spacing sliders, **Hide scaffolding** toggle, click-to-cycle selection (focus → 1-hop neighbours → execution path → whole graph), **Filter (F)** to redraw on the current selection, **Full graph** to clear. When a `PerformanceMonitorAudit` is bound to the processor at build time, the sub-detail panel shows a **Per-node invocations** table — every node in the generated SEP with its live invocation count. The graphml is loaded from `<class-FQN-with-/>.graphml` on the processor's classloader; missing-resource state surfaces a guided "copy this file into `src/main/resources/...`" panel.

  ![processor graph](screenshots/admin-web-processor-graph.png)
- **Cache panel** (conditional) — when `cache.*` commands are present, surfaces `cache.list`, `cache.{name}.keys`, `cache.{name}.get` as inline forms.
- **Loader panel** (conditional) — when `yamlLoader.*` or `springLoader.*` commands are present, surfaces `compileProcessor` forms with a file picker scoped to `loaderBaseDir`.

Panels are pure discovery — Services / Agents appear when a `MongooseServerController` is wired (always true on a real server), Topology appears when both Services and Agents are available, Cache / Loader appear when their commands are registered. No hard dependency on `svc-cache`, the loaders, or any specific plugin.

### Introspection service

When the server exposes `MongooseIntrospectionService` (auto-registered by `MongooseServer` in current builds), the Agents view shows precise per-processor subscriptions and the Topology / Processor graph views work end-to-end. Older mongoose builds without the introspection surface fall back to text-parsing `EventFlowManager.appendQueueInformation()` and a group-fanout caveat is rendered in the UI.

## Endpoints

| Method | Path                                              | Auth        | Effect                                          |
|--------|---------------------------------------------------|-------------|-------------------------------------------------|
| `GET`  | `/healthz`                                        | _none_      | Liveness probe — always `200 OK`                |
| `GET`  | `/`                                               | _SPA_       | SPA shell (`index.html` + `/app.js` + `/style.css`) |
| `GET`  | `/api/commands`                                   | yes         | Lists registered admin commands                 |
| `POST` | `/api/commands/{name}`                            | yes + CSRF  | Invokes an admin command                        |

`POST /api/commands/{name}` takes `{"arguments":["..."]}`, the same field as `svc-admin-rest`. An empty body runs the
command with no arguments. `{"args":[...]}` is still accepted for compatibility. If both fields are present and
differ, the request is refused. A body that is not valid JSON, is not an object, has another field, or whose list is
not an array of strings gets a `400` with `{"command":..., "output":[], "err":["<what is wrong>"]}`, and the command
is not run. A login body that does not parse gets a `400`, not a `401`.
| `GET`  | `/api/server`                                     | yes         | Server identity (pid, runtime, startTime)       |
| `GET`  | `/api/jvm`                                        | yes         | One-shot JVM snapshot                           |
| `GET`  | `/api/services`                                   | yes         | Service inventory; feeds carry their consumers  |
| `GET`  | `/api/services/{name}/config`                     | yes         | Reflective key/value config for a service       |
| `GET`  | `/api/agents`                                     | yes         | Agent groups: thread, idle strategy, processors, subscriptions |
| `GET`  | `/api/queues`                                     | yes         | Per-feed read-queue topology                    |
| `GET`  | `/api/processors/{group}/{name}/graphml`          | yes         | Fluxtion graphml for an event processor; `404` with `expectedResource` + `hint` when the file is not shipped |
| `GET`  | `/api/files`                                      | yes         | File-picker entries; `404` when `loaderBaseDir` unset |
| `POST` | `/api/session/login`                              | _per mode_  | Exchanges credentials for an HMAC-signed cookie + CSRF token |
| `POST` | `/api/session/logout`                             | yes + CSRF  | Invalidates the session cookie                  |
| `WS`   | `/ws/monitor`                                     | yes + CSRF  | Pushes JVM snapshots at the rate the client requests; see [Monitor WS protocol](#monitor-ws-protocol) |
| `WS`   | `/ws/logs`                                        | yes + CSRF  | Replays buffered log records, then pushes live  |

CSRF on WebSocket upgrades is carried as `?csrf=...` query param (browsers cannot add headers to the WS handshake).

### Monitor WS protocol

After connecting to `/ws/monitor`, the client may send text messages to control the sample rate:

```json
{"op":"rate","ms":5000}   // sample every 5s for this client
{"op":"rate","ms":0}      // pause this client (sampler stops if every client is paused)
```

`ms` is clamped to `metricsIntervalMs` (the operator floor) — the dashboard cannot drive the server below the configured minimum. The effective sampler period is the min across all connected clients; when every client is off, the sampler does not allocate snapshots at all. The dashboard's **Refresh** dropdown is the UI surface for this protocol.

### Graphml convention

`GET /api/processors/{group}/{name}/graphml` loads from the processor's own classloader at the resource path `<class-FQN-with-slashes>.graphml`. For a processor whose class is `com.example.generated.pnl.PnlProcessor`, ship the file at `src/main/resources/com/example/generated/pnl/PnlProcessor.graphml`. When the resource is absent the response is `404` with a structured body — the UI uses that body to surface "expected `<path>`; copy the Fluxtion-generated `.graphml` into your `src/main/resources/...`" guidance.

## Sample

```yaml
services:
  - name: adminWebService
    service: !!com.telamin.mongoose.plugin.svc.adminweb.WebAdminService
      host: 127.0.0.1
      listenPort: 8181
      authMode: BASIC
      username: $ENV.ADMIN_USER
      password: $ENV.ADMIN_PASSWORD
      realm: mongoose-admin
      sessionSecret: $ENV.MONGOOSE_ADMIN_SESSION_SECRET
      sessionMinutes: 60
      metricsIntervalMs: 1000
      logTailBuffer: 500
      loaderBaseDir: /etc/mongoose/configs
```

Then point a browser at `http://127.0.0.1:8181/`.

## Authentication

| `authMode`        | Required config        | Browser flow                                                       |
|-------------------|------------------------|--------------------------------------------------------------------|
| `NONE` (default)  | —                      | UI shows an "auth disabled" warning; anonymous session for CSRF    |
| `BASIC`           | `username`, `password` | Sign-in form; backend accepts `Authorization: Basic`               |
| `BEARER`          | `bearerToken`          | Token field; backend accepts `Authorization: Bearer`               |

- Credentials, bearer token, and `sessionSecret` all support `$ENV.NAME` resolution.
- Comparisons are constant-time.
- `init()` fails fast with `IllegalStateException` if you select `BASIC`/`BEARER` but leave credentials empty.
- Sessions are HMAC-signed cookies (`HttpOnly`, `SameSite=Strict`, `Secure` when behind TLS). No server-side session table; restart invalidates all sessions unless `sessionSecret` is pinned via env.
- WS upgrades enforce the same auth + an `Origin` allow-list (same host:port by default).

## Security model

- **CSRF** — every state-changing request must carry `X-CSRF-Token` matching the token in the session cookie. WS upgrades carry it as `?csrf=...`.
- **Origin allow-list** — WS upgrades reject `Origin` headers that don't match the configured bind host:port.
- **Path traversal** — `/api/files` rejects absolute paths and `..` segments at the front gate; after `resolve` it re-checks with `toRealPath()` + `startsWith(base)` to catch symlink escapes.

## Configuration reference

| Field               | Default            | Notes                                                          |
|---------------------|--------------------|----------------------------------------------------------------|
| `host`              | `127.0.0.1`        | Bind address — defaults to loopback                            |
| `listenPort`        | `8181`             | TCP port                                                       |
| `basePath`          | `/`                | Mount point for the SPA                                        |
| `authMode`          | `NONE`             | `NONE`, `BASIC`, `BEARER`                                      |
| `username`          | _unset_            | BASIC credential (`$ENV.` resolvable)                          |
| `password`          | _unset_            | BASIC credential (`$ENV.` resolvable)                          |
| `bearerToken`       | _unset_            | BEARER credential (`$ENV.` resolvable)                         |
| `realm`             | `mongoose-admin`   | `WWW-Authenticate` realm                                       |
| `sessionSecret`     | _random per-JVM_   | HMAC key (`$ENV.` resolvable). Pin to survive restarts.        |
| `sessionMinutes`    | `60`               | Cookie lifetime                                                |
| `metricsIntervalMs` | `1000`             | Sampler period (clamped ≥ 250 ms)                              |
| `logTailBuffer`     | `500`              | Max retained log records                                       |
| `loaderBaseDir`     | _unset_            | Root for the file picker. Unset → `/api/files` returns `404`.  |

## Operational notes

- Implements `EventFlowService<Object>` but is not an event source — `subscribe`/`unSubscribe`/`setEventToQueuePublisher` are no-ops.
- Default `host` is `127.0.0.1`. For multi-host access, change explicitly and front with TLS.
- Javalin uses SLF4J; add a binding (e.g. `log4j-slf4j2-impl`) to silence "no logger" notices in production.

## Audit tail and export

The audit WebSocket is a live tail, not replay. Each connection starts at the current queue tip (normally fixed before the upgrade completes); reconnecting does not recover records written while disconnected. Use the recorded audit file when investigating a gap. Do not infer complete history from a healthy connection alone.

The YAML export at `GET /api/audit/file/{id}/export` terminates its last YAML document as well as separating earlier ones, so a reader can consume the final record. This container terminator is not proof that every application event was recorded. A stream-end marker is meaningful only when the recording source actually wrote it; export does not invent one. Keep the source's completeness and retention limits with the evidence.

## Performance monitoring

When the mongoose server is booted with `performanceMonitoring.enabled: true` in its YAML, svc-admin-web's sampler reads `MongooseCountersService.forEachCounter` on every tick, computes per-counter rates against the previous snapshot, and bundles the result into the `/ws/monitor` payload's `throughput` field. The Dashboard renders it as the Throughput card; Services / Agents / Topology / Processor views light up with the per-entity slices, and feed / group nodes on the Topology pulse green on each non-zero rate tick.

See the [mongoose how-to: enabling performance monitoring](https://github.com/telaminai/mongoose/blob/main/docs/example/how-to/how-to-performance-monitoring.md) for the YAML toggle, the built-in counter sites, and the `PerformanceMonitorAudit` builder helper that adds per-processor + per-node counts.

Pre-requisite: mongoose-core ≥ 1.0.13 (counters service introduced in that release).

## Examples

- **[mongoose-plugins/example/admin-web-example](https://github.com/telaminai/mongoose-plugins/tree/main/example/admin-web-example)** — standalone boot harness with `AdminCommandProcessor` + `MongooseServerAdmin` so the UI has three real commands on first run.

## Source

[`mongoose-plugins/service/svc-admin-web`](https://github.com/telaminai/mongoose-plugins/tree/main/service/svc-admin-web)
