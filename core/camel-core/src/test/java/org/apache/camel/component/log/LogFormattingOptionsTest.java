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
package org.apache.camel.component.log;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class LogFormattingOptionsTest extends ContextTestSupport {

    private final List<String> messages = new CopyOnWriteArrayList<>();

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        messages.clear();
        super.setUp();
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getCamelContextExtension().addLogListener((exchange, camelLogger, message) -> {
            messages.add(message);
            return message;
        });
        return context;
    }

    @Test
    public void testDefaultShowsExchangePattern() {
        template.sendBody("direct:default", "hello");
        assertEquals(List.of("Exchange[ExchangePattern: InOnly, BodyType: String, Body: hello]"), messages);
    }

    @Test
    public void testShowExchangePatternFalse() {
        template.sendBody("direct:patternFalse", "hello");
        assertEquals(List.of("Exchange[BodyType: String, Body: hello]"), messages);
    }

    @Test
    public void testShowExchangePatternTrue() {
        template.sendBody("direct:patternTrue", "hello");
        assertEquals(List.of("Exchange[ExchangePattern: InOnly, BodyType: String, Body: hello]"), messages);
    }

    @Test
    public void testMultilineMaxCharsZero() {
        template.sendBody("direct:multilineZero", "hello");
        String ls = System.lineSeparator();
        assertEquals(List.of("Exchange[" + ls + "  BodyType: String" + ls + "  Body: hello" + ls + "]"), messages);
    }

    @Test
    public void testMultilineMaxCharsNegative() {
        template.sendBody("direct:multilineNegative", "hello");
        String ls = System.lineSeparator();
        assertEquals(List.of("Exchange[" + ls + "  BodyType: String" + ls + "  Body: [Body is not logged]" + ls + "]"),
                messages);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:default").to("log:default");
                from("direct:patternFalse").to("log:patternFalse?showExchangePattern=false");
                from("direct:patternTrue").to("log:patternTrue?showExchangePattern=true");
                from("direct:multilineZero").to("log:multilineZero?multiline=true&maxChars=0");
                from("direct:multilineNegative").to("log:multilineNegative?multiline=true&maxChars=-1");
            }
        };
    }
}
