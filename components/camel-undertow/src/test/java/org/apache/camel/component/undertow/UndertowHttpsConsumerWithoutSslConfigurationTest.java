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
package org.apache.camel.component.undertow;

import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An https or wss endpoint that registers on the Undertow server needs an SSL configuration, and the endpoints of one
 * server must all use TLS, or none.
 */
public class UndertowHttpsConsumerWithoutSslConfigurationTest extends BaseUndertowTest {

    @Test
    public void httpsConsumerWithoutSslConfigurationFailsToStart() {
        assertFailsToStart("undertow:https://localhost:{{port}}/hello", "sslContextParameters");
    }

    @Test
    public void wssConsumerWithoutSslConfigurationFailsToStart() {
        assertFailsToStart("undertow:wss://localhost:{{port}}/chat", "sslContextParameters");
    }

    @Test
    public void wssProducerWithoutSslConfigurationFailsToStart() {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:chat").to("undertow:wss://localhost:{{port}}/chat?sendToAll=true");
            }
        }));
        assertMessageContains(e, "sslContextParameters");
    }

    @Test
    public void restHttpsWithoutSslConfigurationFailsToStart() {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().component("undertow").scheme("https").host("localhost").port(getPort());
                rest("/api").get("/hello").to("direct:hello");
                from("direct:hello").setBody(constant("Hello"));
            }
        }));
        assertMessageContains(e, "sslContextParameters");
    }

    @Test
    public void httpsConsumerWithGlobalSslConfigurationStarts() throws Exception {
        context.setSSLContextParameters(serverSslContextParameters());
        context.getComponent("undertow", UndertowComponent.class).setUseGlobalSslContextParameters(true);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("undertow:https://localhost:{{port}}/hello").routeId("hello").setBody(constant("Hello"));
            }
        });

        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("hello"));
        // the producer gets the same global SSL configuration, whose trust store has the certificate of the server
        assertEquals("Hello", template.requestBody("undertow:https://localhost:{{port}}/hello", null, String.class));
    }

    @Test
    public void plainConsumerOnPortOfHttpsServerFailsToStart() throws Exception {
        context.getRegistry().bind("serverSsl", serverSslContextParameters());
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("undertow:https://localhost:{{port}}/hello?sslContextParameters=#serverSsl").routeId("hello")
                        .setBody(constant("Hello"));
            }
        });
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("hello"));

        assertFailsToStart("undertow:http://localhost:{{port}}/bye", "already runs with https");
    }

    private void assertFailsToStart(String uri, String expectedMessage) {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri).setBody(constant("Hello"));
            }
        }));
        assertMessageContains(e, expectedMessage);
    }

    private static void assertMessageContains(Exception e, String expectedMessage) {
        IllegalArgumentException cause = ObjectHelper.getException(IllegalArgumentException.class, e);
        assertNotNull(cause, "Expected an IllegalArgumentException, but got: " + e);
        assertTrue(cause.getMessage().contains(expectedMessage), "Unexpected message: " + cause.getMessage());
    }

    private static SSLContextParameters serverSslContextParameters() {
        KeyStoreParameters ksp = new KeyStoreParameters();
        ksp.setResource("ssl/keystore.jks");
        ksp.setPassword("password");

        KeyManagersParameters kmp = new KeyManagersParameters();
        kmp.setKeyPassword("password");
        kmp.setKeyStore(ksp);

        TrustManagersParameters tmp = new TrustManagersParameters();
        tmp.setKeyStore(ksp);

        SSLContextParameters sslContextParameters = new SSLContextParameters();
        sslContextParameters.setKeyManagers(kmp);
        sslContextParameters.setTrustManagers(tmp);
        return sslContextParameters;
    }
}
