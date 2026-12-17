## Camel Google PubSub Component testing

The unit tests provided are somewhat limited.
Due to the nature of the component, it needs to be tested against a server. The tests for the component, therefore,
have been split into two groups :

* Unit : <br>
  Standalone tests that can be conducted on their own
* Integration : <br>
  Tests against the Pub/Sub service of [Floci GCP](https://github.com/floci-io/floci-gcp), a local Google Cloud emulator

### Execution

The integration tests start Floci GCP in a container, through `camel-test-infra-google-pubsub`, so they need Docker or
Podman. They run with the `verify` phase:

```
mvn verify
```
