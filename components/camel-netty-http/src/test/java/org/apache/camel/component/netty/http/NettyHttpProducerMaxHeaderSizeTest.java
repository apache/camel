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
package org.apache.camel.component.netty.http;

import io.netty.handler.codec.TooLongFrameException;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The maxHeaderSize option limits the headers of the responses that the producer receives, not only the headers of the
 * requests that the consumer receives. The consumer replies with a header larger than the Netty default limit of 8192
 * bytes when the request has the header Large.
 */
public class NettyHttpProducerMaxHeaderSizeTest extends BaseNettyTestSupport {

    private static final String LARGE_VALUE = "x".repeat(10000);

    @Test
    public void testProducerAcceptsLargeResponseHeaderWithinMaxHeaderSize() {
        Exchange out = template.request("netty-http:http://localhost:{{port}}/large?maxHeaderSize=16384&requestTimeout=10000",
                exchange -> {
                    exchange.getIn().setHeader("Large", "true");
                    exchange.getIn().setBody("Hello World");
                });

        assertNull(out.getException());
        assertEquals("Bye World", out.getMessage().getBody(String.class));
        assertEquals(LARGE_VALUE, out.getMessage().getHeader("X-Large", String.class));
    }

    /**
     * A response the decoder rejects must fail the exchange: it must not look like an empty 200 OK response. The
     * request timeout makes a regression fail instead of hang, as a connection that is not closed never gets a reply.
     */
    @ParameterizedTest
    @ValueSource(strings = { "", "&disableStreamCache=true" })
    public void testProducerFailsOnResponseHeaderAboveMaxHeaderSize(String options) {
        String uri = "netty-http:http://localhost:{{port}}/large?requestTimeout=10000" + options;

        Exchange out = template.request(uri, exchange -> {
            exchange.getIn().setHeader("Large", "true");
            exchange.getIn().setBody("Hello World");
        });

        CamelExchangeException e = assertInstanceOf(CamelExchangeException.class, out.getException());
        assertInstanceOf(TooLongFrameException.class, e.getCause());
        assertTrue(e.getMessage().contains("maxHeaderSize"), e.getMessage());
        // the response of the server is not mapped to the message
        assertNull(out.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));

        // the connection of the rejected response is closed, so the next request of the producer gets its reply
        String reply = template.requestBody(uri, "Hello World", String.class);
        assertEquals("Bye World", reply);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the consumer must accept the request, so its own limit is not involved: only the response is large
                from("netty-http:http://localhost:{{port}}/large")
                        .filter(header("Large").isEqualTo("true"))
                            .setHeader("X-Large", constant(LARGE_VALUE))
                        .end()
                        .removeHeader("Large")
                        .transform().constant("Bye World");
            }
        };
    }

}
