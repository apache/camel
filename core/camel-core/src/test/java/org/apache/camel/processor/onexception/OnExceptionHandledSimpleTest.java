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
package org.apache.camel.processor.onexception;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * handled and continued with a simple expression, which is both an Expression and a Predicate
 */
public class OnExceptionHandledSimpleTest extends ContextTestSupport {

    @Test
    public void testHandled() throws Exception {
        Exchange out = template.request("direct:handled", e -> e.getMessage().setHeader("vip", "yes"));
        assertNull(out.getException());
        assertEquals("sorry", out.getMessage().getBody());

        out = template.request("direct:handled", e -> e.getMessage().setHeader("vip", "no"));
        assertInstanceOf(IllegalArgumentException.class, out.getException());
    }

    @Test
    public void testContinued() throws Exception {
        Exchange out = template.request("direct:continued", e -> e.getMessage().setHeader("vip", "yes"));
        assertNull(out.getException());
        assertEquals("after", out.getMessage().getBody());

        out = template.request("direct:continued", e -> e.getMessage().setHeader("vip", "no"));
        assertInstanceOf(IllegalArgumentException.class, out.getException());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:handled")
                        .onException(IllegalArgumentException.class)
                        .handled(simple("${header.vip} == 'yes'"))
                        .setBody(constant("sorry"))
                        .end()
                        .throwException(new IllegalArgumentException("Forced"))
                        .setBody(constant("after"));

                from("direct:continued")
                        .onException(IllegalArgumentException.class)
                        .continued(simple("${header.vip} == 'yes'"))
                        .end()
                        .throwException(new IllegalArgumentException("Forced"))
                        .setBody(constant("after"));
            }
        };
    }
}
