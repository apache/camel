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
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The options of the endpoint that webClientOptions replaces are reported, the webClientOptions of the component are
 * not changed by the sslContextParameters of one endpoint, and a negative connectTimeout fails with a clear message.
 */
public class VertxHttpWebClientOptionsTest {

    private final LogEventCaptor captor = new LogEventCaptor(VertxHttpEndpoint.class);
    private CamelContext context;
    private VertxHttpComponent component;
    private WebClientOptions sharedOptions;

    @BeforeEach
    public void setUp() {
        captor.attach();
        context = new DefaultCamelContext();
        sharedOptions = new WebClientOptions();
        component = new VertxHttpComponent();
        component.setWebClientOptions(sharedOptions);
        context.addComponent("vertx-http", component);
        context.start();
    }

    @AfterEach
    public void tearDown() throws Exception {
        captor.detach();
        context.close();
    }

    @Test
    public void testIgnoredOptionsAreReported() throws Exception {
        String uri = "vertx-http:http://localhost:8080/ignored?proxyHost=localhost&proxyPort=3128&connectTimeout=5000";
        context.getEndpoint(uri).start();

        List<String> warnings = captor.warnings("/ignored");
        assertEquals(1, warnings.size(), "one warning that names the options that are not used: " + warnings);
        assertTrue(warnings.get(0).contains("proxy options"), warnings.get(0));
        assertTrue(warnings.get(0).contains("connectTimeout"), warnings.get(0));
        assertFalse(warnings.get(0).contains("useCompression"), warnings.get(0));
    }

    @Test
    public void testIgnoredUseCompressionIsReported() throws Exception {
        context.getEndpoint("vertx-http:http://localhost:8080/compression?useCompression=true").start();

        List<String> warnings = captor.warnings("/compression");
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("useCompression"), warnings.get(0));
    }

    @Test
    public void testIgnoredComponentOptionIsReported() throws Exception {
        // the component copies its proxy options into each endpoint, where webClientOptions replaces them
        component.setProxyHost("localhost");

        context.getEndpoint("vertx-http:http://localhost:8080/component-proxy").start();

        List<String> warnings = captor.warnings("/component-proxy");
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("of the endpoint or of the component"), warnings.get(0));
    }

    @Test
    public void testHttpAddressWithSslContextParametersIsReported() throws Exception {
        context.getRegistry().bind("clientSSLParameters", clientSslContextParameters());

        context.getEndpoint("vertx-http:http://localhost:8080/plain-ssl?sslContextParameters=#clientSSLParameters").start();
        context.getEndpoint("vertx-http:https://localhost:8443/tls-ssl?sslContextParameters=#clientSSLParameters").start();

        // the http:// address is called without TLS, which is reported as it is likely a mistake
        List<String> warnings = captor.warnings("/plain-ssl");
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("without TLS"), warnings.get(0));
        assertEquals(List.of(), captor.warnings("/tls-ssl"));
    }

    @Test
    public void testZeroConnectTimeoutStarts() {
        component.setWebClientOptions(null);

        // zero means no timeout, so it must not be rejected with the negative values
        VertxHttpEndpoint endpoint
                = context.getEndpoint("vertx-http:http://localhost:8080/zero?connectTimeout=0", VertxHttpEndpoint.class);
        assertTrue(endpoint.isStarted());
    }

    @Test
    public void testNoWarningWithoutIgnoredOptions() throws Exception {
        context.getEndpoint("vertx-http:http://localhost:8080/plain").start();

        assertEquals(List.of(), captor.warnings("/plain"));
    }

    @Test
    public void testSharedWebClientOptionsNotChangedByEndpointSsl() throws Exception {
        context.getRegistry().bind("clientSSLParameters", clientSslContextParameters());

        context.getEndpoint("vertx-http:https://localhost:8443/ssl?sslContextParameters=#clientSSLParameters").start();

        // the options of the component are shared by all its endpoints, so the endpoint applies its TLS on a copy
        assertFalse(sharedOptions.isSsl(), "the webClientOptions of the component must not be changed");
        assertNull(sharedOptions.getTrustOptions());
    }

    @Test
    public void testNegativeConnectTimeoutFailsAtStart() {
        component.setWebClientOptions(null);

        // the context is started, so the endpoint is started when it is created
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("vertx-http:http://localhost:8080/timeout?connectTimeout=-1"));
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains("connectTimeout must be 0"), cause.getMessage());
    }

    private static SSLContextParameters clientSslContextParameters() {
        KeyStoreParameters truststore = new KeyStoreParameters();
        truststore.setResource("client.jks");
        truststore.setPassword("storepass");
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(truststore);
        SSLContextParameters parameters = new SSLContextParameters();
        parameters.setTrustManagers(trustManagers);
        return parameters;
    }
}
