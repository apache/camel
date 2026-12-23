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
package org.apache.camel.component.kafka.integration;

import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.kafka.KafkaConsumer;
import org.apache.camel.component.kafka.MockConsumerInterceptor;
import org.apache.camel.component.kafka.TaskHealthState;
import org.apache.camel.component.kafka.integration.common.KafkaAdminUtil;
import org.apache.camel.component.kafka.integration.common.KafkaTestUtil;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.apache.camel.test.infra.core.annotations.RouteFixture;
import org.apache.camel.test.infra.kafka.services.ContainerLocalAuthKafkaService;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.common.config.SaslConfigs;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * A KafkaContainer that supports JAAS+SASL based authentication
 */
@DisabledIfSystemProperty(named = "kafka.instance.type", matches = "remote|local-(strimzi|confluent|redpanda)-container",
                          disabledReason = "Starts its own Apache Kafka container with a SASL_PLAINTEXT listener")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class KafkaConsumerAuthInvalidWithReconnectIT {
    public static final String TOPIC = "test-auth-invalid-with-reconnect";

    private static final Logger LOG = LoggerFactory.getLogger(KafkaConsumerAuthInvalidWithReconnectIT.class);

    // the restarted broker must be reachable at the same address as the first one, so both bind this host port
    @RegisterExtension
    private static final AvailablePortFinder.Port KAFKA_HOST_PORT = AvailablePortFinder.find();

    private static ContainerLocalAuthKafkaService service = new ContainerLocalAuthKafkaService(
            new ContainerLocalAuthKafkaService.StaticKafkaContainer("/kafka-jaas-invalid.config", KAFKA_HOST_PORT.getPort()));

    @RegisterExtension
    private static final CamelContextExtension contextExtension = new DefaultCamelContextExtension();

    private KafkaProducer<String, String> producer;

    @BeforeAll
    public static void beforeClass() {
        service.initialize();
        KafkaTestUtil.setServiceProperties(service);
    }

    @AfterAll
    public static void afterClass() {
        service.shutdown();
    }

    protected static String getBootstrapServers() {
        return service.getBootstrapServers();
    }

    @BeforeEach
    public void before() {

        Properties props = KafkaTestUtil.getDefaultProperties(service);
        props.put(SaslConfigs.SASL_JAAS_CONFIG,
                ContainerLocalAuthKafkaService.generateSimpleSaslJaasConfig("camel", "camel-secret"));
        props.put("security.protocol", "SASL_PLAINTEXT");
        props.put(SaslConfigs.SASL_MECHANISM, "PLAIN");

        try {
            producer = new KafkaProducer<>(props);
        } catch (Exception e) {
            fail(e.getMessage());
        }

        MockConsumerInterceptor.recordsCaptured.clear();
    }

    @AfterEach
    public void after() {
        if (producer != null) {
            producer.close();
        }
    }

    @RouteFixture
    public void createRouteBuilder(CamelContext context) throws Exception {
        context.addRoutes(createRouteBuilder());
    }

    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {

            @Override
            public void configure() {
                final String simpleSaslJaasConfig
                        = ContainerLocalAuthKafkaService.generateSimpleSaslJaasConfig("camel", "camel-secret");

                fromF("kafka:%s?brokers=%s"
                      + "&groupId=%s&autoOffsetReset=earliest&keyDeserializer=org.apache.kafka.common.serialization.StringDeserializer"
                      + "&valueDeserializer=org.apache.kafka.common.serialization.StringDeserializer"
                      + "&autoCommitIntervalMs=1000&pollTimeoutMs=1000&autoCommitEnable=true&pollOnError=RECONNECT"
                      + "&saslMechanism=PLAIN&securityProtocol=SASL_PLAINTEXT&saslJaasConfig=%s", TOPIC,
                        service.getBootstrapServers(),
                        "KafkaConsumerAuthInvalidWithReconnectIT", simpleSaslJaasConfig)
                        .process(
                                exchange -> LOG.trace("Captured on the processor: {}", exchange.getMessage().getBody()))
                        .routeId("full-it").to(KafkaTestUtil.MOCK_DLQ);
            }
        };
    }

    @Test
    @Order(1)
    void testIsDisconnected() {
        try (AdminClient adminClient = KafkaAdminUtil.createAuthAdminClient(service)) {
            KafkaAdminUtil.assertGroupDoesNotExist("KafkaConsumerAuthInvalidWithReconnectIT", adminClient);
        }
    }

    @Test
    @Order(2)
    void testDoesNotReconnectAfterAuthenticationError() {
        // an authentication error is not recoverable: the consumer stops instead of reconnecting (CAMEL-19285)
        Awaitility.await().atMost(30, TimeUnit.SECONDS).untilAsserted(this::assertConsumerIsNotRecoverable);

        // Shutdown the instance with the auth config that wouldn't allow it to login
        service.shutdown();

        // Create a new one with the matching login credentials
        service = new ContainerLocalAuthKafkaService(
                new ContainerLocalAuthKafkaService.StaticKafkaContainer("/kafka-jaas.config", KAFKA_HOST_PORT.getPort()));

        service.initialize();

        // the consumer does not connect to the new instance, although it would accept the credentials
        try (AdminClient adminClient = KafkaAdminUtil.createAuthAdminClient(service)) {
            Awaitility.await().during(5, TimeUnit.SECONDS).atMost(30, TimeUnit.SECONDS).untilAsserted(
                    () -> KafkaAdminUtil.assertGroupDoesNotExist("KafkaConsumerAuthInvalidWithReconnectIT", adminClient));
        }
        assertConsumerIsNotRecoverable();
    }

    private void assertConsumerIsNotRecoverable() {
        KafkaConsumer consumer = (KafkaConsumer) contextExtension.getContext().getRoute("full-it").getConsumer();
        List<TaskHealthState> states = consumer.healthStates();
        assertFalse(states.isEmpty(), "The consumer should have a task");
        for (TaskHealthState state : states) {
            assertFalse(state.isReady(), "The consumer should not be ready");
            assertFalse(state.isRecoverable(), "The consumer should not be recoverable");
        }
    }
}
