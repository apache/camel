# Endpoints

Endpoints are the addresses that messages flow to and from. Every Camel
component (kafka, http, file, log, etc.) provides endpoints that routes
use to receive and send data. An endpoint URI like `kafka://my-topic`
identifies both the component and the specific resource.

## Table Columns

- **COMPONENT** — The Camel component name (e.g., `kafka`, `http`, `file`, `log`, `seda`). This is the scheme part of the endpoint URI
- **ROUTE** — Which route uses this endpoint
- **DIR** — Direction of message flow: `in` (consuming/receiving from this endpoint), `out` (producing/sending to this endpoint), or `both` (used in both directions)
- **TOTAL** — Hit count: how many times a message has passed through this endpoint in the given direction
- **BODY** — Average message body size in bytes passing through this endpoint. Helps identify which endpoints handle large payloads
- **HDR** — Average message headers size in bytes. Large headers may indicate excessive metadata being passed
- **STUB** — Marked `x` if the endpoint has been replaced by a stub component (useful during testing to avoid connecting to real external systems)
- **SCOPE** — How far the endpoint reaches: `remote`, an external system outside the JVM (e.g., `kafka`, `http`, `ftp`, `file`); `internal`, Camel plumbing that stays inside the integration (`direct`, `seda`, `log`, `timer`, `mock`); or `local`, neither: it can run code or a process, or read a file or a resource, on this host (`exec`, `bean`, `class`, `language`, the template components)
- **URI** — Full endpoint URI with parameters (e.g., `timer://hello?period=2000`)

## Example Screen

```
 COMPONENT  ROUTE          DIR  TOTAL  BODY  HDR  STUB  SCOPE     URI
 timer      timer-to-log   in   21     0     0           internal  timer://hello?period=2000
 timer      timer-to-seda  in   14     0     0           internal  timer://pump?period=3000
 seda       seda-consumer  in   14     14    0           internal  seda://queue
 seda       timer-to-seda  out  14     14    0           internal  seda://queue
```

Notice that `seda://queue` appears twice — once as `in` (the
`seda-consumer` route reads from it) and once as `out` (the
`timer-to-seda` route writes to it). The BODY column shows 14
bytes for seda because the message `Pumped message` is 14 bytes.

## Flow Chart

The top-left panel shows a visual flow of messages through the
integration:

```
┌─────────┐                      ┌──────────┐
│  kafka  │ ──▸ [integration] ──▸ │   http   │
│  file   │                      │   log    │
└─────────┘                      └──────────┘
 inbound                          outbound
```

The left box lists all inbound components (consumers), the right
box lists all outbound components (producers). The integration
name sits in the middle, showing the overall message flow direction.

The numbers, the in and out of the throughput chart, and the avg body
chart are of the messages that come into the integration and go out
of it. An endpoint one of its routes sends to and another consumes
(`direct`, `seda`) is a hand-off between its routes and is left out:
it would count each message twice, as an out and an in, and say it
left. The table still lists it.

## Throughput Chart

A mirrored sparkline chart shows message rates over time:

- **Top half (green)**: inbound messages per second
- **Bottom half (cyan)**: outbound messages per second

This helps you see if input and output rates are balanced. If
inbound consistently exceeds outbound, messages may be queuing up.

Press `a` to cycle what the charts show:
- **all** — the messages of all endpoints (the flow panel and the charts)
- **single** — the throughput and payload size of the selected endpoint only
- **off** — no chart panel, the table uses the whole screen

## Payload Size Chart

When message size tracking is available, a separate chart shows
body sizes over time. Sudden increases in message size may indicate
unexpected large payloads that could cause memory pressure.

## Filter Modes

Use `f` to cycle between filter modes:
- **all** — show all endpoints
- **remote** — show only remote endpoints (external connections)
- **remote+stub** — show the remote endpoints and the stubbed ones

## Endpoint Documentation

Press `d` to switch the bottom panel between the charts and the
documentation panel. When enabled, the bottom panel shows detailed documentation for the selected endpoint's
configured options — parsed from the endpoint URI and looked up in
the Camel catalog matching the integration's Camel version.

For each configured option you'll see:
- **Name** and **current value** (highlighted)
- **Description** — what the option does
- **Type** — the expected value type
- **Default** — the default value if not set
- **Enum values** — valid choices for enum options
- **Group** — whether it's a common, consumer, producer, or advanced option

Press `Tab` to move the focus to the documentation panel (and back to
the table), then use `Up/Down` and `PgUp/PgDn` to scroll it.

## WSDL

For a `cxf` endpoint (a SOAP service or client) with a `wsdlURL`, press
`w` to show its WSDL in the bottom panel instead of the documentation:
the services and ports, with the SOAP version and address of each port,
and a table of the operations with their request, response and fault
elements. Press `w` again to go back to the documentation.

A `file:` or `classpath:` WSDL is looked up in the folder of the
integration, and in its `src/main/resources`; an `http(s)` URL is read
from its server, with the rules of `camel generate wsdl` (imports only
from its host). The panel ends with the `camel generate wsdl ... --samples`
command that writes sample messages for the operations.

## Keys

- `Up/Down` — select endpoint
- `PgUp/PgDn`, `Home/End` — page through the table, or go to its first or last endpoint
- `s` — cycle sort column
- `S` — reverse sort order
- `f` — cycle filter mode: all, remote, remote+stub
- `a` — cycle the charts: all, single (the selected endpoint), off
- `d` — switch the bottom panel between the charts and the endpoint documentation
- `w` — show the WSDL of a cxf endpoint (and back)
- `Tab` — switch focus between the table and the documentation or WSDL panel
- `Up/Down`, `PgUp/PgDn` — scroll the documentation or WSDL panel (when it has the focus)
- `!` — open the Chaos screen with the known rules for the selected endpoint (when chaos is on in the integration)
