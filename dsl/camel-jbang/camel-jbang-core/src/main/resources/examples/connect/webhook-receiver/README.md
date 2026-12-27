# Webhook receiver

The payment provider tells the shop about each payment with a webhook: an HTTP call with a JSON event, signed with a
secret that both share. The shop checks the signature, answers at once, and records each payment once, afterwards.

## What you will see

```text
INFO ... webhook-receiver.camel.yaml:48 : Event EVT-1: payment.succeeded for ORD-1001, accepted
INFO ... provider.camel.yaml:33 : Provider: the shop answered 202 {"status": "accepted"}
INFO ... webhook-receiver.camel.yaml:48 : Event EVT-2: payment.succeeded for ORD-1002, accepted
INFO ... provider.camel.yaml:33 : Provider: the shop answered 202 {"status": "accepted"}
INFO ... webhook-receiver.camel.yaml:93 : Payment of 49.40 EUR for ORD-1001 recorded (event EVT-1)
INFO ... webhook-receiver.camel.yaml:48 : Event EVT-1: payment.succeeded for ORD-1001, accepted
INFO ... webhook-receiver.camel.yaml:84 : Event EVT-1 is a duplicate, skipped
INFO ... provider.camel.yaml:33 : Provider: the shop answered 202 {"status": "accepted"}
INFO ... webhook-receiver.camel.yaml:93 : Payment of 28.50 EUR for ORD-1002 recorded (event EVT-2)
INFO ... webhook-receiver.camel.yaml:33 : Rejected a webhook with a wrong signature
INFO ... provider.camel.yaml:33 : Provider: the shop answered 401 {"error": "invalid signature"}
```

The provider gets its answer before the payment is recorded: recording takes two seconds, and the webhook does not
wait for it.

## Install Camel CLI

Install [JBang](https://www.jbang.dev/download/) and the Camel CLI as described in the
[root README](../../README.md#install-the-camel-cli); `camel --version` confirms the install.

## Run it

```shell
camel run *
```

This runs the shop's webhook and a simulated payment provider in one app, on port 8080. Stop the example with
`ctrl` + `c`.

## How it works

- `events/` holds four payment events. `event-3-resent.json` is EVT-1 again: a provider sends an event again when it is
  not sure that it arrived. `event-4-forged.json` claims that the pending order ORD-1003 is paid, and is signed with
  another key, as a forger would.
- `provider.camel.yaml` plays the payment provider, so the example needs no other service. It posts each event to the
  webhook with the header `X-Signature`: the hex HMAC-SHA256 of the body, computed with Groovy and the shared secret.
  `throwExceptionOnFailure: false` lets it log the shop's answer, also a 401.
- `webhook-receiver.camel.yaml` receives `POST /webhooks/payments` with `platform-http`. It keeps the body as text
  (`convertBodyTo`), because the signature is computed over the body exactly as it arrived, and computes the expected
  signature with Groovy. A wrong or missing signature gets a 401, and `stop` ends the route.
- A valid event is logged, sent on with `wireTap` to the `seda` queue `payments`, and answered with 202 at once. The
  `payments` route records the payment, which takes two seconds (`delay`).
- An `idempotentConsumer` with an in-memory repository records each event id once and logs the resent event as a
  duplicate.
- `application.properties` holds the shared secret and the address the provider posts to.

## Build it step by step

Ask your assistant, or type it yourself, one step at a time, and run after each:

1. A route on `platform-http` for `POST /webhooks/payments` that logs the event type and id, and a provider route that
   posts the files in `events/` to it.
2. Check the header `X-Signature`: it is the HMAC-SHA256 of the body with the secret `{{webhook.secret}}`, in hex.
   Reject a wrong or missing signature with HTTP 401.
3. Answer at once with 202, and record the payment afterwards. Recording takes two seconds.
4. The provider sometimes sends the same event twice. Record each event id only once.

## Try changing

- Remove the `wireTap` and call the `payments` route directly: the provider now waits two seconds for each answer. A
  real provider gives up after a few seconds and sends the event again.
- Change `webhook.secret` in `application.properties` only: the provider still signs with the old secret in the same
  app, so both sides change together. Run `provider.camel.yaml` as its own app with another secret, and every webhook
  gets a 401.
- Keep the secret out of `application.properties`: pass it as an environment variable (`WEBHOOK_SECRET`), or read it
  from a secret store, as [kubernetes-secrets](../../cloud/kubernetes-secrets/) does.

## Integration testing

The example comes with a test in the [Citrus](https://citrusframework.org/) YAML DSL,
`test/webhook-receiver.citrus.it.yaml`, which the Camel CLI runs:

```shell
camel test run test/webhook-receiver.citrus.it.yaml
```

The test runs the webhook alone and plays the provider itself: it posts signed events and a forged one, and verifies
the 202 and 401 answers, the recorded payments and the duplicate.

## Help and contributions

If you hit any problem using Camel or have some feedback, then please
[let us know](https://camel.apache.org/community/support/).

We also love contributors, so
[get involved](https://camel.apache.org/community/contributing/) :-)

The Camel riders!
