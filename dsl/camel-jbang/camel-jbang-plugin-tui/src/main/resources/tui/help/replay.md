# Replay

Sends recorded messages to a route again, and compares what the route
answers, and what it sends to external systems, with the recording: to
see whether a changed route still does the same. The same as
`camel cmd replay`.

Record the messages first: press `r` on the Inspect tab, or run

```
camel trace shop --save=recordings/orders --route=orders --with-reply
```

Then select **Replay Messages...** from the actions (F2). The report
fills in while the messages are replayed, one after the other.

## The form

- **Folder** — the folder with the recording; a relative one is in the
  folder of the integration. Ctrl+F browses. The form says how many
  messages the folder has.
- **Route** — the route to send the messages to (←→, or its first letter)
- **Delay** — how long a stub waits before it answers: `recorded` (as
  long as the real system took), `none`, or a factor such as `0.5`
- **Ignore** — what is different each time, separated by comma: the path
  of a value in JSON (`/createdAt`, `/items/*/id`), a header
  (`header:orderTime`), or `calls` to compare the answers only

The replay really runs the route. When the route calls external systems
that are not stubbed, nothing is sent, and the screen says which systems
to stub (`camel run --stub=...`). The stubs give the recorded answers.

## Table columns

- **MESSAGE** — the number of the recorded message
- **STATUS** — same, different, or skipped (it cannot be compared)
- **VALUES** — how many values are different
- **CALLS** — how many calls to external systems are not as recorded, of
  all calls
- **WHAT** — the HTTP request, and what is different

The title has how many messages are the same, and after a replay again,
how many were the same before.

## The selected message

The detail starts with the calls of the route to external systems, and
its answer, as steps:

```
✔ sql:select ━▶ ✘ kafka:shipping ┄▶ - file:audit ━▶ + http://payments/charge ━▶ ✔ answer
```

- **✔** — as recorded
- **✘** — the route sends or answers something else
- **+** — a call that was not recorded
- **-** dotted arrow — a call that is no longer made

Then each value that is not the same, with the recorded value and the
one of now.

## With the AI

`Shift+F8` on a message that is different opens the AI panel with a
question: the values that are different, and where the route is. The AI
tells which step makes the difference, and whether it looks like a
mistake or a value that is different each time.

The AI panel (F8) can record messages and replay them too, such as "replay
recordings/orders after each change until all messages are the same". A
recording asks first. The report of its replay is on this screen, and one
replay runs at a time.

## Keys

- **↑↓** — select a message, or in the detail a value
- **Tab** — move between the messages and the detail
- **PgUp/PgDn**, **Home/End** — scroll the detail
- **r** — replay the messages again, such as after a change of the route
- **i** — ignore the selected value: it is left out of the report, and
  the next time
- **e** — change the replay: opens the form again
- **Shift+F8** — ask the AI why the selected message is different
- **s** — stop, after the message that is replayed
