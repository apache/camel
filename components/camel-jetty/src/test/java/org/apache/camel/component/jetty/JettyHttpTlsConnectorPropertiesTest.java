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
package org.apache.camel.component.jetty;

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.SslConnectionFactory;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sslSocketConnectorProperties of the component apply to every TLS connector that the component creates, also the
 * one of an http endpoint with sslContextParameters.
 */
public class JettyHttpTlsConnectorPropertiesTest extends BaseJettyTest {

    @BindToRegistry("serverSsl")
    public SSLContextParameters serverSsl() {
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setResource("jsse/localhost.p12");
        keyStore.setPassword("changeit");
        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setKeyPassword("changeit");
        keyManagers.setKeyStore(keyStore);
        SSLContextParameters answer = new SSLContextParameters();
        answer.setKeyManagers(keyManagers);
        return answer;
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        Map<String, Object> properties = new HashMap<>();
        properties.put("needClientAuth", true);
        context.getComponent("jetty", JettyHttpComponent.class).setSslSocketConnectorProperties(properties);
        return context;
    }

    @Test
    public void sslSocketConnectorPropertiesApplyToTlsConnectorOfHttpEndpoint() {
        JettyHttpEndpoint endpoint = (JettyHttpEndpoint) context.getRoute("tls").getEndpoint();
        ServerConnector connector = context.getComponent("jetty", JettyHttpComponent.class).findServerConnector(endpoint);
        assertNotNull(connector);

        SslConnectionFactory sslConnectionFactory = connector.getConnectionFactory(SslConnectionFactory.class);
        assertNotNull(sslConnectionFactory, "the connector of the http endpoint with sslContextParameters uses TLS");
        SslContextFactory.Server sslContextFactory = sslConnectionFactory.getSslContextFactory();
        assertTrue(sslContextFactory.getNeedClientAuth(), "needClientAuth of sslSocketConnectorProperties is applied");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("jetty:http://localhost:{{port}}/tls?sslContextParameters=#serverSsl").routeId("tls")
                        .setBody(constant("tls"));
            }
        };
    }
}
