# Inspect

The Inspect tab shows what happened to a message as it traveled
through the integration, with every step it passed through. Camel
records it with its BacklogTracer. The tab has two views:

- **History** (message tracing off) — the steps of the **last
  completed message only**: the exchange that finished last, with the
  steps of the routes it reached downstream (over direct, seda, kafka,
  and so on). The next message that completes replaces it; earlier
  messages are not kept.
- **Traces** (message tracing on) — many recent exchanges, not just
  one: up to 200 trace steps across them, the oldest go first.

Message tracing is off by default. Turn it on with
`camel run --backlog-trace`, or for a running integration with
`camel trace --action=start` (`--action=stop` turns it off again).
`camel run --trace` only logs each step to the console; it does not
fill this tab.

## History

The title reads `History of last completed — N steps`, with the
status and the elapsed time of that message. The table has a row per
step: `#`, the direction arrow, `TIME`, `ROUTE`, `ID` (the node id),
`PROCESSOR` (`DESCRIPTION` with `n`), `BHPV` and `ELAPSED`.

## Traces

The title reads `Traces [N]`, with N the number of exchanges. Each row
is an exchange:

- **TIME** — When the exchange started
- **ROUTE** — The route it started in
- **STATUS** — Processing, Done or Failed. Failed exchanges also appear on the Errors tab
- **ELAPSED** — Total processing time. Long elapsed times may indicate slow downstream services
- **STEPS** — The number of steps it passed through
- **EXCHANGE** — The exchange id

## Detail View

In the History view the steps are the table itself. In the Traces
view, press `Enter` on an exchange to see its full journey:

**Message History** — A step-by-step trace of every node the exchange
visited. This shows the exact path the message took through the route,
including which branch was taken in a `choice` and how long each step
took:

```
      RouteId        NodeId     Processor            BHPV  Elapsed
 *->  timer-to-log   timer1     from[timer:hello]          0ms
      timer-to-log   setBody1   setBody[simple]      B     0ms
      timer-to-log   choice1    choice                     0ms
      timer-to-log   when1      when[simple]               0ms
 --->  timer-to-log   to1       to[kafka:orders]      H    2ms
      timer-to-log   log1       log[HIGH: ${body}]         0ms
 <-*  timer-to-log   timer1     from[timer:hello]          3ms
```

This tells you the message entered via the timer, went through setBody,
reached a choice node, matched the `when` condition, and was logged.
The elapsed time for each step helps identify bottlenecks.

**Change Indicators (BHPV)** — The BHPV column shows at a glance
which parts of the exchange were modified at each step compared to
the previous step:

- `B` — Body changed
- `H` — Headers changed
- `P` — Exchange properties changed
- `V` — Exchange variables changed

Steps with no changes leave the column blank, so mutations stand
out visually.

**Depth-first ordering** — When an exchange spans multiple routes
via EIPs that run their steps on exchanges of their own (multicast,
splitter, recipientList, enrich, a circuit breaker, which runs its
steps on a copy), child exchange steps are inlined under the parent
step that triggered them, indented with 2 spaces per depth level, and
so is a route called over direct under the step that calls it. This
keeps the logical flow readable instead of interleaving concurrent
branches.

**Size** — the table of the steps is as tall as its steps, up to half
the screen, and the detail of the selected step has the rest. Dragging
the border between them sets the height yourself.

**Follow** — the history is read when the tab opens and when `F5` asks
for it, so the steps stay put while you read them. `f` follows the last
completed message instead: the history is read again on every refresh.

## Direction Arrows

The first column shows direction arrows that indicate the type
of each step:

- `*-->` — First step of a route consuming from a **remote** endpoint (e.g., Kafka, HTTP)
- `*-> ` — First step of a route consuming from a **local** endpoint (e.g., timer, direct)
- `<--*` — Last step of a route with a **remote** consumer endpoint
- `<-* ` — Last step of a route with a **local** consumer endpoint
- `--->` — A step that sends to a **remote** endpoint (e.g., `to[kafka:orders]`)
- `~-->` — First step or send to a **stub** endpoint (running with `--stub` mode)
- `<--~` — Last step of a route with a **stub** consumer endpoint
- _(blank)_ — A regular processing step (log, setBody, choice, etc.)

**Exchange Content** — Toggle these sections to inspect the message:

- `h` — **Headers**: Key-value pairs carried with the message (e.g., `Content-Type`, `CamelFileName`, custom headers)
- `b` — **Body**: The actual message content (text, JSON, XML, etc.)
- `p` — **Properties**: Exchange-level metadata (not forwarded to endpoints, used for internal routing)
- `v` — **Variables**: Exchange variables set during processing

## Recording

Press `r` to record the messages of a route, with its answers and its
calls to external systems, to replay them after a change of the route
(F2, **Replay Messages...**). The same as `camel trace --save
--with-reply`.

- **Route** — the route of the selected exchange (←→ picks another)
- **Folder** — a new one named after the route; a relative one is in the
  folder of the integration
- **Messages** — the recording ends when it has that many
- **Mask** — hides the values of sensitive headers, but not the data in
  a body

Message tracing is turned on for the recording when it is off, and off
again at the end. When it is on already, the messages traced so far are
recorded too. The bottom of the list says how many messages are
recorded; `r` ends the recording, with the messages sent so far.

The files may hold personal data and secrets: do not commit them.

## Use Cases

- **Debugging routing logic**: Check which branch a `choice` or `filter` took
- **Verifying transformations**: Compare body before and after a `transform` or `marshal` step
- **Finding bottlenecks**: Look for steps with high elapsed times
- **Understanding failures**: See exactly where in the route a failure occurred

## Route Diagram

Press `d` to open the route diagram for the selected exchange.
The diagram shows the route structure as a visual flowchart with
box-drawing characters, highlighting the path the exchange took
through the route in green (or red for failed exchanges).

**Progressive Path Highlighting** — Use `Up/Down` to step through
the exchange's journey node by node. As you navigate forward, each
visited node lights up progressively in green, creating a visual
replay of the message's path. Stepping backward removes the
highlight from the last node. The currently selected node is
shown with a dark background.

**Multi-route exchanges** — When an exchange spans multiple routes
(e.g., via `direct` or `seda` endpoints), all involved routes are
shown stacked vertically. The diagram auto-scrolls to keep the
current step visible.

**Route Structure Preview** — A compact tree view appears in the
bottom-right corner showing the full route hierarchy. The currently
selected node is highlighted, helping you maintain orientation in
large routes. This is the same minimap available on the Routes and
Diagram tabs.

**Info Panel** — An info panel on the left side of the diagram shows
trace metadata for the current step: exchange ID, route, node,
processor, elapsed time, thread, and direction. It also shows body,
headers, properties, and variables respecting the same `b/h/p/v`
toggles as the table view. Press `i` to cycle the panel size:
narrow (35 chars), wide (half screen), or full (entire area).
In wide mode, the minimap and tree preview are hidden to give more
space. Word wrap (`w`) is also supported.

Press `d` to close the diagram and return to the table.
Press `Esc` to navigate back one route in drill-down mode.

## Keys

- `Up/Down` — select exchange (or step through path in diagram)
- `Enter` — view exchange details
- `Tab` — switch focus between the table and the detail panel
- `d` — toggle route diagram (open and close)
- `+` / `-` — zoom the route diagram in or out (detailed, compact,
  bare, overview), `z` — fit; the zoom is the one of the Diagram and Routes tabs
- `Esc` — back to list / back one route in diagram drill-down
- `i` — cycle info panel size (narrow / wide / full) in diagram
- `n` — toggle description mode
- `g` — toggle waterfall view
- `t` — try in Transform: the Transform screen opens with the message at the selected step as the sample, and its headers and variables, to work out a mapping on the message the route really has
- `h` — toggle headers
- `b` — toggle body
- `p` — toggle properties
- `v` — toggle variables
- `w` — toggle word wrap
- `s` — cycle sort column
- `S` — reverse sort order
- `Left/Right` — horizontal scroll (diagram or detail)
- `PgUp/PgDn` — page scroll
- `r` — record the messages of the route for a replay, or stop the recording
- `f` — follow the last completed message (on) or keep the one shown (off)
- `F5` — refresh data
