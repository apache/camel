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
package org.apache.camel.component.http;

import java.util.Map;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.processor.SendDynamicProcessor;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * toD with a second HTTP component, which has the name partner, sends the path and the query of its uri. The server of
 * this test answers with the request target, as it got it.
 */
public class HttpSendDynamicAwareComponentNameTest extends BaseHttpTest {

    private HttpServer localServer;

    @Override
    public void setupResources() throws Exception {
        localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost").setHttpProcessor(getBasicHttpProcessor())
                .setConnectionReuseStrategy(getConnectionReuseStrategy()).setResponseFactory(getHttpResponseFactory())
                .setSslContext(getSSLContext())
                .register("/*", (request, response, context) -> response.setEntity(new StringEntity(request.getRequestUri())))
                .create();
        localServer.start();
    }

    @Override
    public void cleanupResources() {
        if (localServer != null) {
            localServer.stop();
        }
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.addComponent("partner", new HttpComponent());

                String order = "localhost:" + localServer.getLocalPort() + "/orders/${header.id}?size=${header.size}";
                from("direct:host").toD("partner:" + order).id("host");
                from("direct:hostWithSlashes").toD("partner://" + order);
                from("direct:hostWithProtocol").toD("partner:http://" + order);
            }
        };
    }

    @Test
    public void testHost() {
        assertEquals("/orders/7?size=3", requestTarget("direct:host"));
    }

    @Test
    public void testHostWithSlashes() {
        assertEquals("/orders/7?size=3", requestTarget("direct:hostWithSlashes"));
    }

    @Test
    public void testHostWithProtocol() {
        assertEquals("/orders/7?size=3", requestTarget("direct:hostWithProtocol"));
    }

    @Test
    public void testNotOptimised() {
        // HttpSendDynamicAware reads the uri by names such as http, so it is not used under another name
        assertNull(context.getProcessor("host", SendDynamicProcessor.class).getDynamicAware());
    }

    private String requestTarget(String uri) {
        return template.requestBodyAndHeaders(uri, null, Map.of("id", "7", "size", "3"), String.class);
    }
}
