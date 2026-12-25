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
package org.apache.camel.component.graphql;

import java.io.FileNotFoundException;

import org.apache.camel.CamelContext;
import org.apache.camel.Producer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.hc.core5.http.HttpHost;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The queryFile and proxyHost options are checked when the endpoint and the producer start.
 */
public class GraphqlEndpointStartupTest {

    @Test
    public void missingQueryFileFailsAtStartup() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .to("graphql://http://localhost:8080/graphql?queryFile=doesNotExist.graphql");
                }
            });

            Exception e = assertThrows(Exception.class, context::start);
            assertNotNull(ObjectHelper.getException(FileNotFoundException.class, e), "Expected FileNotFoundException");
            assertTrue(e.getMessage().contains("doesNotExist.graphql"), e.getMessage());
        }
    }

    @Test
    public void queryFileIsReadAtStartup() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            GraphqlEndpoint endpoint = context.getEndpoint(
                    "graphql://http://localhost:8080/graphql?queryFile=booksQuery.graphql", GraphqlEndpoint.class);
            // the endpoint is started when it is added to a started context
            assertTrue(endpoint.isStarted());
            assertTrue(endpoint.getQuery().contains("books"), endpoint.getQuery());
            assertEquals("booksQuery.graphql", endpoint.getQueryFile());
        }
    }

    @Test
    public void proxyHostWithoutPortStarts() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            Producer producer = context.getEndpoint(
                    "graphql://http://localhost:8080/graphql?query={books{id name}}&proxyHost=localhost")
                    .createProducer();
            try {
                ServiceHelper.startService(producer);
                assertTrue(ServiceHelper.isStarted(producer));
            } finally {
                ServiceHelper.stopService(producer);
            }
        }
    }

    @Test
    public void parseProxyHost() {
        HttpHost proxy = GraphqlEndpoint.parseProxyHost("proxy:3128");
        assertEquals("http", proxy.getSchemeName());
        assertEquals("proxy", proxy.getHostName());
        assertEquals(3128, proxy.getPort());

        proxy = GraphqlEndpoint.parseProxyHost("proxy");
        assertEquals("proxy", proxy.getHostName());
        assertEquals(80, proxy.getPort());

        proxy = GraphqlEndpoint.parseProxyHost("[::1]:3128");
        assertEquals("::1", proxy.getHostName());
        assertEquals(3128, proxy.getPort());

        proxy = GraphqlEndpoint.parseProxyHost("[2001:db8::1]");
        assertEquals("2001:db8::1", proxy.getHostName());
        assertEquals(80, proxy.getPort());
    }

    @Test
    public void invalidProxyHostFails() {
        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> GraphqlEndpoint.parseProxyHost("proxy:abc"));
        assertTrue(e.getMessage().contains("proxy:abc"), e.getMessage());

        e = assertThrows(IllegalArgumentException.class, () -> GraphqlEndpoint.parseProxyHost("::1"));
        assertTrue(e.getMessage().contains("::1"), e.getMessage());
    }
}
