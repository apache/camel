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

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.ValidationException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.DataType;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ProcessorTransformerErrorTest extends ContextTestSupport {

    @Test
    public void testEndpointTransformerExceptionIsPropagated() throws Exception {
        getMockEndpoint("mock:afterTransform").expectedMessageCount(0);

        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:failTransform", "input"));
        assertInstanceOf(IllegalArgumentException.class, ex.getCause());
        assertEquals("Transform failed", ex.getCause().getMessage());

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testEndpointValidatorAfterEndpointTransformerRejectsMessage() throws Exception {
        getMockEndpoint("mock:afterValidate").expectedMessageCount(0);

        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:transformThenValidate", "input"));
        assertInstanceOf(ValidationException.class, ex.getCause());
        assertTrue(ex.getCause().getMessage().contains("Invalid order"), ex.getCause().getMessage());

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testTransformPreservesMessageExchangeReference() throws Exception {
        ProcessorTransformer transformer = new ProcessorTransformer(context);
        transformer.setProcessor(exchange -> exchange.getMessage().setBody("transformed"));
        transformer.doInit();
        transformer.doStart();

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("input");

        transformer.transform(exchange.getMessage(), new DataType("custom:in"), new DataType("custom:out"));

        assertSame(exchange, exchange.getMessage().getExchange());
        assertEquals("transformed", exchange.getMessage().getBody(String.class));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                transformer().fromType("custom:bad").toType("custom:out").withUri("direct:badTransformer");
                transformer().fromType("custom:in").toType("custom:order").withUri("direct:okTransformer");
                validator().type("custom:order").withUri("direct:rejectValidator");

                from("direct:failTransform")
                        .inputType("custom:bad")
                        .to("direct:afterBadTransform");

                from("direct:afterBadTransform")
                        .inputType("custom:out")
                        .to("mock:afterTransform");

                from("direct:badTransformer")
                        .process(exchange -> exchange.setException(new IllegalArgumentException("Transform failed")));

                from("direct:transformThenValidate")
                        .inputType("custom:in")
                        .to("direct:orders");

                from("direct:orders")
                        .inputTypeWithValidate("custom:order")
                        .to("mock:afterValidate");

                from("direct:okTransformer")
                        .setBody(constant("order-body"));

                from("direct:rejectValidator")
                        .process(exchange -> exchange.setException(new ValidationException(exchange, "Invalid order")));
            }
        };
    }
}
