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
package org.apache.camel.component.cxf.jaxrs;

import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit5.CamelTestSupport;
import org.apache.cxf.endpoint.Server;
import org.apache.cxf.jaxrs.JAXRSServerFactoryBean;
import org.apache.cxf.message.Message;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class CxfRsProducerResponseHeaderMappingTest extends CamelTestSupport {
    private static AvailablePortFinder.Port port;
    private static Server server;

    @BeforeAll
    static void startServer() {
        port = AvailablePortFinder.find();
        JAXRSServerFactoryBean factory = new JAXRSServerFactoryBean();
        factory.setAddress(address());
        factory.setServiceBeans(List.of(new CustomerCountResource()));
        server = factory.create();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop();
            server.destroy();
        }
        if (port != null) {
            port.release();
        }
    }

    private static String address() {
        return "http://localhost:" + port.getPort() + "/CxfRsProducerResponseHeaderMappingTest";
    }

    @Test
    public void testResponseHeadersNamedAfterCxfPropertiesSetNoCamelHttpHeaders() throws Exception {
        sendAndVerifyHeaders("direct:async");
    }

    @Test
    public void testResponseHeadersNamedAfterCxfPropertiesSetNoCamelHttpHeadersSynchronous() throws Exception {
        sendAndVerifyHeaders("direct:sync");
    }

    private void sendAndVerifyHeaders(String uri) throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.message(0).header("CustomerCount").isEqualTo("2");
        mock.message(0).header(Exchange.HTTP_RESPONSE_CODE).isEqualTo(200);
        // the request headers keep their values, and the response sets no other CamelHttp header
        mock.message(0).header(Exchange.HTTP_METHOD).isEqualTo("GET");
        mock.message(0).header(Exchange.HTTP_PATH).isEqualTo("/customers/count");
        mock.message(0).header(Exchange.HTTP_URI).isNull();
        mock.message(0).header(Exchange.HTTP_QUERY).isNull();

        template.send(uri, ExchangePattern.InOut, exchange -> {
            exchange.getMessage().setHeader(Exchange.HTTP_METHOD, "GET");
            exchange.getMessage().setHeader(Exchange.HTTP_PATH, "/customers/count");
        });

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:async").to("cxfrs://" + address()).to("mock:result");
                from("direct:sync").to("cxfrs://" + address() + "?synchronous=true").to("mock:result");
            }
        };
    }

    @Path("/customers")
    public static class CustomerCountResource {
        @GET
        @Path("/count")
        @Produces(MediaType.TEXT_PLAIN)
        public Response count() {
            return Response.ok("2")
                    .header("CustomerCount", "2")
                    .header(Message.REQUEST_URI, address() + "/other")
                    .header(Message.HTTP_REQUEST_METHOD, "DELETE")
                    .header(Message.PATH_INFO, "/other")
                    .header(Message.QUERY_STRING, "other=true")
                    .build();
        }
    }
}
