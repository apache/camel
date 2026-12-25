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
package org.apache.camel.coap;

import java.net.URI;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The query of the endpoint URI holds the Camel options of the endpoint: a producer and an observe consumer do not send
 * them to the server as Uri-Query options, and an option does not turn a POST into a GET.
 */
public class CoAPProducerEndpointOptionsTest extends CoAPTestSupport {

    @Test
    void producerWithOptionsSendsPostWithoutTheOptions() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:server");
        mock.expectedBodiesReceived("Camel");
        mock.message(0).header("lazyStartProducer").isNull();
        mock.message(0).header("muteException").isNull();

        String reply = template.requestBody(
                "coap://localhost:" + PORT.getPort() + "/test?lazyStartProducer=true&muteException=false", "Camel",
                String.class);

        assertEquals("Hello Camel", reply);
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void producerWithoutBodySendsGet() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:server");
        mock.expectedBodiesReceived("");
        mock.message(0).header("lazyStartProducer").isNull();

        template.requestBody("coap://localhost:" + PORT.getPort() + "/test?lazyStartProducer=true", null, String.class);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void observeConsumerDoesNotSendItsOptions() throws Exception {
        MockEndpoint observed = getMockEndpoint("mock:observed");
        observed.expectedMinimumMessageCount(1);
        MockEndpoint server = getMockEndpoint("mock:observable");
        server.expectedMinimumMessageCount(1);
        server.message(0).header("observe").isNull();

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                fromF("coap://localhost:%d/observable?observe=true", PORT.getPort()).to("mock:observed");
            }
        });

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void withoutQuery() throws Exception {
        assertEquals("coap://localhost:5683/a/b", CoAPEndpoint.withoutQuery(new URI("coap://localhost:5683/a/b")));
        assertEquals("coap://localhost:5683/a/b",
                CoAPEndpoint.withoutQuery(new URI("coap://localhost:5683/a/b?lazyStartProducer=true")));
        // a #bean reference in the query is parsed as a fragment
        assertEquals("coaps://localhost:5684/a",
                CoAPEndpoint.withoutQuery(new URI("coaps://localhost:5684/a?sslContextParameters=#ssl&alias=b")));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                fromF("coap://localhost:%d/test", PORT.getPort())
                        .convertBodyTo(String.class)
                        .to("mock:server")
                        .transform(simple("Hello ${body}"));

                fromF("coap://localhost:%d/observable?observable=true", PORT.getPort())
                        .to("mock:observable")
                        .setBody(constant("Hello"));
            }
        };
    }
}
