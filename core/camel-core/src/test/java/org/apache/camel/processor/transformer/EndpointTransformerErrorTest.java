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
package org.apache.camel.processor.transformer;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeAware;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * An error of an endpoint transformer, or of an endpoint validator after it, must fail the message.
 */
class EndpointTransformerErrorTest extends ContextTestSupport {

    @Test
    void theTransformerFails() throws Exception {
        getMockEndpoint("mock:result").expectedMessageCount(0);

        Exchange exchange = send("direct:fails", "hello");

        assertInstanceOf(IllegalStateException.class, exchange.getException());
        assertEquals("transformer failed", exchange.getException().getMessage());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void theValidatorFailsAfterTheTransformer() throws Exception {
        getMockEndpoint("mock:result").expectedMessageCount(0);

        Exchange exchange = send("direct:validated", "bad");

        assertInstanceOf(IllegalStateException.class, exchange.getException());
        assertEquals("validator failed", exchange.getException().getMessage());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void bothSucceed() throws Exception {
        getMockEndpoint("mock:result").expectedBodiesReceived("GOOD");

        Exchange exchange = send("direct:validated", "good");

        assertNull(exchange.getException());
        assertSame(exchange, exchange.getMessage().getExchange());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void transformDataTypeFails() throws Exception {
        getMockEndpoint("mock:result").expectedMessageCount(0);

        Exchange exchange = send("direct:eip", "hello");

        assertInstanceOf(IllegalStateException.class, exchange.getException());
        MockEndpoint.assertIsSatisfied(context);
    }

    private Exchange send(String uri, String body) {
        return template.send(uri, e -> {
            e.getMessage().setBody(body);
            ((DataTypeAware) e.getMessage()).setDataType(new DataType("raw"));
        });
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                transformer().fromType("raw").toType("broken").withUri("direct:transformerFails");
                transformer().fromType("raw").toType("upper").withUri("direct:upper");
                validator().type("upper").withUri("direct:validate");

                from("direct:transformerFails").errorHandler(noErrorHandler())
                        .throwException(new IllegalStateException("transformer failed"));
                from("direct:upper").setBody(simple("${body.toUpperCase()}"));
                from("direct:validate").errorHandler(noErrorHandler())
                        .filter(body().isNotEqualTo("GOOD"))
                        .throwException(new IllegalStateException("validator failed"));

                from("direct:fails").inputType("broken").to("mock:result");
                from("direct:validated").inputTypeWithValidate("upper").to("mock:result");
                from("direct:eip").transformDataType(new DataType("raw"), new DataType("broken")).to("mock:result");
            }
        };
    }
}
