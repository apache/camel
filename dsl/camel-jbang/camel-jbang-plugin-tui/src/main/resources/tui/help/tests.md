# Tests

The Citrus tests of an example or folder, run from its run options
form (F2, Run an example or Open project): the `test/*.citrus.it.yaml`
files. Each run shows its outcome, how long it took and the action that
failed. The selected run has the error and its cause, the end of the
log of the integration the test started, and the end of the log of the
test, which is live while the test runs. The detail follows the end of
the log while the test runs and when it passed; a failed run starts at
its error. An opened project lists Tests next to Overview, Source and
Upgrade (key 0).

## Steps

The detail starts with the steps of the test, the actions it runs, on
one line:

```
✔ camel:cli:run ━▶ ✔ http:send-request ━▶ ✘ http:receive-response ┄▶ ○ echo ━▶ ✔ camel:cli:stop
```

- **✔** green arrow — the action passed
- **✘** red arrow — the action failed
- **●** — the action that runs
- **○** dotted arrow — an action to come, or skipped after a failure

The finally actions follow, such as the `camel:cli:stop` with which
Citrus stops the integration. When the steps do not fit, the first ones
fall out on the left (…), so the action that runs or failed stays in
sight. The names of the actions to come are read from the test file
(or the report of an earlier run) until they ran.

## Running a test

When an example or folder has Citrus tests, the run options form starts
with a **Launch** row. ←→ on it picks what Enter does:

- run the integration, with the options of the form (the default)
- run one of the Citrus tests
- run all of them, one after the other

A test starts the integration itself, with its `camel: cli: run:`
action, and then checks it, as `camel test run <file>` does. The
options of the form do not apply to a test, so they are greyed out.
The integration the test starts shows up as any other and is selected
once it is up: the other screens can be used while the test runs. When
the test ends, it stops the integration.

The tests run one at a time, as two tests of a folder would start the
same integration on the same port. A test that is asked for while
another runs waits (queued). A test that runs longer than 15 minutes
is stopped. To stop a test early, stop the integration it started: the
test then fails.

## Table columns

- **#** — the number of the run
- **TEST** — the name of the test, or its file until it has run
- **OF** — the example or folder the test is of
- **STATUS** — queued, running, passed, failed, error (no test ran,
  such as a test file that does not parse) or timeout
- **TIME** — how long it ran, or runs
- **FAILED ACTION** — the action of the test that failed

## Keys

- **↑↓** — select a run
- **Tab** — move between the table and the detail
- **PgUp/PgDn**, **Home/End** — scroll the detail; scrolling up stops
  following the end of the log, End follows it again
- **r** — run the test of the selected run again, as a new run
- **c** — clear the runs that have ended

The same test from the command line:

```
camel test run test/orders.citrus.it.yaml
camel test run test/orders.citrus.it.yaml --json
```
