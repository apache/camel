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

import java.io.InputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult.HandshakeStatus;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.SecureSocketProtocolsParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.common.config.SslConfigs;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class KafkaSslContextParametersTest {

    private static SSLContextParameters sslContextParameters() {
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setResource("file:/global/trust.p12");
        keyStore.setType("PKCS12");
        keyStore.setPassword("global-password");
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(keyStore);
        SSLContextParameters scp = new SSLContextParameters();
        scp.setTrustManagers(trustManagers);
        return scp;
    }

    @Test
    public void testSslContextParametersUseSsl() {
        KafkaConfiguration kcfg = new KafkaConfiguration();
        kcfg.setSslContextParameters(sslContextParameters());

        for (Properties props : new Properties[] { kcfg.createProducerProperties(), kcfg.createConsumerProperties() }) {
            assertEquals("SSL", props.getProperty(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG));
            assertEquals("/global/trust.p12", props.getProperty(SslConfigs.SSL_TRUSTSTORE_LOCATION_CONFIG));
            // the type from the sslContextParameters is not replaced by the default of the endpoint option
            assertEquals("PKCS12", props.getProperty(SslConfigs.SSL_TRUSTSTORE_TYPE_CONFIG));
        }
    }

    @Test
    public void testEndpointOptionsAppliedAfterSslContextParameters() {
        KafkaConfiguration kcfg = new KafkaConfiguration();
        kcfg.setSslContextParameters(sslContextParameters());
        kcfg.setSslTruststoreLocation("/strict/endpoint-trust.p12");
        kcfg.setSslTruststorePassword("endpoint-password");

        for (Properties props : new Properties[] { kcfg.createProducerProperties(), kcfg.createConsumerProperties() }) {
            assertEquals("/strict/endpoint-trust.p12", props.getProperty(SslConfigs.SSL_TRUSTSTORE_LOCATION_CONFIG));
            assertEquals("endpoint-password", props.getProperty(SslConfigs.SSL_TRUSTSTORE_PASSWORD_CONFIG));
            assertEquals("https", props.getProperty(SslConfigs.SSL_ENDPOINT_IDENTIFICATION_ALGORITHM_CONFIG));
        }
    }

    @Test
    public void testExplicitSecurityProtocolKept() {
        KafkaConfiguration kcfg = new KafkaConfiguration();
        kcfg.setSslContextParameters(sslContextParameters());
        kcfg.setSecurityProtocol("SASL_SSL");

        assertEquals("SASL_SSL", kcfg.createProducerProperties().getProperty(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG));
    }

    @Test
    public void testTrustManagerObjectIsApplied() throws Exception {
        // the JVM does not trust the certificate of the broker, so the TrustManager decides
        RecordingTrustManager accepting = new RecordingTrustManager(true);
        handshake(trustManager(accepting), "localhost");
        assertNotNull(accepting.checked.get());

        RecordingTrustManager refusing = new RecordingTrustManager(false);
        assertThrows(SSLHandshakeException.class, () -> handshake(trustManager(refusing), "localhost"));
        assertNotNull(refusing.checked.get());
    }

    @Test
    public void testKeyStoreObjectIsAppliedAsTrustStore() throws Exception {
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setKeyStore(load("ssl/client.jks", "storepass"));

        handshake(trustStore(keyStore), "localhost");
        // the certificate of the broker is for localhost
        assertThrows(SSLHandshakeException.class, () -> handshake(trustStore(keyStore), "127.0.0.1"));
    }

    @Test
    public void testKeyStoreBeanIsAppliedAsTrustStore() throws Exception {
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setResource("ref:myTrustStore");

        handshake(trustStore(keyStore), "localhost");
    }

    @Test
    public void testSslContextOfSubclassIsApplied() throws Exception {
        RecordingTrustManager refusing = new RecordingTrustManager(false);
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, new TrustManager[] { refusing }, null);
        SSLContextParameters scp = new SSLContextParameters() {
            @Override
            public SSLContext createSSLContext(CamelContext camelContext) {
                return sslContext;
            }
        };

        assertThrows(SSLHandshakeException.class, () -> handshake(scp, "localhost"));
        assertNotNull(refusing.checked.get());
    }

    @Test
    public void testKeyStoreObjectIsAppliedAsKeyStore() throws Exception {
        KeyStoreParameters ksp = new KeyStoreParameters();
        ksp.setKeyStore(load("ssl/server.jks", "security"));
        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setKeyStore(ksp);
        keyManagers.setKeyPassword("security");
        SSLContextParameters scp = new SSLContextParameters();
        scp.setKeyManagers(keyManagers);

        for (Properties props : clientProperties(configuration(scp))) {
            assertEquals(CamelSslEngineFactory.class, props.get(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
        }
    }

    @Test
    public void testEndpointsCreateTheirClientsWithTheSslContext() throws Exception {
        BlockingQueue<Properties> producers = new LinkedBlockingQueue<>();
        BlockingQueue<Properties> consumers = new LinkedBlockingQueue<>();
        KafkaComponent kafka = new KafkaComponent();
        kafka.setKafkaClientFactory(new DefaultKafkaClientFactory() {
            @Override
            public Producer getProducer(Properties kafkaProps) {
                producers.add(kafkaProps);
                return new MockProducer<>();
            }

            @Override
            public Consumer getConsumer(Properties kafkaProps) {
                consumers.add(kafkaProps);
                return new MockConsumer<>(OffsetResetStrategy.EARLIEST);
            }
        });
        try (CamelContext context = new DefaultCamelContext()) {
            context.addComponent("kafka", kafka);
            context.getRegistry().bind("ssl", trustManager(new RecordingTrustManager(true)));
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("kafka:in?brokers=localhost:9093&sslContextParameters=#ssl")
                            .to("kafka:out?brokers=localhost:9093&sslContextParameters=#ssl");
                }
            });
            context.start();

            for (BlockingQueue<Properties> clients : List.of(producers, consumers)) {
                Properties props = clients.poll(30, TimeUnit.SECONDS);
                assertNotNull(props);
                assertEquals(CamelSslEngineFactory.class, props.get(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
                assertNotNull(props.get(CamelSslEngineFactory.SSL_CONTEXT_CONFIG));
            }
        }
    }

    @Test
    public void testKeyStoreResourceStillUsesSslProperties() throws Exception {
        for (Properties props : clientProperties(configuration(sslContextParameters()))) {
            assertFalse(props.containsKey(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
            assertFalse(props.containsKey(CamelSslEngineFactory.SSL_CONTEXT_CONFIG));
            assertEquals("/global/trust.p12", props.getProperty(SslConfigs.SSL_TRUSTSTORE_LOCATION_CONFIG));
        }
    }

    @Test
    public void testEndpointTruststoreOverridesTrustManagerObject() throws Exception {
        KafkaConfiguration option = configuration(trustManager(new RecordingTrustManager(true)));
        option.setSslTruststoreLocation("/strict/endpoint-trust.p12");
        KafkaConfiguration additional = configuration(trustManager(new RecordingTrustManager(true)));
        additional.setAdditionalProperties(Map.of(SslConfigs.SSL_TRUSTSTORE_LOCATION_CONFIG, "/strict/endpoint-trust.p12"));

        for (KafkaConfiguration kcfg : List.of(option, additional)) {
            for (Properties props : clientProperties(kcfg)) {
                assertFalse(props.containsKey(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
                assertEquals("/strict/endpoint-trust.p12", props.getProperty(SslConfigs.SSL_TRUSTSTORE_LOCATION_CONFIG));
            }
        }
    }

    @Test
    public void testOwnEngineFactoryIsKept() throws Exception {
        KafkaConfiguration kcfg = configuration(trustManager(new RecordingTrustManager(true)));
        kcfg.setAdditionalProperties(Map.of(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG, "com.foo.MyFactory"));

        for (Properties props : clientProperties(kcfg)) {
            assertEquals("com.foo.MyFactory", props.get(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
        }
    }

    @Test
    public void testTrustManagerObjectWithKeystoreOptionFails() {
        // the key store of the option would get lost
        KafkaConfiguration kcfg = configuration(trustManager(new RecordingTrustManager(true)));
        kcfg.setSslKeystoreLocation("/client.p12");

        Exception e = assertThrows(IllegalArgumentException.class, () -> clientProperties(kcfg));
        assertTrue(e.getMessage().contains("key store"), e.getMessage());
    }

    @Test
    public void testPlaintextInAdditionalPropertiesIsKept() throws Exception {
        KafkaConfiguration kcfg = configuration(trustManager(new RecordingTrustManager(true)));
        kcfg.setAdditionalProperties(Map.of(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "PLAINTEXT"));

        for (Properties props : clientProperties(kcfg)) {
            assertFalse(props.containsKey(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
        }
    }

    @Test
    public void testEngineKeepsEndpointIdentificationAndProtocols() throws Exception {
        SecureSocketProtocolsParameters protocols = new SecureSocketProtocolsParameters();
        protocols.setSecureSocketProtocol(List.of("TLSv1.2"));
        SSLContextParameters scp = trustManager(new RecordingTrustManager(true));
        scp.setSecureSocketProtocols(protocols);

        for (Properties props : clientProperties(configuration(scp))) {
            SSLEngine engine = engine(props, "localhost");
            assertTrue(engine.getUseClientMode());
            assertEquals("https", engine.getSSLParameters().getEndpointIdentificationAlgorithm());
            assertArrayEquals(new String[] { "TLSv1.2" }, engine.getEnabledProtocols());
        }

        KafkaConfiguration kcfg = configuration(trustManager(new RecordingTrustManager(true)));
        kcfg.setSslEnabledProtocols("TLSv1.3");
        kcfg.setSslCipherSuites("TLS_AES_256_GCM_SHA384");
        for (Properties props : clientProperties(kcfg)) {
            SSLEngine engine = engine(props, "localhost");
            assertArrayEquals(new String[] { "TLSv1.3" }, engine.getEnabledProtocols());
            assertArrayEquals(new String[] { "TLS_AES_256_GCM_SHA384" }, engine.getEnabledCipherSuites());
        }
    }

    private static SSLEngine engine(Properties props, String host) {
        assertEquals(CamelSslEngineFactory.class, props.get(SslConfigs.SSL_ENGINE_FACTORY_CLASS_CONFIG));
        try (CamelSslEngineFactory factory = new CamelSslEngineFactory()) {
            factory.configure(Map.of(
                    CamelSslEngineFactory.SSL_CONTEXT_CONFIG, props.get(CamelSslEngineFactory.SSL_CONTEXT_CONFIG),
                    SslConfigs.SSL_ENABLED_PROTOCOLS_CONFIG, list(props, SslConfigs.SSL_ENABLED_PROTOCOLS_CONFIG),
                    SslConfigs.SSL_CIPHER_SUITES_CONFIG, list(props, SslConfigs.SSL_CIPHER_SUITES_CONFIG)));
            return factory.createClientSslEngine(host, 9093,
                    props.getProperty(SslConfigs.SSL_ENDPOINT_IDENTIFICATION_ALGORITHM_CONFIG));
        }
    }

    private static List<String> list(Properties props, String key) {
        String value = props.getProperty(key);
        return value == null ? List.of() : List.of(value.split(","));
    }

    private static KafkaConfiguration configuration(SSLContextParameters scp) {
        KafkaConfiguration answer = new KafkaConfiguration();
        answer.setSslContextParameters(scp);
        return answer;
    }

    private static Properties[] clientProperties(KafkaConfiguration kcfg) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("myTrustStore", load("ssl/client.jks", "storepass"));
            Properties[] answer = { kcfg.createProducerProperties(), kcfg.createConsumerProperties() };
            for (Properties props : answer) {
                kcfg.configureSslEngineFactory(props, context);
            }
            return answer;
        }
    }

    private static SSLContextParameters trustManager(TrustManager trustManager) {
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setTrustManager(trustManager);
        SSLContextParameters answer = new SSLContextParameters();
        answer.setTrustManagers(trustManagers);
        return answer;
    }

    private static SSLContextParameters trustStore(KeyStoreParameters keyStore) {
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(keyStore);
        SSLContextParameters answer = new SSLContextParameters();
        answer.setTrustManagers(trustManagers);
        return answer;
    }

    /**
     * Does a TLS handshake in memory, with the engines that the properties of the producer and the consumer give.
     */
    private static void handshake(SSLContextParameters scp, String host) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(load("ssl/server.jks", "security"), "security".toCharArray());
        SSLContext broker = SSLContext.getInstance("TLS");
        broker.init(kmf.getKeyManagers(), null, null);

        for (Properties props : clientProperties(configuration(scp))) {
            SSLEngine client = engine(props, host);
            SSLEngine server = broker.createSSLEngine();
            server.setUseClientMode(false);
            client.beginHandshake();
            server.beginHandshake();

            ByteBuffer toServer = ByteBuffer.allocate(65536);
            ByteBuffer toClient = ByteBuffer.allocate(65536);
            for (int i = 0; i < 100 && (isHandshaking(client) || isHandshaking(server)); i++) {
                step(client, toClient, toServer);
                step(server, toServer, toClient);
            }
            assertFalse(isHandshaking(client) || isHandshaking(server), "the handshake did not complete");
        }
    }

    private static boolean isHandshaking(SSLEngine engine) {
        return engine.getHandshakeStatus() != HandshakeStatus.NOT_HANDSHAKING;
    }

    private static void step(SSLEngine engine, ByteBuffer in, ByteBuffer out) throws SSLException {
        switch (engine.getHandshakeStatus()) {
            case NEED_TASK -> engine.getDelegatedTask().run();
            case NEED_WRAP -> engine.wrap(ByteBuffer.allocate(0), out);
            case NEED_UNWRAP -> {
                in.flip();
                engine.unwrap(in, ByteBuffer.allocate(65536));
                in.compact();
            }
            default -> {
                // done
            }
        }
    }

    private static KeyStore load(String resource, String password) throws Exception {
        KeyStore answer = KeyStore.getInstance("JKS");
        try (InputStream is = KafkaSslContextParametersTest.class.getClassLoader().getResourceAsStream(resource)) {
            answer.load(is, password.toCharArray());
        }
        return answer;
    }

    private static final class RecordingTrustManager extends X509ExtendedTrustManager {
        private final boolean accept;
        private final AtomicReference<X509Certificate> checked = new AtomicReference<>();

        private RecordingTrustManager(boolean accept) {
            this.accept = accept;
        }

        private void check(X509Certificate[] chain) throws CertificateException {
            checked.set(chain[0]);
            if (!accept) {
                throw new CertificateException("Refused by the test");
            }
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
            check(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
            check(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            check(chain);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
            check(chain);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
            check(chain);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            check(chain);
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
