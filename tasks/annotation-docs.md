# Option descriptions in the annotations (CAMEL-28308)

[CAMEL-28308](https://issues.apache.org/jira/browse/CAMEL-28308) makes the `description` of the annotation the only
source of the description of each option and header. The descriptions in camel-catalog are what the docs, the Camel
CLI, the MCP server, IDE tooling and AI agents read. Today the build takes the description from the annotation and,
when it has none, from the Javadoc of the field, setter or constant. Options that are documented in both places drift
apart. So the text moves into the annotation. When all modules are done, a build step generates the Javadoc of the
public methods from the annotation, so Java users keep their Javadoc in the IDE, and it can no longer drift.

This file tracks which modules are done. Anyone, person or agent, can take a module that is not done yet. The ticket is
shared, so leave it unassigned.

## Taking a module

1. Pick a module from a table below that has nothing in the "Done" column. Pick at random rather than from the top of
   the table, so that people don't start on the same one.
2. Check the
   [open pull requests for CAMEL-28308](https://github.com/apache/camel/pulls?q=is%3Apr+is%3Aopen+CAMEL-28308), so that
   you don't take a module that is already in progress.
3. Open one pull request per module, or per small family of modules (such as a few `camel-google-*` modules), with
   CAMEL-28308 in the title. In the same pull request, write `yes` in the "Done" column of each module it covers. If the
   table conflicts with another pull request, keep both changes.

## What to change

The options to change are those of `@UriParam`, `@UriPath` and `@Metadata` (endpoint options, component options and the
header constants). An option counts as described when one of its annotations has a `description`, for example a
`@UriParam` together with a `@Metadata(description = "...")`.

- **Javadoc only**: the annotation has no `description`, so the build reads the Javadoc of the field, of its setter (or
  getter) or of the header constant. Copy that text into the `description` of the annotation. Keep the text as it is
  unless it is wrong. Regenerating then gives the same description in the component JSON.
- **Both**: the annotation has a `description` and the field, setter or constant also has Javadoc. Make sure the
  annotation has the more accurate and complete of the two texts. When they say different things, check the code to
  find which one is right.
- Leave the Javadoc as it is, in both cases. The build step at the end of this task replaces the description part of
  the Javadoc with the text of the annotation, so editing or removing it now only makes the diff bigger and takes the
  Javadoc away from Java users in the meantime.
- A field such as `configuration` whose type is an `@UriParams` class is not an option: its fields are. Leave it alone.
- Change only description texts: no option names, default values, labels or types. If you find such a problem, report
  it in the pull request description.
- The Javadoc of the endpoint class (the class annotated with `@UriEndpoint`) is the description of the component
  itself. Leave it.
- The options of the API components that the build generates from the Javadoc of the library (box, braintree, dhis2,
  fhir, the Google calendar, drive, mail and sheets components, olingo2, olingo4, twilio, zendesk, as2) are not part of
  this task. Their hand-written options are, which is why `camel-as2-component` is in the table below.

## Regenerating the files

Build the project once from the root folder with `mvn clean install -Dquickly`. Then run `mvn install -DskipTests` in
these folders, in this order. Do not pass `-Dquickly` here, because it skips the formatter and the DSL generation.

1. the module
2. `catalog/camel-catalog`
3. `dsl/camel-endpointdsl`
4. `dsl/camel-componentdsl`, if a component option changed

Commit all generated files in the same commit: the component JSON and its copy in the catalog, and the Endpoint DSL and
Component DSL classes. A description that you only moved gives no diff in these files.

## Components

One row per Maven module, with the number of options and headers found on 2026-12-13 whose description is only in
Javadoc, and those that have it in both places. The numbers come from a scan of the sources and can be off by one or
two: check the module itself.

| Artifact | Module | Javadoc only | Both | Done |
|---|---|---|---|---|
| camel-a2a | `components/camel-ai/camel-a2a` | 0 | 1 | |
| camel-ai-guardrail | `components/camel-ai/camel-ai-guardrail` | 0 | 1 | |
| camel-ai-tool | `components/camel-ai/camel-ai-tool` | 0 | 1 | |
| camel-alibaba-fc | `components/camel-alibaba/camel-alibaba-fc` | 0 | 1 | |
| camel-amqp | `components/camel-amqp` | 0 | 1 | |
| camel-apicurio-registry | `components/camel-apicurio-registry` | 0 | 1 | |
| camel-arangodb | `components/camel-arangodb` | 0 | 1 | |
| camel-as2-component | `components/camel-as2/camel-as2-component` | 13 | 1 | |
| camel-atmosphere-websocket | `components/camel-atmosphere-websocket` | 1 | 0 | |
| camel-atom | `components/camel-atom` | 0 | 1 | |
| camel-avro-rpc-component | `components/camel-avro-rpc/camel-avro-rpc-component` | 1 | 0 | |
| camel-aws2-athena | `components/camel-aws/camel-aws2-athena` | 1 | 0 | |
| camel-aws2-ddb | `components/camel-aws/camel-aws2-ddb` | 2 | 0 | |
| camel-aws2-eventbridge | `components/camel-aws/camel-aws2-eventbridge` | 1 | 0 | |
| camel-aws2-rekognition | `components/camel-aws/camel-aws2-rekognition` | 1 | 0 | |
| camel-aws2-s3 | `components/camel-aws/camel-aws2-s3` | 1 | 1 | |
| camel-aws2-s3-vectors | `components/camel-aws/camel-aws2-s3-vectors` | 5 | 0 | |
| camel-azure-cosmosdb | `components/camel-azure/camel-azure-cosmosdb` | 0 | 1 | |
| camel-azure-eventhubs | `components/camel-azure/camel-azure-eventhubs` | 1 | 0 | |
| camel-azure-functions | `components/camel-azure/camel-azure-functions` | 1 | 0 | |
| camel-azure-iothub | `components/camel-azure/camel-azure-iothub` | 0 | 2 | |
| camel-azure-servicebus | `components/camel-azure/camel-azure-servicebus` | 6 | 0 | |
| camel-box-component | `components/camel-box/camel-box-component` | 2 | 0 | |
| camel-cassandraql | `components/camel-cassandraql` | 0 | 1 | |
| camel-chunk | `components/camel-chunk` | 1 | 3 | |
| camel-coap | `components/camel-coap` | 1 | 0 | |
| camel-cometd | `components/camel-cometd` | 1 | 0 | |
| camel-consul | `components/camel-consul` | 2 | 0 | |
| camel-controlbus | `components/camel-controlbus` | 2 | 0 | |
| camel-couchbase | `components/camel-couchbase` | 0 | 2 | |
| camel-crypto | `components/camel-crypto` | 0 | 13 | |
| camel-cxf-rest | `components/camel-cxf/camel-cxf-rest` | 3 | 0 | |
| camel-cxf-soap | `components/camel-cxf/camel-cxf-soap` | 5 | 0 | |
| camel-cyberark-vault | `components/camel-cyberark-vault` | 2 | 0 | |
| camel-dapr | `components/camel-dapr` | 0 | 39 | |
| camel-dns | `components/camel-dns` | 2 | 1 | |
| camel-docker | `components/camel-docker` | 8 | 25 | |
| camel-docling | `components/camel-ai/camel-docling` | 0 | 2 | |
| camel-dynamic-router | `components/camel-dynamic-router` | 0 | 39 | |
| camel-ehcache | `components/camel-ehcache` | 1 | 0 | |
| camel-elasticsearch | `components/camel-elasticsearch` | 0 | 2 | |
| camel-elasticsearch-rest-client | `components/camel-elasticsearch-rest-client` | 1 | 0 | |
| camel-file | `components/camel-file` | 0 | 22 | |
| camel-flink | `components/camel-flink` | 0 | 3 | |
| camel-ftp | `components/camel-ftp` | 1 | 8 | |
| camel-google-bigquery | `components/camel-google/camel-google-bigquery` | 2 | 0 | |
| camel-google-calendar | `components/camel-google/camel-google-calendar` | 1 | 0 | |
| camel-google-drive | `components/camel-google/camel-google-drive` | 1 | 0 | |
| camel-google-functions | `components/camel-google/camel-google-functions` | 1 | 0 | |
| camel-google-secret-manager | `components/camel-google/camel-google-secret-manager` | 1 | 0 | |
| camel-google-sheets | `components/camel-google/camel-google-sheets` | 2 | 0 | |
| camel-google-speech-to-text | `components/camel-google/camel-google-speech-to-text` | 1 | 0 | |
| camel-google-storage | `components/camel-google/camel-google-storage` | 3 | 1 | |
| camel-google-text-to-speech | `components/camel-google/camel-google-text-to-speech` | 1 | 0 | |
| camel-google-vertexai | `components/camel-google/camel-google-vertexai` | 1 | 1 | |
| camel-google-vision | `components/camel-google/camel-google-vision` | 1 | 0 | |
| camel-grpc | `components/camel-grpc` | 1 | 0 | |
| camel-hashicorp-vault | `components/camel-hashicorp-vault` | 21 | 0 | |
| camel-hazelcast | `components/camel-hazelcast` | 2 | 0 | |
| camel-hibernate | `components/camel-hibernate` | 2 | 0 | |
| camel-hivemq | `components/camel-hivemq` | 2 | 0 | |
| camel-http | `components/camel-http` | 1 | 5 | |
| camel-huggingface | `components/camel-ai/camel-huggingface` | 1 | 0 | |
| camel-ibm-cos | `components/camel-ibm/camel-ibm-cos` | 1 | 0 | |
| camel-ibm-secrets-manager | `components/camel-ibm/camel-ibm-secrets-manager` | 1 | 0 | |
| camel-iggy | `components/camel-iggy` | 1 | 3 | |
| camel-influxdb2 | `components/camel-influxdb2` | 0 | 1 | |
| camel-jdbc | `components/camel-jdbc` | 0 | 5 | |
| camel-jms | `components/camel-jms` | 1 | 29 | |
| camel-jmx | `components/camel-jmx` | 0 | 1 | |
| camel-jpa | `components/camel-jpa` | 3 | 0 | |
| camel-jsch | `components/camel-jsch` | 0 | 2 | |
| camel-jslt | `components/camel-jslt` | 1 | 1 | |
| camel-jsonata | `components/camel-jsonata` | 0 | 1 | |
| camel-jt400 | `components/camel-jt400` | 0 | 1 | |
| camel-jte | `components/camel-jte` | 1 | 1 | |
| camel-kafka | `components/camel-kafka` | 34 | 4 | |
| camel-kafka-share | `components/camel-kafka-share` | 10 | 0 | |
| camel-keycloak | `components/camel-keycloak` | 1 | 3 | |
| camel-knative-component | `components/camel-knative/camel-knative-component` | 1 | 0 | |
| camel-kserve | `components/camel-ai/camel-kserve` | 0 | 1 | |
| camel-langchain4j-agent | `components/camel-ai/camel-langchain4j-agent` | 7 | 2 | |
| camel-langchain4j-embeddingstore | `components/camel-ai/camel-langchain4j-embeddingstore` | 0 | 11 | |
| camel-langchain4j-ingest | `components/camel-ai/camel-langchain4j-ingest` | 0 | 7 | |
| camel-langchain4j-web-search | `components/camel-ai/camel-langchain4j-web-search` | 1 | 0 | |
| camel-ldap | `components/camel-ldap` | 1 | 0 | |
| camel-mail | `components/camel-mail` | 7 | 1 | |
| camel-milo | `components/camel-milo` | 9 | 2 | |
| camel-mina | `components/camel-mina` | 4 | 0 | |
| camel-mina-sftp | `components/camel-mina-sftp` | 0 | 4 | |
| camel-mllp | `components/camel-mllp` | 5 | 0 | yes |
| camel-mock | `components/camel-mock` | 0 | 11 | |
| camel-mongodb | `components/camel-mongodb` | 9 | 2 | |
| camel-mustache | `components/camel-mustache` | 3 | 1 | |
| camel-nats | `components/camel-nats` | 2 | 0 | |
| camel-neo4j | `components/camel-ai/camel-neo4j` | 1 | 1 | |
| camel-netty | `components/camel-netty` | 0 | 14 | |
| camel-netty-http | `components/camel-netty-http` | 18 | 0 | |
| camel-opa | `components/camel-opa` | 1 | 0 | |
| camel-openai | `components/camel-ai/camel-openai` | 1 | 0 | |
| camel-openfga | `components/camel-openfga` | 17 | 1 | |
| camel-opensearch | `components/camel-opensearch` | 0 | 2 | |
| camel-paho | `components/camel-paho` | 0 | 2 | |
| camel-paho-mqtt5 | `components/camel-paho-mqtt5` | 0 | 2 | |
| camel-platform-http | `components/camel-platform-http` | 0 | 2 | |
| camel-pqc | `components/camel-pqc` | 3 | 2 | |
| camel-pulsar | `components/camel-pulsar` | 4 | 0 | |
| camel-quartz | `components/camel-quartz` | 1 | 0 | |
| camel-rest | `components/camel-rest` | 1 | 0 | |
| camel-rest-postman | `components/camel-rest-postman` | 1 | 0 | |
| camel-rss | `components/camel-rss` | 0 | 1 | |
| camel-salesforce-component | `components/camel-salesforce/camel-salesforce-component` | 1 | 0 | |
| camel-servicenow-component | `components/camel-servicenow/camel-servicenow-component` | 1 | 0 | |
| camel-sjms | `components/camel-sjms` | 0 | 3 | |
| camel-slack | `components/camel-slack` | 1 | 1 | |
| camel-smb | `components/camel-smb` | 0 | 1 | |
| camel-smpp | `components/camel-smpp` | 5 | 1 | |
| camel-snmp | `components/camel-snmp` | 1 | 0 | |
| camel-spiffe | `components/camel-spiffe` | 5 | 0 | |
| camel-splunk-hec | `components/camel-splunk-hec` | 1 | 0 | |
| camel-spring-ai-chat | `components/camel-spring-parent/camel-spring-ai/camel-spring-ai-chat` | 0 | 6 | |
| camel-spring-ws | `components/camel-spring-parent/camel-spring-ws` | 6 | 0 | |
| camel-sql | `components/camel-sql` | 0 | 12 | |
| camel-tahu | `components/camel-tahu` | 3 | 2 | |
| camel-telegram | `components/camel-telegram` | 1 | 0 | |
| camel-timer | `components/camel-timer` | 4 | 0 | |
| camel-twitter | `components/camel-twitter` | 3 | 0 | |
| camel-typesafe-ai | `components/camel-ai/camel-typesafe-ai` | 0 | 1 | |
| camel-undertow | `components/camel-undertow` | 4 | 0 | |
| camel-velocity | `components/camel-velocity` | 1 | 1 | |
| camel-vertx-mqtt | `components/camel-vertx/camel-vertx-mqtt` | 9 | 0 | |
| camel-vertx-websocket | `components/camel-vertx/camel-vertx-websocket` | 2 | 2 | |
| camel-wasm | `components/camel-wasm` | 7 | 0 | |
| camel-weather | `components/camel-weather` | 0 | 1 | |
| camel-weaviate | `components/camel-ai/camel-weaviate` | 0 | 6 | |
| camel-web3j | `components/camel-web3j` | 1 | 0 | |
| camel-whatsapp | `components/camel-whatsapp` | 1 | 0 | |
| camel-xchange | `components/camel-xchange` | 0 | 2 | |

## Core, EIPs, data formats, languages and Camel Main

| Area | Where | Javadoc only | Both | Done |
|---|---|---|---|---|
| Common endpoint options | `core/camel-support` | 0 | 47 | yes |
| EIPs | `core/camel-core-model` | 9 | 249 | yes |
| Data formats | `core/camel-core-model` (`model/dataformat`) | 1 | 316 | yes |
| Languages | `core/camel-core-model` (`model/language`) | 0 | 46 | yes |
| Other model classes (rest, error handlers, configuration) | `core/camel-core-model` | 0 | 80 | yes |
| Camel Main options | `core/camel-main` | 433 | 1 | |
| Camel Main options in camel-api (rest and vault configurations) | `core/camel-api` | 128 | 0 | |

- `camel-support` is done and builds with `camel.option.docs.strict=true`. Its options (`DefaultEndpoint`,
  `ScheduledPollEndpoint`, `ResourceEndpoint`, ...) are inherited by the components, so a change of their text changes
  the JSON of every component that has them: regenerate those components, the catalog and the DSLs as well.
- `camel-core-model` is done and builds with `camel.option.docs.strict=true`: the Javadoc of the fluent builder methods
  of the Java DSL, and of the nested builders of the data formats and languages (such as `JsonDataFormat.Builder`), is
  generated from `@Metadata(description)`. A text change in the model also changes the catalog, the XML and YAML DSL
  schemas, and the JSON of the components of the data formats and languages: regenerate those as well.
- In Camel Main the options are the fields of the `*ConfigurationProperties` classes. Put the text in the
  `@Metadata(description)` of the field. The Javadoc of the setter and of the `withXxx` method is generated from it.
  The rest and vault configurations of camel-api (`RestConfiguration`, `*VaultConfiguration`) are Camel Main options
  too: their Javadoc is written by the build of camel-api.

## When all rows are done

1. The build tooling (`EndpointSchemaGeneratorMojo`, `SchemaGeneratorMojo`, `PackageDataFormatMojo`, `UpdateReadmeMojo`,
   `PrepareCamelMainMojo`) stops reading Javadoc for option descriptions and fails on an option without one.
2. A new goal of camel-package-maven-plugin writes the description of each option from the annotation (as in the
   catalog JSON) into the Javadoc of its public methods: the setters of components and configuration classes, the
   header constants, the fluent builder methods of the model and the data format builders, and the setters and
   `withXxx` methods of Camel Main. It replaces only the description part and keeps tags such as `@deprecated`,
   `@param` and `@return`. Like the other generated files, its changes are committed, so that the build fails when an
   annotation changed and the Javadoc was not regenerated.
3. Harmonize the components that document an option in the Javadoc of its private `@UriParam` or `@UriPath` field.
   The generated Javadoc goes on the setter, so the Javadoc of the field is a second copy that can drift. Remove it,
   once the annotation has the text. Then make the report flag such a field, and the strict mode fail on it. On
   2026-12-14 these were 29 fields in 10 modules: camel-vertx-mqtt (8), camel-dynamic-router (5), camel-hivemq (3),
   camel-spring-ws (3), camel-google-calendar (2), camel-google-mail (2), camel-google-sheets (2), camel-milo (2),
   camel-google-drive (1) and camel-kserve (1).
4. Resolve CAMEL-28308 and remove this file.
