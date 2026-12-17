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

import java.util.Arrays;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.ExchangePattern;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * to(String...) refuses a null or empty uri where the route is built, and points to toV (CAMEL-28576).
 */
public class ToVarargsUriTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    private IllegalArgumentException refused(RouteBuilder builder) {
        return assertThrows(IllegalArgumentException.class, () -> context.addRoutes(builder));
    }

    @Test
    public void testToWithVariablesSaysToUseToV() {
        IllegalArgumentException e = refused(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("http://fraud.example", null, "fraud");
            }
        });
        assertEquals("to(\"http://fraud.example\", null, \"fraud\"): to(String...) sends to each uri in turn, and uri 2"
                     + " of 3 is null. To send to one endpoint with variables, use toV(uri, variableSend, variableReceive),"
                     + " such as toV(\"http://fraud.example\", null, \"fraud\")",
                e.getMessage());
        // thrown where the route is built, so the stack trace has the line of the route
        assertTrue(Arrays.stream(e.getStackTrace())
                .anyMatch(s -> s.getClassName().startsWith(ToVarargsUriTest.class.getName())
                        && "configure".equals(s.getMethodName())));
    }

    @Test
    public void testEmptyUri() {
        IllegalArgumentException e = refused(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to(ExchangePattern.InOnly, "mock:a", " ");
            }
        });
        assertEquals("to(\"mock:a\", \" \"): to(String...) sends to each uri in turn, and uri 2 of 2 is empty. To send"
                     + " to one endpoint with variables, use toV(uri, variableSend, variableReceive)",
                e.getMessage());
    }

    @Test
    public void testUrisAndToV() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("mock:a", "mock:b").toV("direct:reply", null, "reply").to("mock:result");
                from("direct:reply").setBody(constant("Bye"));
                from("direct:multicast").multicast().to("mock:a", "mock:b");
            }
        });
        context.start();
        getMockEndpoint("mock:a").expectedMessageCount(2);
        getMockEndpoint("mock:b").expectedMessageCount(2);
        getMockEndpoint("mock:result").expectedBodiesReceived("Hello");
        getMockEndpoint("mock:result").expectedVariableReceived("reply", "Bye");

        template.sendBody("direct:start", "Hello");
        template.sendBody("direct:multicast", "Hello");

        assertMockEndpointsSatisfied();
    }
}
