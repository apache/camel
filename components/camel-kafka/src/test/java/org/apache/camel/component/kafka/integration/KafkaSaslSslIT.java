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

import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.apache.camel.test.infra.core.annotations.RouteFixture;
import org.apache.camel.test.infra.kafka.services.ContainerLocalAuthKafkaService;
import org.apache.camel.test.infra.kafka.services.ContainerLocalSslKafkaService;
import org.apache.kafka.common.errors.SaslAuthenticationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the Camel Kafka producer and consumer with a broker that uses the SASL_SSL security protocol (SASL/PLAIN over
 * TLS).
 */
@DisabledIfSystemProperty(named = "kafka.instance.type", matches = "remote|local-(strimzi|confluent|redpanda)-container",
                          disabledReason = "Starts its own Apache Kafka container with a SASL_SSL listener")
public class KafkaSaslSslIT {
    private static final String TOPIC_JAAS_CONFIG = "test-sasl-ssl-jaas-config";
    private static final String TOPIC_SASL_AUTH_TYPE = "test-sasl-ssl-auth-type";
    private static final String TOPIC_INVALID_CREDENTIALS = "test-sasl-ssl-invalid-credentials";

    @Order(1)
    @RegisterExtension
    public static ContainerLocalSslKafkaService service = ContainerLocalSslKafkaService.saslSsl("/kafka-jaas.config");

    @Order(2)
    @RegisterExtension
    public static CamelContextExtension contextExtension = new DefaultCamelContextExtension();

    @RouteFixture
    public void createRouteBuilder(CamelContext context) throws Exception {
        context.addRoutes(createRouteBuilder());
    }

    private static String truststoreOptions() {
        return "sslTruststoreLocation=RAW(" + service.getClientTruststoreLocation() + ")"
               + "&sslTruststorePassword=RAW(" + ContainerLocalSslKafkaService.STORE_PASSWORD + ")"
               + "&sslTruststoreType=" + ContainerLocalSslKafkaService.STORE_TYPE;
    }

    private static String jaasConfigOptions(String username, String password) {
        return "securityProtocol=SASL_SSL&saslMechanism=PLAIN&saslJaasConfig=RAW("
               + ContainerLocalAuthKafkaService.generateSimpleSaslJaasConfig(username, password) + ")&"
               + truststoreOptions();
    }

    private static String saslAuthTypeOptions() {
        // saslAuthType selects the SASL_SSL security protocol by default
        return "saslAuthType=PLAIN&saslUsername=camel&saslPassword=RAW(camel-secret)&" + truststoreOptions();
    }

    private static RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                final String brokers = service.getBootstrapServers();

                fromF("kafka:%s?brokers=%s&groupId=KafkaSaslSslIT-jaas&autoOffsetReset=earliest&%s",
                        TOPIC_JAAS_CONFIG, brokers, jaasConfigOptions("camel", "camel-secret"))
                        .routeId("consume-sasl-ssl-jaas-config")
                        .to("mock:jaas-config");

                from("direct:jaas-config")
                        .toF("kafka:%s?brokers=%s&%s", TOPIC_JAAS_CONFIG, brokers,
                                jaasConfigOptions("camel", "camel-secret"));

                fromF("kafka:%s?brokers=%s&groupId=KafkaSaslSslIT-auth-type&autoOffsetReset=earliest&%s",
                        TOPIC_SASL_AUTH_TYPE, brokers, saslAuthTypeOptions())
                        .routeId("consume-sasl-ssl-auth-type")
                        .to("mock:sasl-auth-type");

                from("direct:sasl-auth-type")
                        .toF("kafka:%s?brokers=%s&%s", TOPIC_SASL_AUTH_TYPE, brokers, saslAuthTypeOptions());

                from("direct:invalid-credentials")
                        .toF("kafka:%s?brokers=%s&maxBlockMs=20000&%s", TOPIC_INVALID_CREDENTIALS, brokers,
                                jaasConfigOptions("camel", "wrong-secret"));
            }
        };
    }

    @DisplayName("The Camel producer and consumer connect to a SASL_SSL listener with saslJaasConfig")
    @Timeout(90)
    @Test
    public void sendAndReceiveWithJaasConfig() throws InterruptedException {
        sendAndReceive("direct:jaas-config", "mock:jaas-config");
    }

    @DisplayName("The Camel producer and consumer connect to a SASL_SSL listener with saslAuthType")
    @Timeout(90)
    @Test
    public void sendAndReceiveWithSaslAuthType() throws InterruptedException {
        sendAndReceive("direct:sasl-auth-type", "mock:sasl-auth-type");
    }

    @DisplayName("The broker refuses a client with invalid credentials")
    @Timeout(90)
    @Test
    public void clientWithInvalidCredentialsIsRefused() {
        Exchange exchange = contextExtension.getProducerTemplate().send("direct:invalid-credentials",
                e -> e.getMessage().setBody("refused"));

        assertNotNull(exchange.getException(), "The broker should refuse a client with invalid credentials");
        assertTrue(KafkaSslIT.hasCause(exchange.getException(), SaslAuthenticationException.class),
                () -> "Expected a SaslAuthenticationException, got: " + exchange.getException());
    }

    private static void sendAndReceive(String producerUri, String mockUri) throws InterruptedException {
        MockEndpoint mock = contextExtension.getMockEndpoint(mockUri);
        mock.expectedBodiesReceivedInAnyOrder("message-0", "message-1", "message-2", "message-3", "message-4");

        for (int i = 0; i < 5; i++) {
            contextExtension.getProducerTemplate().sendBody(producerUri, "message-" + i);
        }

        MockEndpoint.assertIsSatisfied(30, TimeUnit.SECONDS, mock);
    }
}
