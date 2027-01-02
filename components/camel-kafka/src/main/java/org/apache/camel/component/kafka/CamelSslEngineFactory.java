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

import java.security.KeyStore;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;

import org.apache.kafka.common.config.SslConfigs;
import org.apache.kafka.common.security.auth.SslEngineFactory;

/**
 * Creates the TLS engines of a Kafka client from the SSLContext of the sslContextParameters. It is used when these have
 * key or trust settings that the ssl properties of Kafka cannot hold, such as a TrustManager object.
 */
public class CamelSslEngineFactory implements SslEngineFactory {

    /** The internal Kafka property that passes the SSLContext to this factory. */
    static final String SSL_CONTEXT_CONFIG = "camel.ssl.context";

    private volatile SSLContext sslContext;
    private List<?> enabledProtocols;
    private List<?> cipherSuites;

    @Override
    public void configure(Map<String, ?> configs) {
        if (!(configs.get(SSL_CONTEXT_CONFIG) instanceof SSLContext context)) {
            throw new IllegalArgumentException("The Kafka SSL engine factory requires an SSLContext in " + SSL_CONTEXT_CONFIG);
        }
        sslContext = context;
        enabledProtocols = configs.get(SslConfigs.SSL_ENABLED_PROTOCOLS_CONFIG) instanceof List<?> list ? list : List.of();
        cipherSuites = configs.get(SslConfigs.SSL_CIPHER_SUITES_CONFIG) instanceof List<?> list ? list : List.of();
    }

    @Override
    public SSLEngine createClientSslEngine(String peerHost, int peerPort, String endpointIdentification) {
        SSLEngine engine = createEngine(peerHost, peerPort);
        engine.setUseClientMode(true);

        SSLParameters parameters = engine.getSSLParameters();
        parameters.setEndpointIdentificationAlgorithm(endpointIdentification);
        engine.setSSLParameters(parameters);
        return engine;
    }

    @Override
    public SSLEngine createServerSslEngine(String peerHost, int peerPort) {
        SSLEngine engine = createEngine(peerHost, peerPort);
        engine.setUseClientMode(false);
        return engine;
    }

    private SSLEngine createEngine(String peerHost, int peerPort) {
        SSLContext context = sslContext;
        if (context == null) {
            throw new IllegalStateException("The Kafka SSL engine factory has not been configured");
        }
        SSLEngine engine = context.createSSLEngine(peerHost, peerPort);
        if (!enabledProtocols.isEmpty()) {
            // only narrow the protocols, as the SSLContext may have fewer than the default of Kafka
            String[] protocols = Arrays.stream(engine.getEnabledProtocols()).filter(enabledProtocols::contains)
                    .toArray(String[]::new);
            if (protocols.length == 0) {
                throw new IllegalArgumentException(
                        "The SSLContext of sslContextParameters enables none of the protocols " + enabledProtocols
                                                   + ", only " + Arrays.toString(engine.getEnabledProtocols()));
            }
            engine.setEnabledProtocols(protocols);
        }
        if (!cipherSuites.isEmpty()) {
            engine.setEnabledCipherSuites(cipherSuites.stream().map(String::valueOf).toArray(String[]::new));
        }
        return engine;
    }

    @Override
    public boolean shouldBeRebuilt(Map<String, Object> nextConfigs) {
        return false;
    }

    @Override
    public Set<String> reconfigurableConfigs() {
        return Set.of();
    }

    @Override
    public KeyStore keystore() {
        // the SSLContext holds the key material
        return null;
    }

    @Override
    public KeyStore truststore() {
        // the SSLContext holds the trust material
        return null;
    }

    @Override
    public void close() {
        sslContext = null;
    }
}
