# Scatter-gather

The shop restocks its products. For each restock request it asks three suppliers for a quote at the same time, waits
at most two seconds, and picks the best price: a slow supplier and a supplier that fails do not hold the shop up.

## What you will see

```text
INFO ... scatter-gather.camel.yaml:25 : Restock RST-1001: asking 3 suppliers for 50 x CAMEL-MUG
INFO ... scatter-gather.camel.yaml:117 : Supplier A quotes 4.25 (2-day delivery)
INFO ... scatter-gather.camel.yaml:117 : Supplier C quotes 4.25 (1-day delivery)
INFO ... scatter-gather.camel.yaml:45 : Restock RST-1001: 2 quote(s) in time
INFO ... scatter-gather.camel.yaml:52 : Restock RST-1001: best price 4.25 from C (1-day delivery)
INFO ... scatter-gather.camel.yaml:117 : Supplier B quotes 3.95 (3-day delivery)
INFO ... scatter-gather.camel.yaml:25 : Restock RST-1002: asking 3 suppliers for 20 x CAMEL-HOODIE
INFO ... scatter-gather.camel.yaml:117 : Supplier A quotes 4.25 (2-day delivery)
INFO ... scatter-gather.camel.yaml:123 : Supplier C failed: HTTP operation failed invoking http://localhost:8080/supplier/C with statusCode: 404
INFO ... scatter-gather.camel.yaml:45 : Restock RST-1002: 1 quote(s) in time
INFO ... scatter-gather.camel.yaml:52 : Restock RST-1002: best price 4.25 from A (2-day delivery)
INFO ... scatter-gather.camel.yaml:117 : Supplier B quotes 3.95 (3-day delivery)
```

Supplier B is the cheapest, but its quote comes after three seconds, too late for the two-second limit: it is logged
after the shop has chosen.

## Install Camel CLI

Install [JBang](https://www.jbang.dev/download/) and the Camel CLI as described in the
[root README](../../README.md#install-the-camel-cli); `camel --version` confirms the install.

## Run it

```shell
camel run *
```

This runs the shop's routes and the three suppliers in one app, on port 8080. Stop the example with `ctrl` + `c`.

## How it works

- `restock/` holds two restock requests: 50 mugs and 20 hoodies.
- `suppliers.camel.yaml` plays the three suppliers, so the example needs no other service. They answer
  `POST /supplier/{supplier}` with a quote: A at once, B with a lower price after 3 seconds, C with the same price as A
  and a shorter delivery time. C does not sell hoodies and answers 404.
- `scatter-gather.camel.yaml` reads one request at a time (`maxMessagesPerPoll: 1`, sorted by name with
  `eagerMaxMessagesPerPoll: false`). A `multicast` with `parallelProcessing: true` sends a copy of the request to the
  three suppliers at the same time. `timeout` (two seconds, `quote.timeout`) stops the waiting; a quote that comes later
  is left out. `GroupedBodyAggregationStrategy` collects the quotes into a list.
- Each supplier has a small `direct` route that sets its name, then `ask-supplier` posts the request with `toD`. Its
  `doTry` catches a failure, logs it and returns an empty body instead of a quote, so one failing supplier does not
  fail the restock.
- Groovy removes the empty bodies and picks the lowest price; on the same price, the shorter delivery time
  (`min` with a comparator).
- `application.properties` holds the suppliers' address and the timeout.

## Build it step by step

Ask your assistant, or type it yourself, one step at a time, and run after each:

1. Three supplier routes on `platform-http` that answer `POST /supplier/{supplier}` with a quote, and a file route
   on `restock` that asks supplier A, B and C one after another and logs each quote.
2. Ask the three suppliers at the same time, and wait at most two seconds. Log how many quotes came in time.
3. Supplier C does not sell hoodies and answers 404. Go on with the other quotes, and log
   "Supplier C failed: ..." with the reason.
4. Pick the lowest price. On the same price, pick the shorter delivery time, and log
   "Restock RST-1001: best price 4.25 from C (1-day delivery)".

## Try changing

- Set `quote.timeout=4000`: supplier B is in time, and its lower price wins.
- Remove `parallelProcessing: true`: the suppliers are asked one after another, and the timeout no longer helps,
  as it applies only to parallel processing.
- Make supplier A fail too, for example by changing its path: the restock then gets one quote or none, and Groovy's
  `min` gives `null` for an empty list.

## Integration testing

The example comes with a test in the [Citrus](https://citrusframework.org/) YAML DSL,
`test/scatter-gather.citrus.it.yaml`, which the Camel CLI runs:

```shell
camel test run test/scatter-gather.citrus.it.yaml
```

The test runs the suppliers and the shop as two integrations, and verifies the quotes in time, the best price, the
tie on price and the failing supplier.

## Help and contributions

If you hit any problem using Camel or have some feedback, then please
[let us know](https://camel.apache.org/community/support/).

We also love contributors, so
[get involved](https://camel.apache.org/community/contributing/) :-)

The Camel riders!
