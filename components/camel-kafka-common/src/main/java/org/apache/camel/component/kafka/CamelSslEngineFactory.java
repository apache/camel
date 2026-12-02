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
import java.util.Map;
import java.util.Set;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;

import org.apache.kafka.common.security.auth.SslEngineFactory;

/**
 * Creates Kafka TLS engines with the SSL context configured by Camel.
 * <p>
 * The context is created with
 * {@link org.apache.camel.support.jsse.SSLContextParameters#createSSLContext(org.apache.camel.CamelContext)}. Its
 * decorated {@link SSLContext} applies the configured engine options, including named groups and signature schemes,
 * whenever an engine is created.
 *
 * @since 4.25
 */
public class CamelSslEngineFactory implements SslEngineFactory {

    /** The internal Kafka property used to pass the Camel-created SSL context to this factory. */
    public static final String SSL_CONTEXT_CONFIG = "camel.ssl.context";

    private volatile SSLContext sslContext;

    @Override
    public void configure(Map<String, ?> configs) {
        Object configuredContext = configs.get(SSL_CONTEXT_CONFIG);
        if (!(configuredContext instanceof SSLContext context)) {
            throw new IllegalArgumentException(
                    "The Kafka SSL engine factory requires a Camel SSLContext in "
                                               + SSL_CONTEXT_CONFIG);
        }
        sslContext = context;
    }

    @Override
    public SSLEngine createClientSslEngine(String peerHost, int peerPort, String endpointIdentification) {
        SSLEngine engine = getSslContext().createSSLEngine(peerHost, peerPort);
        engine.setUseClientMode(true);

        SSLParameters parameters = engine.getSSLParameters();
        parameters.setEndpointIdentificationAlgorithm(endpointIdentification);
        engine.setSSLParameters(parameters);
        return engine;
    }

    @Override
    public SSLEngine createServerSslEngine(String peerHost, int peerPort) {
        SSLEngine engine = getSslContext().createSSLEngine(peerHost, peerPort);
        engine.setUseClientMode(false);
        return engine;
    }

    @Override
    public boolean shouldBeRebuilt(Map<String, Object> nextConfigs) {
        // Each Kafka client receives a new factory and SSLContext; this factory is not rebuilt during reconfiguration.
        return false;
    }

    @Override
    public Set<String> reconfigurableConfigs() {
        return Set.of();
    }

    @Override
    public KeyStore keystore() {
        // The key material is held by the Camel SSLContext, not exposed as a Kafka KeyStore.
        return null;
    }

    @Override
    public KeyStore truststore() {
        // The trust material is held by the Camel SSLContext, not exposed as a Kafka KeyStore.
        return null;
    }

    @Override
    public void close() {
        // Release the reference when Kafka closes its SSL factory.
        sslContext = null;
    }

    private SSLContext getSslContext() {
        SSLContext answer = sslContext;
        if (answer == null) {
            throw new IllegalStateException("The Camel SSL engine factory has not been configured");
        }
        return answer;
    }
}
