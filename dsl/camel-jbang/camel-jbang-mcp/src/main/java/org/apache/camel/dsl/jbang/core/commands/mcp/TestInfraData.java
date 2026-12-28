/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Camel test infrastructure reference data for {@link TestInfraResources} (MCP Resources).
 * <p>
 * Contains the registry of test-infra services (most of them Testcontainers-based) that map component schemes to their
 * corresponding service classes, factory classes, and Maven artifact IDs.
 */
@ApplicationScoped
public class TestInfraData {

    private static final String INFRA = "org.apache.camel.test.infra.";

    private static final Map<String, TestInfraInfo> TEST_INFRA_MAP;

    static {
        Map<String, TestInfraInfo> map = new LinkedHashMap<>();

        put(map, service("kafka", "KafkaService"),
                "kafka", "kafka-share");
        put(map, service("artemis", "ArtemisService", "createVMService"),
                "jms", "sjms", "sjms2");
        // the ActiveMQ client speaks OpenWire, which the embedded Artemis broker has no protocol module for
        put(map, new TestInfraInfo(
                "camel-test-infra-artemis", INFRA + "messaging.services.MessagingService",
                INFRA + "messaging.services.MessagingServiceFactory",
                "MessagingServiceFactory.builder()\n"
                                                                      + "        .addLocalMapping(() -> new MessagingServiceFactory.MessagingLocalContainerService<ArtemisContainer>(\n"
                                                                      + "                new ArtemisContainer(), c -> ((ArtemisContainer) c).defaultEndpoint()))\n"
                                                                      + "        .build()",
                List.of(INFRA + "artemis.services.ArtemisContainer")),
                "activemq", "activemq6");
        put(map, service("artemis", "ArtemisService", "createAMQPService"),
                "amqp");
        put(map, service("mosquitto", "MosquittoService"),
                "paho", "paho-mqtt5", "vertx-mqtt");
        put(map, service("hivemq", "HiveMQService"),
                "hivemq");
        put(map, service("mongodb", "MongoDBService"),
                "mongodb", "mongodb-gridfs");
        put(map, service("postgres", "PostgresService"),
                "sql", "sql-stored", "jdbc", "jpa");
        put(map, service("postgres", "PostgresService", "PostgresVectorServiceFactory", "createService"),
                "pgvector");
        put(map, service("cassandra", "CassandraService"),
                "cql");
        put(map, service("elasticsearch", "ElasticSearchService"),
                "elasticsearch", "elasticsearch-rest-client");
        put(map, service("opensearch", "OpenSearchService"),
                "opensearch");
        put(map, service("redis", "RedisService"),
                "spring-redis");
        put(map, service("rabbitmq", "RabbitMQService"),
                "spring-rabbitmq");
        put(map, service("ftp", "FtpService", "createEmbeddedService"),
                "ftp");
        put(map, new TestInfraInfo(
                "camel-test-infra-ftp", INFRA + "ftp.services.FtpService",
                null,
                "new SftpEmbeddedService()", List.of(INFRA + "ftp.services.embedded.SftpEmbeddedService")),
                "sftp", "mina-sftp");
        put(map, new TestInfraInfo(
                "camel-test-infra-ftp", INFRA + "ftp.services.FtpService",
                INFRA + "ftp.services.FtpServiceFactory",
                "FtpServiceFactory.createSecureEmbeddedService(\n"
                                                          + "        new EmbeddedConfiguration.SecurityConfiguration(false, \"TLSv1.3\", false))",
                List.of(INFRA + "ftp.services.embedded.EmbeddedConfiguration")),
                "ftps");
        put(map, service("smb", "SmbService"),
                "smb");
        put(map, service("consul", "ConsulService"),
                "consul");
        put(map, service("nats", "NatsService"),
                "nats");
        put(map, service("pulsar", "PulsarService"),
                "pulsar");
        put(map, service("rocketmq", "RocketMQService"),
                "rocketmq");
        put(map, service("iggy", "IggyService"),
                "iggy");
        put(map, service("xmpp", "XmppService"),
                "xmpp");
        put(map, service("couchdb", "CouchDbService"),
                "couchdb");
        put(map, service("couchbase", "CouchbaseService"),
                "couchbase");
        put(map, service("arangodb", "ArangoDBService"),
                "arangodb");
        put(map, service("clickhouse", "ClickHouseService"),
                "clickhouse");
        put(map, service("duckdb", "DuckDbService"),
                "duckdb");
        put(map, service("neo4j", "Neo4jService"),
                "neo4j");
        put(map, service("infinispan", "InfinispanService"),
                "infinispan");
        put(map, service("hazelcast", "HazelcastService"),
                "hazelcast-instance", "hazelcast-list", "hazelcast-map", "hazelcast-multimap", "hazelcast-pncounter",
                "hazelcast-queue", "hazelcast-replicatedmap", "hazelcast-ringbuffer", "hazelcast-seda", "hazelcast-set",
                "hazelcast-topic");
        put(map, service("ignite", "IgniteService"),
                "ignite-cache", "ignite-compute", "ignite-events", "ignite-idgen", "ignite-messaging", "ignite-queue",
                "ignite-set");
        put(map, service("zookeeper", "ZooKeeperService"),
                "zookeeper", "zookeeper-master");
        put(map, service("minio", "MinioService"),
                "minio");
        put(map, service("solr", "SolrService"),
                "solr");
        put(map, service("openldap", "OpenldapService"),
                "ldif");
        put(map, service("keycloak", "KeycloakService"),
                "keycloak");
        put(map, service("openfga", "OpenFgaService"),
                "openfga");
        put(map, service("opa", "OpaService"),
                "opa");
        put(map, service("spiffe", "SpiffeService"),
                "spiffe");
        put(map, service("hashicorp-vault", "HashicorpVaultService", "HashicorpServiceFactory", "createService"),
                "hashicorp-vault");
        put(map, service("cyberark-vault", "CyberArkVaultService"),
                "cyberark-vault");
        put(map, service("apicurio-registry", "ApicurioRegistryService"),
                "apicurio-registry");
        put(map, service("fhir", "FhirService"),
                "fhir");
        put(map, service("docling", "DoclingService"),
                "docling");
        put(map, service("chatscript", "ChatScriptService"),
                "chatscript");
        put(map, service("triton", "TritonService"),
                "kserve");
        put(map, service("tensorflow-serving", "TensorFlowServingService"),
                "tensorflow-serving");
        put(map, service("milvus", "MilvusService"),
                "milvus");
        put(map, service("pinecone", "PineconeService"),
                "pinecone");
        put(map, service("qdrant", "QdrantService"),
                "qdrant", "langchain4j-embeddingstore", "langchain4j-ingest", "spring-ai-vector-store");
        put(map, service("weaviate", "WeaviateService"),
                "weaviate");
        put(map, service("ollama", "OllamaService"),
                "openai", "llm", "langchain4j-chat", "langchain4j-agent", "spring-ai-chat", "spring-ai-embeddings");
        put(map, aws("createS3Service"),
                "aws2-s3");
        put(map, aws("createSQSService"),
                "aws2-sqs");
        put(map, aws("createSNSService"),
                "aws2-sns");
        put(map, aws("createKinesisService"),
                "aws2-kinesis");
        put(map, aws("createDynamodbService"),
                "aws2-ddb", "aws2-ddbstream");
        put(map, aws("createCloudWatchService"),
                "aws2-cw");
        put(map, aws("createEC2Service"),
                "aws2-ec2");
        put(map, aws("createEventBridgeService"),
                "aws2-eventbridge");
        put(map, aws("createIAMService"),
                "aws2-iam");
        put(map, aws("createKMSService"),
                "aws2-kms");
        put(map, aws("createLambdaService"),
                "aws2-lambda");
        put(map, aws("createSTSService"),
                "aws2-sts");
        put(map, aws("createTranscribeService"),
                "aws2-transcribe");
        put(map, aws("createConfigService"),
                "aws-config");
        put(map, aws("createSSMService"),
                "aws-parameter-store");
        put(map, aws("createSecretsManagerService"),
                "aws-secrets-manager");
        put(map, service("azure-cosmosdb", "AzureCosmosDbService"),
                "azure-cosmosdb");
        put(map, service("azure-eventgrid", "AzureEventGridService"),
                "azure-eventgrid");
        put(map, service("azure-eventhubs", "AzureEventHubsService"),
                "azure-eventhubs");
        put(map, service("azure-functions", "AzureFunctionsService"),
                "azure-functions");
        put(map, service("azure-key-vault", "AzureKeyVaultService"),
                "azure-key-vault");
        put(map, service("azure-servicebus", "AzureServiceBusService"),
                "azure-servicebus");
        put(map, azureStorage("blob", "AzureStorageBlobServiceFactory"),
                "azure-storage-blob");
        put(map, azureStorage("datalake", "AzureStorageDataLakeServiceFactory"),
                "azure-storage-datalake");
        put(map, azureStorage("queue", "AzureStorageQueueServiceFactory"),
                "azure-storage-queue");
        put(map, service("google-bigquery", "GoogleBigQueryService"),
                "google-bigquery", "google-bigquery-sql");
        put(map, service("google-firestore", "GoogleFirestoreService"),
                "google-firestore");
        put(map, service("google-pubsub", "GooglePubSubService"),
                "google-pubsub");
        put(map, service("google-secret-manager", "GoogleSecretManagerService"),
                "google-secret-manager");
        put(map, service("google-storage", "GoogleStorageService"),
                "google-storage");

        TEST_INFRA_MAP = Collections.unmodifiableMap(map);
    }

    /** A service created by the createService method of its own factory. */
    private static TestInfraInfo service(String module, String serviceClass) {
        return service(module, serviceClass, "createService");
    }

    /** A service created by another no-argument method of its own factory. */
    private static TestInfraInfo service(String module, String serviceClass, String method) {
        return service(module, serviceClass, serviceClass + "Factory", method);
    }

    /** A service created by a no-argument method of a factory in the same package. */
    private static TestInfraInfo service(String module, String serviceClass, String factoryClass, String method) {
        String prefix = INFRA + module.replace('-', '.') + ".services.";
        return new TestInfraInfo(
                "camel-test-infra-" + module, prefix + serviceClass, prefix + factoryClass,
                factoryClass + "." + method + "()", List.of());
    }

    /** The AWS services share one factory, and their type is in the common module. */
    private static TestInfraInfo aws(String method) {
        return new TestInfraInfo(
                "camel-test-infra-aws-v2", INFRA + "aws.common.services.AWSService",
                INFRA + "aws2.services.AWSServiceFactory", "AWSServiceFactory." + method + "()", List.of());
    }

    /** The Azure storage services have their own factory, and their type is in the common module. */
    private static TestInfraInfo azureStorage(String name, String factoryClass) {
        return new TestInfraInfo(
                "camel-test-infra-azure-storage-" + name, INFRA + "azure.common.services.AzureService",
                INFRA + "azure.storage." + name + ".services." + factoryClass, factoryClass + ".createService()",
                List.of());
    }

    private static void put(Map<String, TestInfraInfo> map, TestInfraInfo info, String... schemes) {
        for (String scheme : schemes) {
            map.put(scheme, info);
        }
    }

    /**
     * Get the full scheme-to-service mapping. Multiple schemes may map to the same service (e.g., jms, sjms and sjms2
     * all map to ArtemisService).
     */
    public Map<String, TestInfraInfo> getTestInfraMap() {
        return TEST_INFRA_MAP;
    }

    /**
     * Get test infrastructure info for a specific component scheme.
     *
     * @return the infra info, or null if no test-infra service is available for the scheme
     */
    public TestInfraInfo getTestInfra(String scheme) {
        return TEST_INFRA_MAP.get(scheme);
    }

    /**
     * Get all unique test-infra services (deduplicated, since multiple schemes can map to the same service).
     */
    public List<TestInfraInfo> getUniqueServices() {
        return new ArrayList<>(new LinkedHashSet<>(TEST_INFRA_MAP.values()));
    }

    /**
     * Get all component schemes that have test-infra services available.
     */
    public List<String> getSupportedSchemes() {
        return List.copyOf(TEST_INFRA_MAP.keySet());
    }

    /**
     * Holds test-infra service information for a Camel component: one way to create a service. An artifact can have
     * several.
     *
     * @param artifactId   the Maven artifact
     * @param serviceType  the fully qualified type to declare the service as
     * @param factoryType  the fully qualified factory, or null when the service has a public constructor instead
     * @param creation     the Java expression that creates the service
     * @param extraImports the types the expression needs besides the service and its factory
     */
    public record TestInfraInfo(
            String artifactId,
            String serviceType,
            String factoryType,
            String creation,
            List<String> extraImports) {

        public String serviceClass() {
            return simpleName(serviceType);
        }

        public String factoryClass() {
            return factoryType == null ? null : simpleName(factoryType);
        }

        /** The package of the factory, or of the service without one. The service can be in another: see imports. */
        public String packageName() {
            String type = factoryType == null ? serviceType : factoryType;
            return type.substring(0, type.lastIndexOf('.'));
        }

        /** The test-infra types to import for the usage snippet. */
        public List<String> imports() {
            List<String> answer = new ArrayList<>();
            answer.add(serviceType);
            if (factoryType != null) {
                answer.add(factoryType);
            }
            answer.addAll(extraImports);
            return answer;
        }

        private static String simpleName(String type) {
            return type.substring(type.lastIndexOf('.') + 1);
        }
    }
}
