# Overview

What a running integration does and what has happened to it (**About**),
or all running Camel integrations at a glance (**Integrations**). Select
an integration to monitor it in detail on the other tabs.

## About and Integrations

The Overview has two views, switched with **v**: **About**, shown when
one integration runs, and **Integrations**, the table of all running
integrations below, shown when several run.

## About

What an integration you have not seen before does, and what has
happened to it, with no AI:

- **The header** — the Camel version, runtime, files, routes and uptime,
  and its purpose: the comment at the top of a route file (a YAML `#`
  comment, a Javadoc or `//` comment in Java, an XML comment), else the
  first paragraph of its README, else the descriptions of its routes,
  else the overview an AI wrote in its `camel-summary.md`. A timer or a
  cron of In shows the period or schedule it runs with, from its
  properties with its profile applied.
- **In, Routes, Out** — what starts it (timers, HTTP, consumers, the
  operations of an OpenAPI contract the REST DSL serves), its
  routes (a route called with `direct:` sits under its caller with `↳`,
  one handed off with `seda:` or a `wireTap` with `⇢`; for a running
  integration as its route topology has it, so a queue or topic between
  its own routes is `↳` for a request-reply, `⇢` for a hand-off, and
  `on failure` for a dead letter queue, and is no In or Out, unless
  messages came from outside too: `+5 from outside`) and what it talks to, from its
  sources. Each line has the exchanges since it started (for an
  endpoint, the sends to it), and In and Out a sparkline of the last 5
  minutes with the rate now, or `idle`. Out also has the systems the
  integration sent to that its sources do not name, as a `toD` or a
  recipient list computes the endpoint: the URIs one route built for one
  service are one line (`http://localhost:8080/stock/…`). A system that
  a route only reads from on its way (`pollEnrich`, `poll`) says
  `read by` and not `from`.
- **Last 5m** — the exchanges and how they ended, the cause that
  happened most and when (a chaos rule marked 🎲), and the exchanges
  since it started. An exchange counts once, not once for every route it
  passes: a route called with `direct:` is part of its caller's
  exchange, and of one handed off with `seda:` only what went wrong
  there counts.
- **Watch** — the errors that happened, the kinds that happened most and
  when the last one did, routes not started, exchanges in flight. Errors
  that stopped more than a minute ago are history: the line says there
  were none in the last minute, with the earlier ones dimmed (Last 5m and
  What happened still show them). An integration that wrote no status
  for 15 seconds says since when instead, and what its CPU says: busy
  when its heap is full and the garbage collector runs all the time,
  idle when a debugger holds it. Its numbers are of then, and a stop
  may not reach it; `F10` kills it.
- **Next** — the keys that lead deeper: **4** the Timeline, **5** the
  Diagram, **2** the source, **r** the README, **s** the summary.
- **What happened** — a strip per route over the last 5 minutes (as wide
  as the screen allows, and up to two rows high on a tall one), coloured
  as on the Timeline: green completed, yellow recovered by redelivery,
  orange handled by the error handler, red failed, a red `░` a second a
  chaos rule had the route down, a `▒` a second a circuit breaker of the
  route was open. At the right: the exchanges, the worst that happened
  and when (for a recovery, the failure it recovered from), and
  `⚡ open 10s` for a circuit breaker.

Keys of About:

- **Up/Down** — Select a line of In, Routes or Out, or click it
- **Enter** — Open the selected line: a route drilled down on the
  Diagram, an endpoint a route sends to with its details on the Endpoint
  tab
- **+/-** — Zoom What happened between 5, 2 and 1 minutes; zooming in
  centres on the last trouble, so you see what the other routes did at
  that moment
- **Left/Right** — Move a zoomed window back and forward
- **r** — Read the README of the project
- **s** — The summary of the project: what an AI wrote about it in
  `camel-summary.md`, and what its sources say
- **v** — All integrations

`camel get about` shows the same from the command line. An AI reads it
with `tui_get_table` on the Overview while About shows, and the selected
line with `tui_get_state`.

## Integration List

Each row represents one running Camel integration:

- **PID** — Process ID of the JVM running this integration
- **NAME** — Name of the integration (from the route file or application configuration). Example: `camel-demo`, `my-app`
- **VERSION** — Camel version the integration is running on (e.g., `4.21.0`)
- **STATUS** — Current lifecycle state: `Running` (processing messages), `Started` (ready), or `Stopped`; `No status` when it wrote no status for 15 seconds while its process runs (its MSG/S is then `-`)
- **AGE** — How long the integration has been running (e.g., `2m30s`, `1h15m`)
- **MSG/S** or **MSG/M** — Messages processed per second or per minute (current throughput). The rate unit can be configured in settings. This is the overall rate across all routes
- **TOTAL (AGO)** — Total number of exchanges (messages) processed since the integration started, and in brackets how long ago the last one completed (`1128 (1s)`)
- **FAIL (AGO)** — Number of exchanges that ended with an unhandled error, and in brackets how long ago the last one failed
- **INFLIGHT** — Exchanges currently being processed right now. A consistently high inflight count may indicate slow downstream services
- **SINCE-LAST** — Time since the last exchange activity, shown as up to three values separated by `/`: started/completed/failed. For example, `1s/3s/1m14s` means the last exchange started 1s ago, the last completed 3s ago, and the last failure was 1m14s ago. Values are omitted when there is no activity of that type

## Percentile Latency (P50/P95/P99)

When **Extended** statistics level is enabled, a timing column shows
percentile latencies instead of MIN/MAX/MEAN:

- **P50** — Median processing time (50th percentile). Half of all exchanges completed faster than this
- **P95** — 95th percentile. 95% of exchanges completed faster than this. Useful for SLA monitoring
- **P99** — 99th percentile. Only 1% of exchanges were slower. Highlights worst-case tail latency

Percentiles are computed over a sliding window of recent exchanges, making
them more meaningful than MIN/MAX for understanding real-world performance.
With very few messages (e.g., 10), P95 and P99 may equal the MAX value since
there aren't enough samples to differentiate.

To enable Extended statistics, set `camel.main.load-statistics-enabled = true`
in your application configuration. Without Extended statistics, the column
shows MIN/MAX/MEAN instead.

## Example Screen

```
 PID   NAME         VERSION    STATUS   AGE    MSG/S  TOTAL  FAIL  INFLIGHT  P50/P95/P99  SINCE-LAST
 73136 camel-demo   4.21.0     Running  2m30s  1.00   142    0     0           1/10/31    0s
 64628 my-routes    4.21.0     Running  1h15m  0.50   2850   3     1           2/15/42    2s
```

## Sparkline Chart

The sparkline at the bottom shows message throughput over time.
Each vertical bar represents one sample interval:

- **Green bars** — successful messages per second
- **Red bars** — failed messages per second

This helps you spot traffic patterns, load spikes, and error bursts
at a glance. A sudden drop in throughput may indicate a problem with
an external system. A spike in red bars means errors are occurring.

## Info Panel

When an integration is selected, the right panel shows:

- **Runtime** — Camel runtime type (e.g., `Camel`, `Spring Boot`, `Quarkus`)
- **Profile** — Active profile (`dev` for development, `prod` for production)
- **Reload** — Number of times routes have been live-reloaded (useful in `dev` mode where file changes trigger automatic reload)
- **JVM** — Java version and vendor (e.g., `21.0.5 Azul Systems`)
- **Uptime** — Integration uptime
- **Heap** — JVM heap memory usage (used / committed). See the Memory tab for details
- **Meta** — Metaspace usage (where Java class definitions are stored)
- **Threads** — JVM thread count
- **Load avg** — Three comma-separated load averages over 1-minute, 5-minute, and 15-minute windows. These measure message throughput, not CPU usage — similar concept to Unix load average but for Camel exchanges

## Dev/Infra Services

Dev/Infra Services are backing services (databases, message brokers, etc.)
running in containers via Docker or Podman. This is similar to Quarkus Dev Services
and Spring Boot Development-time Services.

For example, if your integration uses Kafka, you can start a Kafka broker
directly from the TUI using `F2` → `Run Dev/Infra Service...` → select `kafka`.
The service starts in the background and appears in a separate panel below
the integrations list with its own columns:

- **PID** — Container process ID
- **SERVICE** — Service alias (e.g., `kafka`, `postgres`)
- **VERSION** — Service version
- **PORT** — Primary port number
- **STATUS** — Running or Stopped

When running an example that requires infra services, they are started
automatically before the example launches.

Press `Tab` to toggle focus between the integrations and infra panels.
Each panel remembers its own selection. Press `d` while the infra panel
is focused to toggle a details panel showing the service's connection
properties (host, port, etc.).

Sorting applies to whichever panel is focused. Press `s` to cycle through
the sort columns of the focused panel (integration columns: PID, NAME,
VERSION, STATUS, TOTAL, FAIL; infra columns: SERVICE, VERSION, PORT, STATUS).

## Shell and AI Panels

Two panels can be opened on top of any tab. Opening one closes the other.

- `F6` — **Shell**: an embedded Camel JBang shell where you can run any `camel`
  command (`run`, `infra`, `cmd send`, `get`, ...) without leaving the TUI. Press
  `F6` again to close it and `Shift+F6` to cycle its height. `PgUp/PgDn` scrolls
  the output and `Up/Down` recalls earlier commands
- `F8` — **AI Prompt**: ask questions about the running integrations in plain
  English. The AI answers by calling the same tools an MCP agent uses (status,
  routes, log, errors, traces, infra services). It needs an API key in the
  environment, a local Ollama model, or a coding agent you already use (Claude
  Code, Codex, OpenCode, IBM Bob, Qwen Code, DeepSeek Harness) picked with
  `Ctrl+P` as `acp:<name>`; that agent then runs inside the panel with its own
  login, model and skills, and asks you before it changes anything. `F2` →
  `AI & MCP` → `Setup AI` explains the options. Press `F8` again to close it
  and `Shift+F8` to cycle its height.
  Inside the panel `Ctrl+U` toggles the AI usage view (tokens per model and
  per question, and how much time went to the model versus tool calls),
  `Ctrl+P` switches provider or model, `Ctrl+Y` copies the last answer
  (just the code when the answer has a code block, with a picker when it
  has several) and `Ctrl+E` exports the conversation. `Shift+Enter` (or
  `Alt+Enter`) starts a new line in the question (`Ctrl+N` in a terminal
  without the Kitty keyboard protocol, such as macOS Terminal), pasted text
  keeps its line breaks, and `Up`/`Down` move between the lines before
  they recall earlier prompts. The AI can also edit
  the source files of the selected integration; a dialog asks you to confirm
  each write (`Enter` applies, `d` shows the diff, `Esc` rejects) unless you
  switched to `/write auto`; `/write live` replays the edit in the Source
  editor instead, so you watch it being typed (`Enter` next change, `F4` edit
  yourself, `F9` continue, `F8` ask the AI about the edit, `Esc` stop; then
  `Ctrl+S` saves or `Esc` discards). Type `/help` for the slash commands

Where the panels open (bottom or top) is configured in Settings
(`F2` → `Settings...` → `Panel Position`), and `Panel Theme` draws them in a
theme of their own, so they stand apart from the tabs. The tool calls and
answers of the AI panel are recorded in `F2` → `AI & MCP` → `AI Log`.

## Keys

- `Up/Down` — select within the focused panel
- `Tab` — switch between integrations and infra panels (when infra services are running)
- `d` — toggle infra service details panel (when infra panel is focused)
- `Enter` — view routes for selected integration
- `s` — cycle sort column (for the focused panel)
- `S` — reverse sort order
- `t` — toggle top mode: the processing times of each integration (mean, max, min, last, delta and percentiles)
- `a` — cycle the sparkline chart: all integrations, the selected one, off
- `F2` — actions menu (includes theme toggle, go to tab, etc.)
- `F3` — switch integration
- `Ctrl+F` — browse the selected integration's files (plain `f` on the Overview tab)
- `F6` — toggle the embedded shell panel
- `F8` — toggle the AI prompt panel

## Run

- `F10` — open run popup (run, stop routes, start routes, restart, stop, kill)
- `q` — quit the TUI; `F2` → `Quit` does the same from any tab, popup or input field where `q` is taken

By default, stop/restart actions show a confirmation dialog before executing.
You can turn this off in Settings (`F2` → `Settings...` → `Confirm`).
