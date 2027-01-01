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
package org.apache.camel.processor;

import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.ValidationException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The error handler for an exchange that failed before the first step shares the dead letter producer of the error
 * handlers of the steps, instead of creating another producer to the dead letter endpoint. Some producers cannot
 * coexist with a second one to the same endpoint, such as a transactional Kafka producer with the same transactional
 * id, which fences the first one.
 */
class RouteInputFailureDeadLetterProducerTest extends ContextTestSupport {

    private final AtomicInteger producers = new AtomicInteger();

    @Test
    void noExtraDeadLetterProducer() throws Exception {
        // one dead letter producer for each of the two steps, as before CAMEL-29101
        assertEquals(2, producers.get());

        MockEndpoint dead = getMockEndpoint("mock:dead");
        dead.expectedBodiesReceived("abc", "123");
        dead.message(0).exchangeProperty(Exchange.EXCEPTION_CAUGHT).isInstanceOf(ValidationException.class);
        dead.message(1).exchangeProperty(Exchange.EXCEPTION_CAUGHT).isInstanceOf(IllegalStateException.class);

        // fails before the first step, as the input type is not valid
        Exchange first = template.send("direct:start", e -> e.getMessage().setBody("abc"));
        // fails in the last step
        Exchange second = template.send("direct:start", e -> e.getMessage().setBody("123"));

        assertNull(first.getException());
        assertNull(second.getException());
        MockEndpoint.assertIsSatisfied(context);
        assertEquals(2, producers.get());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                getContext().addEndpoint("mock://dead", new MockEndpoint("mock://dead", getContext().getComponent("mock")) {
                    @Override
                    public Producer createProducer() throws Exception {
                        producers.incrementAndGet();
                        return super.createProducer();
                    }
                });

                validator().type("number").withExpression(body().regex("[0-9]+"));

                from("direct:start").inputTypeWithValidate("number")
                        .errorHandler(deadLetterChannel("mock:dead"))
                        .to("mock:step")
                        .throwException(new IllegalStateException("Forced"));
            }
        };
    }
}
