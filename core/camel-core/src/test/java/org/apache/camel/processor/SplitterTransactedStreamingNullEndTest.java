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
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests that a transacted streaming split aggregates all elements when the iterator only detects the end in
 * {@link Iterator#next()} by returning {@code null}.
 */
public class SplitterTransactedStreamingNullEndTest extends ContextTestSupport {

    @Test
    public void testTransactedStreamingSplitLazyNullEnd() throws Exception {
        MockEndpoint part = getMockEndpoint("mock:part");
        part.expectedBodiesReceived("A", "B", "C");

        Exchange exchange = createExchangeWithBody(lazyIteratorOf("A", "B", "C", null));
        exchange.getExchangeExtension().setTransacted(true);

        Exchange out = template.asyncSend("direct:start", exchange).get(20, TimeUnit.SECONDS);

        part.assertIsSatisfied();
        assertFalse(out.isFailed());
        assertEquals("ABC", out.getMessage().getBody(String.class));
    }

    @Test
    public void testNonTransactedStreamingSplitLazyNullEnd() throws Exception {
        MockEndpoint part = getMockEndpoint("mock:part");
        part.expectedBodiesReceived("A", "B", "C");

        Exchange exchange = createExchangeWithBody(lazyIteratorOf("A", "B", "C", null));

        Exchange out = template.asyncSend("direct:start", exchange).get(20, TimeUnit.SECONDS);

        part.assertIsSatisfied();
        assertFalse(out.isFailed());
        assertEquals("ABC", out.getMessage().getBody(String.class));
    }

    @Test
    public void testTransactedStreamingSplitLazyNullInMiddleAndEnd() throws Exception {
        MockEndpoint part = getMockEndpoint("mock:part");
        part.expectedBodiesReceived("A", "B", "C");

        Exchange exchange = createExchangeWithBody(lazyIteratorOf("A", null, "B", "C", null));
        exchange.getExchangeExtension().setTransacted(true);

        Exchange out = template.asyncSend("direct:start", exchange).get(20, TimeUnit.SECONDS);

        part.assertIsSatisfied();
        assertFalse(out.isFailed());
        assertEquals("ABC", out.getMessage().getBody(String.class));
    }

    @Test
    public void testTransactedStreamingSplitLazyEmptyNullEnd() throws Exception {
        MockEndpoint part = getMockEndpoint("mock:part");
        part.expectedMessageCount(0);

        Iterator<String> emptyLazy = lazyIteratorOf((String) null);
        Exchange exchange = createExchangeWithBody(emptyLazy);
        exchange.getExchangeExtension().setTransacted(true);

        Exchange out = template.asyncSend("direct:start", exchange).get(20, TimeUnit.SECONDS);

        part.assertIsSatisfied();
        assertFalse(out.isFailed());
        assertNull(out.getException());
    }

    private static Iterator<String> lazyIteratorOf(String... values) {
        List<String> list = Arrays.asList(values);
        return new Iterator<>() {
            private int index;

            @Override
            public boolean hasNext() {
                return index < list.size();
            }

            @Override
            public String next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                return list.get(index++);
            }
        };
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .split(body(), (o, n) -> {
                            if (o == null) {
                                return n;
                            }
                            o.getMessage().setBody(o.getMessage().getBody(String.class)
                                                   + n.getMessage().getBody(String.class));
                            return o;
                        }).streaming()
                        .to("mock:part")
                        .end();
            }
        };
    }
}
