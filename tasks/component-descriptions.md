# Component and option descriptions (CAMEL-23832)

[CAMEL-23832](https://issues.apache.org/jira/browse/CAMEL-23832) improves the description of every component option and
the description of what each component does. The goal is clarity for people and AI tools. The EIPs already have improved
descriptions.

This file tracks which components are done. Anyone, person or agent, can take a component that is not done yet. The
ticket is shared, so leave it unassigned.

## Taking a component

1. Pick a component from the table that has nothing in the "Done" column. Pick at random rather than from the top of the
   table, so that people don't start on the same one.
2. Check the
   [open pull requests for CAMEL-23832](https://github.com/apache/camel/pulls?q=is%3Apr+is%3Aopen+CAMEL-23832), so that
   you don't take a component that is already in progress.
3. Open one pull request per component, with CAMEL-23832 in the title. In the same pull request, write `yes` in the
   "Done" column of the component. If the pull request covers only some of its schemes, write those schemes instead. If
   the table conflicts with another pull request, keep both changes.

## What to change

- Rewrite the option and header descriptions that are wrong, empty, cut off or unclear. Leave a description that is
  correct and clear as it is.
- Put each new text in the `description` attribute of `@UriParam`, `@UriPath` or `@Metadata`, and remove the setter
  Javadoc that held the old text.
- Use the official terms of Java and of the library that the component uses, and describe only what the code does.
- The component description is the Javadoc of the endpoint class, the class annotated with `@UriEndpoint`. Write one
  sentence that says what the component does, starting with a verb such as Send, Receive or Expose, and name no options.
  It appears in one-line places, such as the component list on the website. The build keeps the Javadoc only up to the
  first line that ends with a period.
- Change only description text: no option names, default values, labels or types. If you find such a problem, for
  example a wrong label, report it in the pull request description. The reviewers can then decide how to fix it.

## Regenerating the files

Build the project once from the root folder with `mvn clean install -Dquickly`. Then run `mvn install -DskipTests` in
these folders, in this order. Do not pass `-Dquickly` here, because it skips the formatter and the DSL generation.

1. the component module
2. `catalog/camel-catalog`
3. `dsl/camel-endpointdsl`
4. `dsl/camel-componentdsl`, if a component option or the component description changed

Commit all generated files in the same commit: the component JSON and its copy in the catalog, the Endpoint DSL and
Component DSL classes. If the component description changed, also commit the doc page and its copy in the catalog.

## Components

One row per Maven artifact, with the schemes that it provides. A pull request that adds or removes a component also adds
or removes its row.

| Artifact | Schemes | Done |
|---|---|---|
| camel-a2a | a2a | yes |
| camel-activemq | activemq | yes |
| camel-activemq6 | activemq6 | yes |
| camel-ai-prompt | ai-prompt | yes |
| camel-ai-resource | ai-resource | yes |
| camel-ai-tool | ai-tool | yes |
| camel-alibaba-eventbridge | alibaba-eventbridge | yes |
| camel-alibaba-fc | alibaba-fc | yes |
| camel-alibaba-kms | alibaba-kms | yes |
| camel-alibaba-mns | alibaba-mns | yes |
| camel-alibaba-oss | alibaba-oss | yes |
| camel-alibaba-ots | alibaba-ots | yes |
| camel-alibaba-sls | alibaba-sls | yes |
| camel-alibaba-sms | alibaba-sms | yes |
| camel-amqp | amqp | yes |
| camel-apicurio-registry | apicurio-registry | yes |
| camel-arangodb | arangodb | yes |
| camel-as2 | as2 | yes |
| camel-asterisk | asterisk | yes |
| camel-atmosphere-websocket | atmosphere-websocket | yes |
| camel-atom | atom | yes |
| camel-avro-rpc | avro | yes |
| camel-aws-bedrock | aws-bedrock, aws-bedrock-agent, aws-bedrock-agent-runtime | yes |
| camel-aws-cloudtrail | aws-cloudtrail | yes |
| camel-aws-config | aws-config | yes |
| camel-aws-parameter-store | aws-parameter-store | yes |
| camel-aws-secrets-manager | aws-secrets-manager | yes |
| camel-aws-security-hub | aws-security-hub | yes |
| camel-aws2-athena | aws2-athena | yes |
| camel-aws2-comprehend | aws2-comprehend | yes |
| camel-aws2-cw | aws2-cw | yes |
| camel-aws2-ddb | aws2-ddb, aws2-ddbstream | yes |
| camel-aws2-ec2 | aws2-ec2 | yes |
| camel-aws2-ecs | aws2-ecs | yes |
| camel-aws2-eks | aws2-eks | yes |
| camel-aws2-eventbridge | aws2-eventbridge | yes |
| camel-aws2-iam | aws2-iam | yes |
| camel-aws2-kinesis | aws2-kinesis, aws2-kinesis-firehose | yes |
| camel-aws2-kms | aws2-kms | yes |
| camel-aws2-lambda | aws2-lambda | yes |
| camel-aws2-mq | aws2-mq | yes |
| camel-aws2-msk | aws2-msk | yes |
| camel-aws2-polly | aws2-polly | yes |
| camel-aws2-redshift | aws2-redshift-data | yes |
| camel-aws2-rekognition | aws2-rekognition | yes |
| camel-aws2-s3 | aws2-s3 | yes |
| camel-aws2-s3-vectors | aws2-s3-vectors | yes |
| camel-aws2-ses | aws2-ses | yes |
| camel-aws2-sns | aws2-sns | yes |
| camel-aws2-sqs | aws2-sqs | yes |
| camel-aws2-step-functions | aws2-step-functions | yes |
| camel-aws2-sts | aws2-sts | yes |
| camel-aws2-textract | aws2-textract | yes |
| camel-aws2-timestream | aws2-timestream | yes |
| camel-aws2-transcribe | aws2-transcribe | yes |
| camel-aws2-translate | aws2-translate | yes |
| camel-azure-cosmosdb | azure-cosmosdb | yes |
| camel-azure-eventgrid | azure-eventgrid | yes |
| camel-azure-eventhubs | azure-eventhubs | yes |
| camel-azure-files | azure-files | yes |
| camel-azure-functions | azure-functions | yes |
| camel-azure-iothub | azure-iothub | yes |
| camel-azure-key-vault | azure-key-vault | yes |
| camel-azure-servicebus | azure-servicebus | yes |
| camel-azure-storage-blob | azure-storage-blob | yes |
| camel-azure-storage-datalake | azure-storage-datalake | yes |
| camel-azure-storage-queue | azure-storage-queue | yes |
| camel-bean | bean, class | yes |
| camel-bean-validator | bean-validator | yes |
| camel-bonita | bonita | yes |
| camel-box | box | yes |
| camel-braintree | braintree | yes |
| camel-browse | browse | yes |
| camel-caffeine | caffeine-cache, caffeine-loadcache | yes |
| camel-camunda | camunda | yes |
| camel-cassandraql | cql | yes |
| camel-cedar | cedar | yes |
| camel-chatscript | chatscript | yes |
| camel-chunk | chunk | yes |
| camel-clickhouse | clickhouse | yes |
| camel-clickup | clickup | yes |
| camel-cm-sms | cm-sms | yes |
| camel-coap | coap, coap+tcp, coaps, coaps+tcp | yes |
| camel-cometd | cometd, cometds | yes |
| camel-consul | consul | yes |
| camel-controlbus | controlbus | yes |
| camel-couchbase | couchbase | yes |
| camel-couchdb | couchdb | yes |
| camel-cron | cron | yes |
| camel-crypto | crypto | yes |
| camel-cxf-rest | cxfrs | yes |
| camel-cxf-soap | cxf | yes |
| camel-cyberark-vault | cyberark-vault | yes |
| camel-dapr | dapr | yes |
| camel-dataformat | dataformat | yes |
| camel-dataset | dataset, dataset-test | yes |
| camel-debezium-db2 | debezium-db2 | yes |
| camel-debezium-mongodb | debezium-mongodb | yes |
| camel-debezium-mysql | debezium-mysql | yes |
| camel-debezium-oracle | debezium-oracle | yes |
| camel-debezium-postgres | debezium-postgres | yes |
| camel-debezium-sqlserver | debezium-sqlserver | yes |
| camel-dfdl | dfdl | yes |
| camel-dhis2 | dhis2 | yes |
| camel-direct | direct | yes |
| camel-disruptor | disruptor, disruptor-vm | yes |
| camel-djl | djl | yes |
| camel-dns | dns | yes |
| camel-docker | docker | yes |
| camel-docling | docling | yes |
| camel-drill | drill | yes |
| camel-dropbox | dropbox | yes |
| camel-duckdb | duckdb | yes |
| camel-dynamic-router | dynamic-router, dynamic-router-control | yes |
| camel-ehcache | ehcache | yes |
| camel-elasticsearch | elasticsearch | yes |
| camel-elasticsearch-rest-client | elasticsearch-rest-client | yes |
| camel-event | event | yes |
| camel-exec | exec | yes |
| camel-fhir | fhir | yes |
| camel-file | file | yes |
| camel-file-watch | file-watch | yes |
| camel-flatpack | flatpack | yes |
| camel-flink | flink | yes |
| camel-flowable | flowable | yes |
| camel-fop | fop | yes |
| camel-freemarker | freemarker | yes |
| camel-ftp | ftp, ftps, sftp | yes |
| camel-geocoder | geocoder | yes |
| camel-git | git | yes |
| camel-github2 | github2 | yes |
| camel-google-bigquery | google-bigquery, google-bigquery-sql | yes |
| camel-google-calendar | google-calendar, google-calendar-stream | yes |
| camel-google-drive | google-drive | yes |
| camel-google-firestore | google-firestore | yes |
| camel-google-functions | google-functions | yes |
| camel-google-mail | google-mail, google-mail-stream | yes |
| camel-google-pubsub | google-pubsub | yes |
| camel-google-secret-manager | google-secret-manager | yes |
| camel-google-sheets | google-sheets, google-sheets-stream | yes |
| camel-google-speech-to-text | google-speech-to-text | yes |
| camel-google-storage | google-storage | yes |
| camel-google-text-to-speech | google-text-to-speech | yes |
| camel-google-vertexai | google-vertexai | yes |
| camel-google-vision | google-vision | yes |
| camel-graphql | graphql | yes |
| camel-grpc | grpc | yes |
| camel-hashicorp-vault | hashicorp-vault | yes |
| camel-hazelcast | hazelcast-instance, hazelcast-list, hazelcast-map, hazelcast-multimap, hazelcast-pncounter, hazelcast-queue, hazelcast-replicatedmap, hazelcast-ringbuffer, hazelcast-seda, hazelcast-set, hazelcast-topic | yes |
| camel-hibernate | hibernate | yes |
| camel-hivemq | hivemq | yes |
| camel-http | http, https | yes |
| camel-huaweicloud-dms | hwcloud-dms | yes |
| camel-huaweicloud-frs | hwcloud-frs | yes |
| camel-huaweicloud-functiongraph | hwcloud-functiongraph | yes |
| camel-huaweicloud-iam | hwcloud-iam | yes |
| camel-huaweicloud-imagerecognition | hwcloud-imagerecognition | yes |
| camel-huaweicloud-obs | hwcloud-obs | yes |
| camel-huaweicloud-smn | hwcloud-smn | yes |
| camel-huggingface | huggingface | yes |
| camel-ibm-cos | ibm-cos | yes |
| camel-ibm-secrets-manager | ibm-secrets-manager | yes |
| camel-ibm-watson-discovery | ibm-watson-discovery | yes |
| camel-ibm-watson-language | ibm-watson-language | yes |
| camel-ibm-watson-speech-to-text | ibm-watson-speech-to-text | yes |
| camel-ibm-watson-text-to-speech | ibm-watson-text-to-speech | yes |
| camel-ibm-watsonx-ai | ibm-watsonx-ai | yes |
| camel-ibm-watsonx-data | ibm-watsonx-data | yes |
| camel-iggy | iggy | yes |
| camel-ignite | ignite-cache, ignite-compute, ignite-events, ignite-idgen, ignite-messaging, ignite-queue, ignite-set | yes |
| camel-infinispan | infinispan | yes |
| camel-infinispan-embedded | infinispan-embedded | yes |
| camel-influxdb | influxdb | yes |
| camel-influxdb2 | influxdb2 | yes |
| camel-jcache | jcache | yes |
| camel-jcr | jcr | yes |
| camel-jdbc | jdbc | yes |
| camel-jetty | jetty | yes |
| camel-jgroups | jgroups | yes |
| camel-jgroups-raft | jgroups-raft | yes |
| camel-jira | jira | yes |
| camel-jms | jms | yes |
| camel-jmx | jmx | yes |
| camel-jolt | jolt | yes |
| camel-jooq | jooq | yes |
| camel-jpa | jpa | yes |
| camel-jsch | scp | yes |
| camel-jslt | jslt | yes |
| camel-json-validator | json-validator | yes |
| camel-jsonata | jsonata | yes |
| camel-jt400 | jt400 | yes |
| camel-jte | jte | yes |
| camel-kafka | kafka | yes |
| camel-kafka-share | kafka-share | yes |
| camel-kamelet | kamelet | yes |
| camel-keycloak | keycloak | yes |
| camel-knative | knative | yes |
| camel-kserve | kserve | yes |
| camel-kubernetes | kubernetes-config-maps, kubernetes-cronjob, kubernetes-custom-resources, kubernetes-deployments, kubernetes-events, kubernetes-hpa, kubernetes-job, kubernetes-namespaces, kubernetes-nodes, kubernetes-persistent-volumes, kubernetes-persistent-volumes-claims, kubernetes-pods, kubernetes-replication-controllers, kubernetes-resources-quota, kubernetes-secrets, kubernetes-service-accounts, kubernetes-services, openshift-build-configs, openshift-builds, openshift-deploymentconfigs | yes |
| camel-kudu | kudu | yes |
| camel-langchain4j-agent | langchain4j-agent | yes |
| camel-langchain4j-chat | langchain4j-chat | yes |
| camel-langchain4j-embeddings | langchain4j-embeddings | yes |
| camel-langchain4j-embeddingstore | langchain4j-embeddingstore | yes |
| camel-langchain4j-ingest | langchain4j-ingest | yes |
| camel-langchain4j-web-search | langchain4j-web-search | yes |
| camel-language | language | yes |
| camel-ldap | ldap | yes |
| camel-ldif | ldif | yes |
| camel-log | log | yes |
| camel-lucene | lucene | yes |
| camel-lumberjack | lumberjack | yes |
| camel-mail | imap, imaps, pop3, pop3s, smtp, smtps | yes |
| camel-mapstruct | mapstruct | yes |
| camel-master | master | yes |
| camel-metrics | metrics | yes |
| camel-micrometer | micrometer | yes |
| camel-milo | milo-browse, milo-client, milo-server | yes |
| camel-milvus | milvus | yes |
| camel-mina | mina | yes |
| camel-mina-sftp | mina-sftp | yes |
| camel-minio | minio (deprecated) | yes |
| camel-mllp | mllp | yes |
| camel-mock | mock | yes |
| camel-mongodb | mongodb | yes |
| camel-mongodb-gridfs | mongodb-gridfs | yes |
| camel-mtconnect | mtconnect | yes |
| camel-mustache | mustache | yes |
| camel-mvel | mvel | yes |
| camel-mybatis | mybatis, mybatis-bean | yes |
| camel-nats | nats | yes |
| camel-neo4j | neo4j | yes |
| camel-netty | netty | yes |
| camel-netty-http | netty-http | yes |
| camel-oaipmh | oaipmh | yes |
| camel-odata | odata | yes |
| camel-olingo2 | olingo2 (deprecated) | yes |
| camel-olingo4 | olingo4 (deprecated) | yes |
| camel-once | once | yes |
| camel-opa | opa | yes |
| camel-openai | llm, openai | yes |
| camel-openfeature | openfeature | yes |
| camel-openfga | openfga | yes |
| camel-opensearch | opensearch | yes |
| camel-openstack | openstack-cinder, openstack-glance, openstack-keystone, openstack-neutron, openstack-nova, openstack-swift | yes |
| camel-opentelemetry-metrics | opentelemetry-metrics | yes |
| camel-optaplanner | optaplanner | yes |
| camel-paho | paho (deprecated) | yes |
| camel-paho-mqtt5 | paho-mqtt5 | yes |
| camel-pdf | pdf | yes |
| camel-pg-replication-slot | pg-replication-slot | yes |
| camel-pgevent | pgevent | yes |
| camel-pgvector | pgvector | yes |
| camel-pinecone | pinecone | yes |
| camel-platform-http | platform-http | yes |
| camel-plc4x | plc4x | yes |
| camel-pqc | pqc | yes |
| camel-printer | lpr | yes |
| camel-pubnub | pubnub | yes |
| camel-pulsar | pulsar | yes |
| camel-qdrant | qdrant | yes |
| camel-quartz | quartz | yes |
| camel-quickfix | quickfix | yes |
| camel-reactive-streams | reactive-streams | yes |
| camel-ref | ref | yes |
| camel-rest | rest, rest-api | yes |
| camel-rest-openapi | rest-openapi | yes |
| camel-rest-postman | rest-postman | yes |
| camel-robotframework | robotframework | yes |
| camel-rocketmq | rocketmq | yes |
| camel-rss | rss | yes |
| camel-saga | saga | yes |
| camel-salesforce | salesforce | yes |
| camel-sap-netweaver | sap-netweaver | yes |
| camel-saxon | xquery | yes |
| camel-scheduler | scheduler | yes |
| camel-schematron | schematron | yes |
| camel-seda | seda | yes |
| camel-servicenow | servicenow | yes |
| camel-servlet | servlet | yes |
| camel-shell | shell | yes |
| camel-sjms | sjms | yes |
| camel-sjms2 | sjms2 | yes |
| camel-slack | slack | yes |
| camel-smb | smb | yes |
| camel-smooks | smooks | yes |
| camel-smpp | smpp, smpps | yes |
| camel-snmp | snmp | yes |
| camel-solr | solr | yes |
| camel-spiffe | spiffe | yes |
| camel-splunk-hec | splunk-hec | yes |
| camel-spring | spring-event | yes |
| camel-spring-ai-chat | spring-ai-chat | yes |
| camel-spring-ai-embeddings | spring-ai-embeddings | yes |
| camel-spring-ai-image | spring-ai-image | yes |
| camel-spring-ai-vector-store | spring-ai-vector-store | yes |
| camel-spring-batch | spring-batch | yes |
| camel-spring-jdbc | spring-jdbc | yes |
| camel-spring-ldap | spring-ldap | yes |
| camel-spring-rabbitmq | spring-rabbitmq | yes |
| camel-spring-redis | spring-redis | yes |
| camel-spring-ws | spring-ws | yes |
| camel-sql | sql, sql-stored | yes |
| camel-ssh | ssh | yes |
| camel-state-store | state-store | yes |
| camel-stax | stax | yes |
| camel-stitch | stitch | yes |
| camel-stream | stream | yes |
| camel-stringtemplate | string-template | yes |
| camel-stripe | stripe | yes |
| camel-stub | stub | yes |
| camel-tahu | tahu-edge, tahu-host | yes |
| camel-telegram | telegram | yes |
| camel-tensorflow-serving | tensorflow-serving | yes |
| camel-test-citrus | citrus | yes |
| camel-thrift | thrift | yes |
| camel-thymeleaf | thymeleaf | yes |
| camel-tika | tika | yes |
| camel-timer | timer | yes |
| camel-twilio | twilio | yes |
| camel-twitter | twitter-directmessage, twitter-search, twitter-timeline | yes |
| camel-typesafe-ai | typesafe-ai | yes |
| camel-undertow | undertow | yes |
| camel-validator | validator | yes |
| camel-velocity | velocity | yes |
| camel-vertx | vertx | yes |
| camel-vertx-http | vertx-http | yes |
| camel-vertx-mqtt | vertx-mqtt | yes |
| camel-vertx-websocket | vertx-websocket | yes |
| camel-wasm | wasm | yes |
| camel-weather | weather | yes |
| camel-weaviate | weaviate | yes |
| camel-web3j | web3j | yes |
| camel-webhook | webhook | yes |
| camel-whatsapp | whatsapp | yes |
| camel-wordpress | wordpress | yes |
| camel-workday | workday | yes |
| camel-xchange | xchange | yes |
| camel-xj | xj | yes |
| camel-xmlsecurity | xmlsecurity-sign, xmlsecurity-verify | yes |
| camel-xmpp | xmpp | yes |
| camel-xslt | xslt | yes |
| camel-xslt-saxon | xslt-saxon | yes |
| camel-zendesk | zendesk | yes |
| camel-zookeeper | zookeeper | yes |
| camel-zookeeper-master | zookeeper-master | yes |
