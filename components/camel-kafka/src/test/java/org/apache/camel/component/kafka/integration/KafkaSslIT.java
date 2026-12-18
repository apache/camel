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
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.apache.camel.test.infra.core.annotations.RouteFixture;
import org.apache.camel.test.infra.kafka.services.ContainerLocalSslKafkaService;
import org.apache.kafka.common.errors.SslAuthenticationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the Camel Kafka producer and consumer with a broker that uses the SSL security protocol and requires the
 * clients to authenticate with a certificate (mutual TLS).
 */
@DisabledIfSystemProperty(named = "kafka.instance.type", matches = "remote|local-(strimzi|confluent|redpanda)-container",
                          disabledReason = "Starts its own Apache Kafka container with an SSL listener")
public class KafkaSslIT {
    private static final String TOPIC_SSL_OPTIONS = "test-ssl-options";
    private static final String TOPIC_SSL_CONTEXT_PARAMETERS = "test-ssl-context-parameters";
    private static final String TOPIC_NO_CLIENT_CERTIFICATE = "test-ssl-no-client-certificate";

    @Order(1)
    @RegisterExtension
    public static ContainerLocalSslKafkaService service = ContainerLocalSslKafkaService.ssl();

    @Order(2)
    @RegisterExtension
    public static CamelContextExtension contextExtension = new DefaultCamelContextExtension();

    @RouteFixture
    public void createRouteBuilder(CamelContext context) throws Exception {
        context.getRegistry().bind("kafkaSslContext", createSslContextParameters());
        context.addRoutes(createRouteBuilder());
    }

    private static SSLContextParameters createSslContextParameters() {
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setResource("file:" + service.getClientKeystoreLocation());
        keyStore.setType(ContainerLocalSslKafkaService.STORE_TYPE);
        keyStore.setPassword(ContainerLocalSslKafkaService.STORE_PASSWORD);
        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setKeyStore(keyStore);
        keyManagers.setKeyPassword(ContainerLocalSslKafkaService.STORE_PASSWORD);

        KeyStoreParameters trustStore = new KeyStoreParameters();
        trustStore.setResource("file:" + service.getClientTruststoreLocation());
        trustStore.setType(ContainerLocalSslKafkaService.STORE_TYPE);
        trustStore.setPassword(ContainerLocalSslKafkaService.STORE_PASSWORD);
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(trustStore);

        SSLContextParameters sslContextParameters = new SSLContextParameters();
        sslContextParameters.setKeyManagers(keyManagers);
        sslContextParameters.setTrustManagers(trustManagers);
        return sslContextParameters;
    }

    private static String sslOptions() {
        return "securityProtocol=SSL"
               + "&sslTruststoreLocation=RAW(" + service.getClientTruststoreLocation() + ")"
               + "&sslTruststorePassword=RAW(" + ContainerLocalSslKafkaService.STORE_PASSWORD + ")"
               + "&sslTruststoreType=" + ContainerLocalSslKafkaService.STORE_TYPE
               + "&sslKeystoreLocation=RAW(" + service.getClientKeystoreLocation() + ")"
               + "&sslKeystorePassword=RAW(" + ContainerLocalSslKafkaService.STORE_PASSWORD + ")"
               + "&sslKeystoreType=" + ContainerLocalSslKafkaService.STORE_TYPE
               + "&sslKeyPassword=RAW(" + ContainerLocalSslKafkaService.STORE_PASSWORD + ")";
    }

    private static RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                final String brokers = service.getBootstrapServers();

                // the Kafka SSL options of the endpoint
                fromF("kafka:%s?brokers=%s&groupId=KafkaSslIT-options&autoOffsetReset=earliest&%s",
                        TOPIC_SSL_OPTIONS, brokers, sslOptions())
                        .routeId("consume-ssl-options")
                        .to("mock:ssl-options");

                from("direct:ssl-options")
                        .toF("kafka:%s?brokers=%s&%s", TOPIC_SSL_OPTIONS, brokers, sslOptions());

                // the Camel SSLContextParameters, which select the SSL security protocol on their own
                fromF("kafka:%s?brokers=%s&groupId=KafkaSslIT-context&autoOffsetReset=earliest"
                      + "&sslContextParameters=#kafkaSslContext",
                        TOPIC_SSL_CONTEXT_PARAMETERS, brokers)
                        .routeId("consume-ssl-context-parameters")
                        .to("mock:ssl-context-parameters");

                from("direct:ssl-context-parameters")
                        .toF("kafka:%s?brokers=%s&sslContextParameters=#kafkaSslContext",
                                TOPIC_SSL_CONTEXT_PARAMETERS, brokers);

                // trusts the broker but has no certificate of its own: the broker must refuse it
                from("direct:no-client-certificate")
                        .toF("kafka:%s?brokers=%s&maxBlockMs=20000&securityProtocol=SSL"
                             + "&sslTruststoreLocation=RAW(%s)&sslTruststorePassword=RAW(%s)&sslTruststoreType=%s",
                                TOPIC_NO_CLIENT_CERTIFICATE, brokers, service.getClientTruststoreLocation(),
                                ContainerLocalSslKafkaService.STORE_PASSWORD, ContainerLocalSslKafkaService.STORE_TYPE);
            }
        };
    }

    @DisplayName("The Camel producer and consumer connect to an SSL listener with the Kafka SSL options")
    @Timeout(90)
    @Test
    public void sendAndReceiveWithSslOptions() throws InterruptedException {
        sendAndReceive("direct:ssl-options", "mock:ssl-options");
    }

    @DisplayName("The Camel producer and consumer connect to an SSL listener with sslContextParameters")
    @Timeout(90)
    @Test
    public void sendAndReceiveWithSslContextParameters() throws InterruptedException {
        sendAndReceive("direct:ssl-context-parameters", "mock:ssl-context-parameters");
    }

    @DisplayName("The broker refuses a client without a certificate")
    @Timeout(90)
    @Test
    public void clientWithoutCertificateIsRefused() {
        Exchange exchange = contextExtension.getProducerTemplate().send("direct:no-client-certificate",
                e -> e.getMessage().setBody("refused"));

        assertNotNull(exchange.getException(), "The broker should refuse a client without a certificate");
        assertTrue(hasCause(exchange.getException(), SslAuthenticationException.class),
                () -> "Expected an SslAuthenticationException, got: " + exchange.getException());
    }

    private static void sendAndReceive(String producerUri, String mockUri) throws InterruptedException {
        MockEndpoint mock = contextExtension.getMockEndpoint(mockUri);
        mock.expectedBodiesReceivedInAnyOrder("message-0", "message-1", "message-2", "message-3", "message-4");

        for (int i = 0; i < 5; i++) {
            contextExtension.getProducerTemplate().sendBody(producerUri, "message-" + i);
        }

        MockEndpoint.assertIsSatisfied(30, TimeUnit.SECONDS, mock);
    }

    static boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
    }
}
