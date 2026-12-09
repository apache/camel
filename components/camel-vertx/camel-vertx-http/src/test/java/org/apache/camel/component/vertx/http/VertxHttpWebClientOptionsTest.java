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
package org.apache.camel.component.vertx.http;

import java.util.List;

import io.vertx.ext.web.client.WebClientOptions;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.CipherSuitesParameters;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.SecureSocketProtocolsParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The webClientOptions of the component, or a webClientOptions bean used by several endpoints, are not changed by the
 * sslContextParameters of one endpoint.
 */
public class VertxHttpWebClientOptionsTest {

    private final WebClientOptions defaults = new WebClientOptions();
    private CamelContext context;
    private VertxHttpComponent component;
    private WebClientOptions sharedOptions;

    @BeforeEach
    public void setUp() {
        context = new DefaultCamelContext();
        context.getRegistry().bind("clientSSLParameters", clientSslContextParameters());
        sharedOptions = new WebClientOptions();
        component = new VertxHttpComponent();
        context.addComponent("vertx-http", component);
        context.start();
    }

    @AfterEach
    public void tearDown() throws Exception {
        context.close();
    }

    @Test
    public void testSharedWebClientOptionsNotChangedByEndpointSsl() {
        component.setWebClientOptions(sharedOptions);

        VertxHttpEndpoint ssl = context.getEndpoint(
                "vertx-http:https://localhost:8443/ssl?sslContextParameters=#clientSSLParameters", VertxHttpEndpoint.class);
        VertxHttpEndpoint plain = context.getEndpoint("vertx-http:https://localhost:8443/plain", VertxHttpEndpoint.class);
        assertTrue(ssl.isStarted());
        assertTrue(plain.isStarted());

        // the options of the component are shared by all its endpoints, so the endpoint applies its TLS on a copy
        assertUnchanged(sharedOptions);
    }

    @Test
    public void testWebClientOptionsBeanNotChangedByEndpointSsl() {
        context.getRegistry().bind("sharedOptions", sharedOptions);

        VertxHttpEndpoint ssl = context.getEndpoint(
                "vertx-http:https://localhost:8443/ssl?webClientOptions=#sharedOptions&sslContextParameters=#clientSSLParameters",
                VertxHttpEndpoint.class);
        VertxHttpEndpoint plain = context.getEndpoint(
                "vertx-http:https://localhost:8443/plain?webClientOptions=#sharedOptions", VertxHttpEndpoint.class);
        assertTrue(ssl.isStarted());
        assertTrue(plain.isStarted());

        assertUnchanged(sharedOptions);
    }

    private void assertUnchanged(WebClientOptions options) {
        assertFalse(options.isSsl(), "the shared webClientOptions must not be changed");
        assertNull(options.getKeyCertOptions());
        assertNull(options.getTrustOptions());
        assertEquals(defaults.getEnabledCipherSuites(), options.getEnabledCipherSuites());
        assertEquals(defaults.getEnabledSecureTransportProtocols(), options.getEnabledSecureTransportProtocols());
    }

    private static SSLContextParameters clientSslContextParameters() {
        KeyStoreParameters keystore = new KeyStoreParameters();
        keystore.setResource("server.jks");
        keystore.setPassword("security");
        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setKeyPassword("security");
        keyManagers.setKeyStore(keystore);

        KeyStoreParameters truststore = new KeyStoreParameters();
        truststore.setResource("client.jks");
        truststore.setPassword("storepass");
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(truststore);

        CipherSuitesParameters cipherSuites = new CipherSuitesParameters();
        cipherSuites.setCipherSuite(List.of("TLS_AES_128_GCM_SHA256"));
        SecureSocketProtocolsParameters protocols = new SecureSocketProtocolsParameters();
        protocols.setSecureSocketProtocol(List.of("TLSv1.3"));

        SSLContextParameters parameters = new SSLContextParameters();
        parameters.setKeyManagers(keyManagers);
        parameters.setTrustManagers(trustManagers);
        parameters.setCipherSuites(cipherSuites);
        parameters.setSecureSocketProtocols(protocols);
        return parameters;
    }
}
