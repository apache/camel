# Option descriptions in the annotations (CAMEL-28308)

[CAMEL-28308](https://issues.apache.org/jira/browse/CAMEL-28308) makes the `description` of the annotation the only
source of the description of each option and header. The descriptions in camel-catalog are what the docs, the Camel
CLI, the MCP server, IDE tooling and AI agents read. The build takes the description from the annotation and, when it
has none, from the Javadoc of the field, setter or constant. Options that are documented in both places drift apart.
So the text moves into the annotation, and the build writes the Javadoc of the setters and header constants from it,
so Java users keep their Javadoc in the IDE and it can no longer drift.

The core modules are done: `camel-api`, `camel-support`, `camel-core-model` and `camel-main` build in strict mode (see
below). What is left are the components in the table below. This file tracks which of them are done. Anyone, person or
agent, can take a module that is not done yet. The ticket is shared, so leave it unassigned.

## Taking a module

1. Pick a module from a table below that has nothing in the "Done" column. Pick at random rather than from the top of
   the table, so that people don't start on the same one. Many modules have only one or two options to change, which
   makes them a good first contribution.
2. Check the
   [open pull requests for CAMEL-28308](https://github.com/apache/camel/pulls?q=is%3Apr+is%3Aopen+CAMEL-28308), so that
   you don't take a module that is already in progress.
3. Open one pull request per module, or per small family of modules (such as a few `camel-google-*` modules), with
   CAMEL-28308 in the title. In the same pull request, write `yes` in the "Done" column of each module it covers. If the
   table conflicts with another pull request, keep both changes.

The `components/camel-mllp` part of [#31877](https://github.com/apache/camel/pull/31877) is a small example of a
module done this way.

## What to change

The options to change are those of `@UriParam`, `@UriPath` and `@Metadata` (endpoint options, component options and the
header constants). An option counts as described when one of its annotations has a `description`, for example a
`@UriParam` together with a `@Metadata(description = "...")`.

1. List what to change with the report of the build. In the folder of the module, run
   `mvn install -DskipTests -Dcamel.option.docs.report=true`. The build lists each option whose description is only in
   Javadoc, each option whose annotation and Javadoc have different texts, and each option field that has Javadoc.
2. Change the annotations:
   - **Javadoc only**: the annotation has no `description`, so the build reads the Javadoc of the field, of its setter
     (or getter) or of the header constant. Copy that text into the `description` of the annotation. Keep the text as
     it is unless it is wrong. Regenerating then gives the same description in the component JSON.
   - **Different texts**: the annotation has a `description` and the field, setter or constant has Javadoc that says
     something else. Make sure the annotation has the more accurate and complete of the two texts. When they say
     different things, check the code to find which one is right.
   - **Field with Javadoc**: a field annotated with `@UriParam` or `@UriPath` has no Javadoc, as the generated Javadoc
     goes on its setter. Remove the Javadoc of the field once the annotation has its text. This includes a field such
     as `configuration` whose type is an `@UriParams` class. Such a field is not an option itself (its fields are), so
     leave it alone otherwise.
3. Turn on the strict mode: add `<camel.option.docs.strict>true</camel.option.docs.strict>` to the `<properties>` of
   the `pom.xml` of the module. The build then fails on an option described only in Javadoc and on an option field with
   Javadoc, so the module stays done. It also writes the description of each option into the Javadoc of its setter
   and of each header into the Javadoc of its constant, and adds the Javadoc when it is missing. It replaces only the
   description part and keeps tags such as `@deprecated`. The getter of an option with a setter has no Javadoc of its
   own: the build removes it, with its tags but `@since`, which the public API of `core/camel-api` has on each
   method (an option without a setter keeps the Javadoc of its getter). The reason
   of a deprecation goes in `@Metadata(deprecationNote = "...")` of the field: the build fails on a getter whose
   `@deprecated` tag has a text that the field has not as `deprecationNote`, until it is moved there. Do not edit that
   Javadoc by hand: change the annotation and build again.

### Other rules

- Change only description texts: no option names, default values, labels or types. If you find such a problem, report
  it in the pull request description.
- The Javadoc of the endpoint class (the class annotated with `@UriEndpoint`) is the description of the component
  itself. Leave it.
- The options of the API components that the build generates from the Javadoc of the library (box, braintree, dhis2,
  fhir, the Google calendar, drive, mail and sheets components, olingo2, olingo4, twilio, zendesk, as2) are not part of
  this task. Their hand-written options are, which is why `camel-as2-component` is in the table below.
- Some modules share their options with other modules, such as `camel-ftp-common`, `camel-kafka-common` or
  `camel-jms` (which `camel-amqp` and others extend). A text change there changes the JSON of those modules as well:
  regenerate them too.
- A shared module without components of its own, such as `camel-ftp-common`, has no row in the tables. The report of
  the components that use it lists its options, so fix them together with those components. Turn on the strict mode in
  the shared module too: its own build writes the Javadoc of its classes, as the build of a component does not write
  the sources of another module. `camel-kafka-common` and `camel-ftp-common` are done.

## Regenerating the files

Build the project once from the root folder with `mvn clean install -Dquickly`. Then run `mvn install -DskipTests` in
these folders, in this order. Do not pass `-Dquickly` here, because it skips the formatter and the DSL generation.

1. the module, and the modules that share its options
2. `catalog/camel-catalog`
3. `dsl/camel-endpointdsl`
4. `dsl/camel-componentdsl`, if a component option changed

Commit all changed files in the same commit: the annotations, the `pom.xml`, the Javadoc the build wrote, the component
JSON and its copy in the catalog, and the Endpoint DSL and Component DSL classes. A description that you only moved
gives no diff in the JSON files. Build the module once more: it must not change anything.

## Components

One row per Maven module, with the number of options and headers found on 2026-12-13 whose description is only in
Javadoc, and those that have it in both places. The numbers come from a scan of the sources and can be off by one or
two: check the module itself.

| Artifact | Module | Javadoc only | Both | Done |
|---|---|---|---|---|
| camel-a2a | `components/camel-ai/camel-a2a` | 0 | 1 | yes |
| camel-ai-guardrail | `components/camel-ai/camel-ai-guardrail` | 0 | 1 | yes |
| camel-ai-tool | `components/camel-ai/camel-ai-tool` | 0 | 1 | yes |
| camel-alibaba-fc | `components/camel-alibaba/camel-alibaba-fc` | 0 | 1 | yes |
| camel-amqp | `components/camel-amqp` | 0 | 1 | yes |
| camel-apicurio-registry | `components/camel-apicurio-registry` | 0 | 1 | yes |
| camel-arangodb | `components/camel-arangodb` | 0 | 1 | yes |
| camel-as2-component | `components/camel-as2/camel-as2-component` | 13 | 1 | yes |
| camel-atmosphere-websocket | `components/camel-atmosphere-websocket` | 1 | 0 | yes |
| camel-atom | `components/camel-atom` | 0 | 1 | yes |
| camel-avro-rpc-component | `components/camel-avro-rpc/camel-avro-rpc-component` | 1 | 0 | yes |
| camel-aws2-athena | `components/camel-aws/camel-aws2-athena` | 1 | 0 | yes |
| camel-aws2-ddb | `components/camel-aws/camel-aws2-ddb` | 2 | 0 | yes |
| camel-aws2-eventbridge | `components/camel-aws/camel-aws2-eventbridge` | 1 | 0 | yes |
| camel-aws2-rekognition | `components/camel-aws/camel-aws2-rekognition` | 1 | 0 | yes |
| camel-aws2-s3 | `components/camel-aws/camel-aws2-s3` | 1 | 1 | yes |
| camel-aws2-s3-vectors | `components/camel-aws/camel-aws2-s3-vectors` | 5 | 0 | yes |
| camel-azure-cosmosdb | `components/camel-azure/camel-azure-cosmosdb` | 0 | 1 | yes |
| camel-azure-eventhubs | `components/camel-azure/camel-azure-eventhubs` | 1 | 0 | yes |
| camel-azure-functions | `components/camel-azure/camel-azure-functions` | 1 | 0 | yes |
| camel-azure-iothub | `components/camel-azure/camel-azure-iothub` | 0 | 2 | yes |
| camel-azure-servicebus | `components/camel-azure/camel-azure-servicebus` | 6 | 0 | yes |
| camel-box-component | `components/camel-box/camel-box-component` | 2 | 0 | yes |
| camel-cassandraql | `components/camel-cassandraql` | 0 | 1 | yes |
| camel-chunk | `components/camel-chunk` | 1 | 3 | yes |
| camel-coap | `components/camel-coap` | 1 | 0 | yes |
| camel-cometd | `components/camel-cometd` | 1 | 0 | yes |
| camel-consul | `components/camel-consul` | 2 | 0 | yes |
| camel-controlbus | `components/camel-controlbus` | 2 | 0 | yes |
| camel-couchbase | `components/camel-couchbase` | 0 | 2 | yes |
| camel-crypto | `components/camel-crypto` | 0 | 13 | yes |
| camel-cxf-rest | `components/camel-cxf/camel-cxf-rest` | 3 | 0 | yes |
| camel-cxf-soap | `components/camel-cxf/camel-cxf-soap` | 5 | 0 | yes |
| camel-cyberark-vault | `components/camel-cyberark-vault` | 2 | 0 | yes |
| camel-dapr | `components/camel-dapr` | 0 | 39 | yes |
| camel-dns | `components/camel-dns` | 2 | 1 | yes |
| camel-docker | `components/camel-docker` | 8 | 25 | yes |
| camel-docling | `components/camel-ai/camel-docling` | 0 | 2 | yes |
| camel-dynamic-router | `components/camel-dynamic-router` | 0 | 39 | yes |
| camel-ehcache | `components/camel-ehcache` | 1 | 0 | yes |
| camel-elasticsearch | `components/camel-elasticsearch` | 0 | 2 | yes |
| camel-elasticsearch-rest-client | `components/camel-elasticsearch-rest-client` | 1 | 0 | yes |
| camel-file | `components/camel-file` | 0 | 22 | yes |
| camel-flink | `components/camel-flink` | 0 | 3 | yes |
| camel-ftp | `components/camel-ftp` | 1 | 8 | yes |
| camel-google-bigquery | `components/camel-google/camel-google-bigquery` | 2 | 0 | yes |
| camel-google-calendar | `components/camel-google/camel-google-calendar` | 1 | 0 | yes |
| camel-google-drive | `components/camel-google/camel-google-drive` | 1 | 0 | yes |
| camel-google-functions | `components/camel-google/camel-google-functions` | 1 | 0 | yes |
| camel-google-secret-manager | `components/camel-google/camel-google-secret-manager` | 1 | 0 | yes |
| camel-google-sheets | `components/camel-google/camel-google-sheets` | 2 | 0 | yes |
| camel-google-speech-to-text | `components/camel-google/camel-google-speech-to-text` | 1 | 0 | yes |
| camel-google-storage | `components/camel-google/camel-google-storage` | 3 | 1 | yes |
| camel-google-text-to-speech | `components/camel-google/camel-google-text-to-speech` | 1 | 0 | yes |
| camel-google-vertexai | `components/camel-google/camel-google-vertexai` | 1 | 1 | yes |
| camel-google-vision | `components/camel-google/camel-google-vision` | 1 | 0 | yes |
| camel-grpc | `components/camel-grpc` | 1 | 0 | yes |
| camel-hashicorp-vault | `components/camel-hashicorp-vault` | 21 | 0 | yes |
| camel-hazelcast | `components/camel-hazelcast` | 2 | 0 | yes |
| camel-hibernate | `components/camel-hibernate` | 2 | 0 | yes |
| camel-hivemq | `components/camel-hivemq` | 2 | 0 | yes |
| camel-http | `components/camel-http` | 1 | 5 | yes |
| camel-huggingface | `components/camel-ai/camel-huggingface` | 1 | 0 | yes |
| camel-ibm-cos | `components/camel-ibm/camel-ibm-cos` | 1 | 0 | yes |
| camel-ibm-secrets-manager | `components/camel-ibm/camel-ibm-secrets-manager` | 1 | 0 | yes |
| camel-iggy | `components/camel-iggy` | 1 | 3 | yes |
| camel-influxdb2 | `components/camel-influxdb2` | 0 | 1 | yes |
| camel-jdbc | `components/camel-jdbc` | 0 | 5 | yes |
| camel-jms | `components/camel-jms` | 1 | 29 | yes |
| camel-jmx | `components/camel-jmx` | 0 | 1 | yes |
| camel-jpa | `components/camel-jpa` | 3 | 0 | yes |
| camel-jsch | `components/camel-jsch` | 0 | 2 | yes |
| camel-jslt | `components/camel-jslt` | 1 | 1 | yes |
| camel-jsonata | `components/camel-jsonata` | 0 | 1 | yes |
| camel-jt400 | `components/camel-jt400` | 0 | 1 | yes |
| camel-jte | `components/camel-jte` | 1 | 1 | yes |
| camel-kafka | `components/camel-kafka` | 34 | 4 | yes |
| camel-kafka-share | `components/camel-kafka-share` | 10 | 0 | yes |
| camel-keycloak | `components/camel-keycloak` | 1 | 3 | yes |
| camel-knative-component | `components/camel-knative/camel-knative-component` | 1 | 0 | yes |
| camel-kserve | `components/camel-ai/camel-kserve` | 0 | 1 | yes |
| camel-langchain4j-agent | `components/camel-ai/camel-langchain4j-agent` | 7 | 2 | yes |
| camel-langchain4j-embeddingstore | `components/camel-ai/camel-langchain4j-embeddingstore` | 0 | 11 | yes |
| camel-langchain4j-ingest | `components/camel-ai/camel-langchain4j-ingest` | 0 | 7 | yes |
| camel-langchain4j-web-search | `components/camel-ai/camel-langchain4j-web-search` | 1 | 0 | yes |
| camel-ldap | `components/camel-ldap` | 1 | 0 | yes |
| camel-mail | `components/camel-mail` | 7 | 1 | yes |
| camel-milo | `components/camel-milo` | 9 | 2 | yes |
| camel-mina | `components/camel-mina` | 4 | 0 | yes |
| camel-mina-sftp | `components/camel-mina-sftp` | 0 | 4 | yes |
| camel-mllp | `components/camel-mllp` | 5 | 0 | yes |
| camel-mock | `components/camel-mock` | 0 | 11 | yes |
| camel-mongodb | `components/camel-mongodb` | 9 | 2 | yes |
| camel-mustache | `components/camel-mustache` | 3 | 1 | yes |
| camel-nats | `components/camel-nats` | 2 | 0 | yes |
| camel-neo4j | `components/camel-ai/camel-neo4j` | 1 | 1 | yes |
| camel-netty | `components/camel-netty` | 0 | 14 | yes |
| camel-netty-http | `components/camel-netty-http` | 18 | 0 | yes |
| camel-opa | `components/camel-opa` | 1 | 0 | yes |
| camel-openai | `components/camel-ai/camel-openai` | 1 | 0 | yes |
| camel-openfga | `components/camel-openfga` | 17 | 1 | yes |
| camel-opensearch | `components/camel-opensearch` | 0 | 2 | yes |
| camel-paho | `components/camel-paho` | 0 | 2 | yes |
| camel-paho-mqtt5 | `components/camel-paho-mqtt5` | 0 | 2 | yes |
| camel-platform-http | `components/camel-platform-http` | 0 | 2 | yes |
| camel-pqc | `components/camel-pqc` | 3 | 2 | yes |
| camel-pulsar | `components/camel-pulsar` | 4 | 0 | yes |
| camel-quartz | `components/camel-quartz` | 1 | 0 | yes |
| camel-rest | `components/camel-rest` | 1 | 0 | yes |
| camel-rest-postman | `components/camel-rest-postman` | 1 | 0 | yes |
| camel-rss | `components/camel-rss` | 0 | 1 | yes |
| camel-salesforce-component | `components/camel-salesforce/camel-salesforce-component` | 1 | 0 | yes |
| camel-servicenow-component | `components/camel-servicenow/camel-servicenow-component` | 1 | 0 | yes |
| camel-sjms | `components/camel-sjms` | 0 | 3 | yes |
| camel-slack | `components/camel-slack` | 1 | 1 | yes |
| camel-smb | `components/camel-smb` | 0 | 1 | yes |
| camel-smpp | `components/camel-smpp` | 5 | 1 | yes |
| camel-snmp | `components/camel-snmp` | 1 | 0 | yes |
| camel-spiffe | `components/camel-spiffe` | 5 | 0 | yes |
| camel-splunk-hec | `components/camel-splunk-hec` | 1 | 0 | yes |
| camel-spring-ai-chat | `components/camel-spring-parent/camel-spring-ai/camel-spring-ai-chat` | 0 | 6 | yes |
| camel-spring-ws | `components/camel-spring-parent/camel-spring-ws` | 6 | 0 | yes |
| camel-sql | `components/camel-sql` | 0 | 12 | yes |
| camel-tahu | `components/camel-tahu` | 3 | 2 | yes |
| camel-telegram | `components/camel-telegram` | 1 | 0 | yes |
| camel-timer | `components/camel-timer` | 4 | 0 | yes |
| camel-twitter | `components/camel-twitter` | 3 | 0 | yes |
| camel-typesafe-ai | `components/camel-ai/camel-typesafe-ai` | 0 | 1 | yes |
| camel-undertow | `components/camel-undertow` | 4 | 0 | yes |
| camel-velocity | `components/camel-velocity` | 1 | 1 | yes |
| camel-vertx-mqtt | `components/camel-vertx/camel-vertx-mqtt` | 9 | 0 | yes |
| camel-vertx-websocket | `components/camel-vertx/camel-vertx-websocket` | 2 | 2 | yes |
| camel-wasm | `components/camel-wasm` | 7 | 0 | yes |
| camel-weather | `components/camel-weather` | 0 | 1 | yes |
| camel-weaviate | `components/camel-ai/camel-weaviate` | 0 | 6 | yes |
| camel-web3j | `components/camel-web3j` | 1 | 0 | yes |
| camel-whatsapp | `components/camel-whatsapp` | 1 | 0 | yes |
| camel-xchange | `components/camel-xchange` | 0 | 2 | yes |

## Core, EIPs, data formats, languages and Camel Main

| Area | Where | Javadoc only | Both | Done |
|---|---|---|---|---|
| Common endpoint options | `core/camel-support` | 0 | 47 | yes |
| EIPs | `core/camel-core-model` | 9 | 249 | yes |
| Data formats | `core/camel-core-model` (`model/dataformat`) | 1 | 316 | yes |
| Languages | `core/camel-core-model` (`model/language`) | 0 | 46 | yes |
| Other model classes (rest, error handlers, configuration) | `core/camel-core-model` | 0 | 80 | yes |
| Camel Main options | `core/camel-main` | 433 | 1 | yes |
| Camel Main options in camel-api (rest and vault configurations) | `core/camel-api` | 128 | 0 | yes |

These modules build with `camel.option.docs.strict=true`. A text change in them changes many generated files:

- `camel-support`: its options (`DefaultEndpoint`, `ScheduledPollEndpoint`, `ResourceEndpoint`, ...) are inherited by
  the components. Regenerate the components that have the option, the catalog and the DSLs.
- `camel-core-model`: the builder Javadoc of the Java DSL and of the data formats and languages (such as
  `JsonDataFormat.Builder`) is generated from `@Metadata(description)`. Regenerate the catalog, the XML DSL schemas
  (`core/camel-xml-io`, and `components/camel-spring-parent/camel-spring-xml` with `mvn clean install`), the YAML DSL
  (`dsl/camel-yaml-dsl`, after the catalog, and then the catalog again), and the components of the data formats and
  languages whose text changed.
- `camel-main`: the options are the fields of the `*ConfigurationProperties` classes, and the Javadoc of the setter and
  of the `withXxx` method is generated. The rest and vault configurations of `camel-api` (`RestConfiguration`,
  `*VaultConfiguration`) are Camel Main options too: their Javadoc is written by the build of `camel-api`.

## When all rows are done

1. The strict mode becomes the default of camel-package-maven-plugin, and the `camel.option.docs.strict` property
   leaves the `pom.xml` files. The build tooling (`EndpointSchemaGeneratorMojo`, `SchemaGeneratorMojo`,
   `PackageDataFormatMojo`, `UpdateReadmeMojo`, `PrepareCamelMainMojo`) stops reading Javadoc for option descriptions
   and fails on an option without one.
2. Resolve CAMEL-28308 and remove this file.
