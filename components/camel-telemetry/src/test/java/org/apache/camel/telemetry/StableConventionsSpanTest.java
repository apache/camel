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
package org.apache.camel.telemetry;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.component.mock.MockComponent;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * What the tracer and the HTTP decorator call on the spans of a tracer, with and without stable semantic conventions.
 */
public class StableConventionsSpanTest extends CamelTestSupport {

    private final TestTracer tracer = new TestTracer();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // the endpoint URI selects the decorator of the HTTP components
        context.addComponent("http", new MockComponent());
        CamelContextAware.trySetCamelContext(tracer, context);
        tracer.init(context);
        return context;
    }

    @Test
    void spanOfAProxyGetsOnlyTheCallsItKnows() {
        Set<String> calls = new TreeSet<>();
        // it answers null, which is only right for void methods
        tracer.span = (Span) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { Span.class },
                (proxy, method, args) -> {
                    calls.add(method.getName());
                    return null;
                });

        send();

        assertEquals(Set.of("setComponent", "setTag"), calls);
        assertEquals("create activate deactivate close ", tracer.events.toString());
    }

    @Test
    void spanCanHaveMethodsOfTheSameNames() {
        SpanWithKind span = new SpanWithKind();
        tracer.span = span;

        send();

        assertEquals(SpanWithKind.Kind.CLIENT, span.kind());
        assertEquals("POST", span.getTag(TagConstants.HTTP_METHOD));
        assertEquals("202", span.getTag(TagConstants.HTTP_STATUS));
        assertEquals("create activate deactivate close ", tracer.events.toString());
    }

    @Test
    void namesAndTypesAreOfTheSameChoice() {
        MockSpanAdapter span = new MockSpanAdapter() {
            @Override
            public void setTag(String key, String value) {
                super.setTag(key, value);
                if (TagConstants.OP.equals(key)) {
                    // as another thread can do it, after the span was created
                    tracer.setStableSemanticConventions("http");
                }
            }
        };
        tracer.span = span;

        send();

        assertEquals("POST", span.getTag(TagConstants.HTTP_REQUEST_METHOD));
        assertEquals(Map.of(TagConstants.HTTP_RESPONSE_STATUS_CODE, 202L, TagConstants.SERVER_PORT, 8080L), tracer.numbers);
        assertNull(span.getTag(TagConstants.HTTP_METHOD));
        assertNull(span.getTag(TagConstants.HTTP_STATUS));
    }

    private void send() {
        template.sendBodyAndHeader("http://localhost:8080/orders", "Hello", Exchange.HTTP_RESPONSE_CODE, 202);
    }

    // a span that was written before there were stable conventions
    private static final class SpanWithKind extends MockSpanAdapter {

        enum Kind {
            CLIENT
        }

        public Kind kind() {
            return Kind.CLIENT;
        }

        public String isStable(SemanticConvention area) {
            return "yes";
        }
    }

    private static final class TestTracer extends Tracer {

        private final StringBuilder events = new StringBuilder();
        private final Map<String, Long> numbers = new HashMap<>();
        private Span span;

        @Override
        protected void initTracer() {
            setSpanLifecycleManager(new SpanLifecycleManager() {
                @Override
                public Span create(String name, String kind, Span parent, SpanContextPropagationExtractor extractor) {
                    events.append("create ");
                    return span;
                }

                @Override
                public void activate(Span span) {
                    events.append("activate ");
                }

                @Override
                public void deactivate(Span span) {
                    events.append("deactivate ");
                }

                @Override
                public void close(Span span) {
                    events.append("close ");
                }

                @Override
                public void inject(Span span, SpanContextPropagationInjector injector, boolean includeTracing) {
                    // nothing to propagate
                }
            });
        }

        @Override
        protected Span withTypedTags(Span span) {
            return new MockSpanAdapter() {
                @Override
                public void setTag(String key, String value) {
                    span.setTag(key, value);
                }

                @Override
                public void setTag(String key, long value) {
                    numbers.put(key, value);
                }
            };
        }
    }

}
