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
package org.apache.camel.component.kafka;

import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;

import org.apache.camel.support.jsse.JsseParametersHelper;
import org.apache.camel.support.jsse.NamedGroupsParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.SignatureSchemesParameters;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.common.config.SslConfigs;
import org.apache.kafka.common.network.ConnectionMode;
import org.apache.kafka.common.security.ssl.SslFactory;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KafkaClientConfigurationSslTest {

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private final Logger logger = (Logger) LogManager.getLogger(KafkaClientConfiguration.class);
    private final String thread = Thread.currentThread().getName();
    private final AbstractAppender appender
            = new AbstractAppender("KafkaClientConfigurationSslTest", null, null, true, Property.EMPTY_ARRAY) {
                @Override
                public void append(LogEvent event) {
                    if (event.getLevel().isMoreSpecificThan(Level.WARN) && thread.equals(event.getThreadName())) {
                        warnings.add(event.getMessage().getFormattedMessage());
                    }
                }
            };

    @BeforeEach
    void captureWarnings() {
        await().atMost(30, TimeUnit.SECONDS).until(logger.getContext()::isStarted);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void stopCapture() {
        logger.removeAppender(appender);
        appender.stop();
    }

    @Test
    void sslAdditionalPropertiesAreIgnoredAndWarnOnlyOnce() {
        TestConfiguration configuration = new TestConfiguration();
        configuration.setSslContextParameters(new SSLContextParameters());
        configuration.getAdditionalProperties().put("ssl.protocol", "TLSv1.1");
        configuration.getAdditionalProperties().put("ssl.keystore.location", "/override/keystore.p12");
        configuration.getAdditionalProperties().put("client.rack", "rack-a");

        Properties first = configuration.createProperties();
        configuration.createProperties();

        assertFalse(first.containsKey(SslConfigs.SSL_PROTOCOL_CONFIG));
        assertFalse(first.containsKey(SslConfigs.SSL_KEYSTORE_LOCATION_CONFIG));
        assertEquals("rack-a", first.get("client.rack"));
        assertEquals(1, warnings.size(), "one warning per endpoint configuration: " + warnings);
        assertTrue(warnings.get(0).contains("ssl.keystore.location, ssl.protocol"), warnings.get(0));
    }

    @Test
    void camelSslEngineFactoryAppliesNamedGroupsAndSignatureSchemes() throws Exception {
        SSLContextParameters parameters = new SSLContextParameters();
        parameters.setSecureSocketProtocol("TLS");

        NamedGroupsParameters namedGroups = new NamedGroupsParameters();
        namedGroups.setNamedGroup(List.of("secp384r1"));
        parameters.setNamedGroups(namedGroups);

        SignatureSchemesParameters signatureSchemes = new SignatureSchemesParameters();
        signatureSchemes.setSignatureScheme(List.of("ecdsa_secp384r1_sha384"));
        parameters.setSignatureSchemes(signatureSchemes);

        TestConfiguration configuration = new TestConfiguration();
        configuration.setSslContextParameters(parameters);

        Properties props = configuration.createProperties();
        configuration.configureSslEngineFactory(props, null);

        assertEquals(CamelSslEngineFactory.class, props.get(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
        assertTrue(props.get(CamelSslEngineFactory.SSL_CONTEXT_CONFIG) instanceof SSLContext);
        assertEquals("https", props.get(SslConfigs.SSL_ENDPOINT_IDENTIFICATION_ALGORITHM_CONFIG));
        assertFalse(props.containsKey(SslConfigs.SSL_PROTOCOL_CONFIG));
        assertFalse(props.containsKey(SslConfigs.SSL_CIPHER_SUITES_CONFIG));
        assertFalse(props.containsKey(SslConfigs.SSL_ENABLED_PROTOCOLS_CONFIG));

        CamelSslEngineFactory factory = new CamelSslEngineFactory();
        factory.configure(Map.of(CamelSslEngineFactory.SSL_CONTEXT_CONFIG,
                props.get(CamelSslEngineFactory.SSL_CONTEXT_CONFIG)));
        SSLEngine engine = factory.createClientSslEngine("localhost", 9093, "https");

        assertTrue(engine.getUseClientMode());
        assertEquals("https", engine.getSSLParameters().getEndpointIdentificationAlgorithm());
        assertTrue(sslParameterValues(engine, "getNamedGroups").contains("secp384r1"));
        assertTrue(sslParameterValues(engine, "getSignatureSchemes").contains("ecdsa_secp384r1_sha384"));

        // The expensive SSLContext is cached for the endpoint configuration, but not shared by its copy.
        Properties secondProps = configuration.createProperties();
        configuration.configureSslEngineFactory(secondProps, null);
        assertSame(props.get(CamelSslEngineFactory.SSL_CONTEXT_CONFIG),
                secondProps.get(CamelSslEngineFactory.SSL_CONTEXT_CONFIG));

        TestConfiguration copy = configuration.copy();
        Properties copyProps = copy.createProperties();
        copy.configureSslEngineFactory(copyProps, null);
        assertNotSame(props.get(CamelSslEngineFactory.SSL_CONTEXT_CONFIG),
                copyProps.get(CamelSslEngineFactory.SSL_CONTEXT_CONFIG));

        factory.close();
    }

    @Test
    void kafkaSslFactoryHonorsAutomaticPqcNamedGroupPreference() throws Exception {
        SSLContextParameters parameters = new SSLContextParameters();
        parameters.setSecureSocketProtocol("TLS");

        // A null result means this JDK has no PQC hybrid group to promote, or already leads with one.
        List<String> preferredGroups = JsseParametersHelper.postQuantumNamedGroups(parameters);
        org.junit.jupiter.api.Assumptions.assumeTrue(preferredGroups != null,
                "This JDK does not need Camel's automatic PQC named-group reordering");

        TestConfiguration configuration = new TestConfiguration();
        configuration.setSslContextParameters(parameters);
        Properties props = configuration.createProperties();
        configuration.configureSslEngineFactory(props, null);

        // Exercise Kafka's own SslFactory, not only CamelSslEngineFactory directly. Kafka requires
        // a mutable String-keyed map because its production config map also records config values.
        Map<String, Object> kafkaProperties = new java.util.HashMap<>();
        props.forEach((key, value) -> kafkaProperties.put((String) key, value));

        try (SslFactory kafkaSslFactory = new SslFactory(ConnectionMode.CLIENT)) {
            kafkaSslFactory.configure(kafkaProperties);
            assertTrue(kafkaSslFactory.sslEngineFactory() instanceof CamelSslEngineFactory);

            SSLEngine engine = kafkaSslFactory.createSslEngine("localhost", 9093);
            assertTrue(engine.getUseClientMode());
            assertEquals("https", engine.getSSLParameters().getEndpointIdentificationAlgorithm());
            assertEquals(preferredGroups, sslParameterValues(engine, "getNamedGroups"));
        }
    }

    @Test
    void sslContextParametersTakePrecedenceOverKafkaSslOptions() {
        SSLContextParameters parameters = new SSLContextParameters();
        TestConfiguration configuration = new TestConfiguration();
        configuration.setSslContextParameters(parameters);
        configuration.setSslKeystoreLocation("/legacy/keystore.p12");
        configuration.setSslKeystorePassword("legacy-key-password");
        configuration.setSslTruststoreLocation("/legacy/truststore.p12");
        configuration.setSslTruststorePassword("legacy-trust-password");
        configuration.setSslProtocol("TLSv1.2");
        configuration.setSslEndpointAlgorithm("none");
        configuration.getAdditionalProperties().put("ssl.protocol", "TLSv1.1");
        configuration.getAdditionalProperties().put("ssl.keystore.location", "/override/keystore.p12");
        configuration.getAdditionalProperties().put("ssl.engine.factory.class", "org.example.CustomFactory");
        configuration.getAdditionalProperties().put(CamelSslEngineFactory.SSL_CONTEXT_CONFIG, "not-an-SSLContext");
        configuration.getAdditionalProperties().put("client.rack", "rack-a");

        Properties props = configuration.createProperties();
        configuration.configureSslEngineFactory(props, null);

        assertEquals(CamelSslEngineFactory.class, props.get(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
        assertEquals("", props.get(SslConfigs.SSL_ENDPOINT_IDENTIFICATION_ALGORITHM_CONFIG));
        assertEquals("rack-a", props.get("client.rack"));
        assertFalse(props.containsKey(SslConfigs.SSL_PROTOCOL_CONFIG));
        assertFalse(props.containsKey(SslConfigs.SSL_KEYSTORE_LOCATION_CONFIG));
        assertFalse(props.containsKey(SslConfigs.SSL_KEYSTORE_PASSWORD_CONFIG));
        assertFalse(props.containsKey(SslConfigs.SSL_TRUSTSTORE_LOCATION_CONFIG));
        assertFalse(props.containsKey(SslConfigs.SSL_TRUSTSTORE_PASSWORD_CONFIG));
        assertTrue(props.get(CamelSslEngineFactory.SSL_CONTEXT_CONFIG) instanceof SSLContext);
    }

    @Test
    void additionalPropertiesCanStillDisableSslProtocol() {
        TestConfiguration configuration = new TestConfiguration();
        configuration.setSslContextParameters(new SSLContextParameters());
        configuration.getAdditionalProperties().put(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "PLAINTEXT");

        Properties props = configuration.createProperties();
        configuration.configureSslEngineFactory(props, null);

        assertEquals("PLAINTEXT", props.get(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG));
        assertFalse(props.containsKey(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
        assertFalse(props.containsKey(SslConfigs.SSL_ENDPOINT_IDENTIFICATION_ALGORITHM_CONFIG));
        assertFalse(props.containsKey(CamelSslEngineFactory.SSL_CONTEXT_CONFIG));
    }

    @Test
    void kafkaSslOptionsRemainUnchangedWithoutSslContextParameters() {
        TestConfiguration configuration = new TestConfiguration();
        configuration.setSecurityProtocol("SSL");
        configuration.setSslProtocol("TLSv1.2");
        configuration.setSslTruststoreLocation("/truststore.p12");

        Properties props = configuration.createProperties();
        configuration.configureSslEngineFactory(props, null);

        assertFalse(props.containsKey(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
        assertEquals("TLSv1.2", props.get(SslConfigs.SSL_PROTOCOL_CONFIG));
        assertEquals("/truststore.p12", props.get(SslConfigs.SSL_TRUSTSTORE_LOCATION_CONFIG));
    }

    private static List<String> sslParameterValues(SSLEngine engine, String methodName) throws Exception {
        // These JSSE accessors are not present on every supported JDK. Camel applies the settings through the
        // corresponding provider API when it is available; skip the assertion when the JDK has no accessor.
        java.lang.reflect.Method method;
        try {
            method = javax.net.ssl.SSLParameters.class.getMethod(methodName);
        } catch (NoSuchMethodException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, methodName + " is not available on this JDK");
            return List.of();
        }
        String[] values = (String[]) method.invoke(engine.getSSLParameters());
        return values == null ? List.of() : List.of(values);
    }

    private static final class TestConfiguration extends KafkaClientConfiguration {

        Properties createProperties() {
            Properties props = new Properties();
            applySecurityProperties(props);
            applyAdditionalProperties(props);
            return props;
        }

        @Override
        protected TestConfiguration copy() {
            return (TestConfiguration) super.copy();
        }
    }
}
