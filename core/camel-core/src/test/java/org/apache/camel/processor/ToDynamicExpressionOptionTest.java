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

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Consumer;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.component.EndpointUriFactorySupport;
import org.apache.camel.util.PropertiesHelper;
import org.apache.camel.util.StringHelper;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A dynamic uri keeps the uri template text of the options that the endpoint evaluates as an expression.
 */
public class ToDynamicExpressionOptionTest extends ContextTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.addComponent("greet", new GreetComponent());
        context.addComponent("mygreet", new GreetComponent());
        context.getRegistry().bind("greetFactory", new GreetEndpointUriFactory());
        return context;
    }

    @Test
    public void testHeaderValueIsUsedAsGiven() throws Exception {
        getMockEndpoint("mock:result").expectedHeaderReceived("greeting", "Hello ${header.name}");
        getMockEndpoint("mock:result").expectedHeaderReceived("tag", "${header.name}");
        getMockEndpoint("mock:result").expectedHeaderReceived("label", "orders");

        template.sendBodyAndHeaders("direct:start", "Hi",
                Map.of("greeting", "Hello ${header.name}", "tag", "${header.name}", "label", "orders", "name", "World"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testHeaderValueWithoutExpression() throws Exception {
        getMockEndpoint("mock:result").expectedHeaderValuesReceivedInAnyOrder("greeting", "Hello World", "Hello Camel");
        getMockEndpoint("mock:result").expectedHeaderValuesReceivedInAnyOrder("tag", "blue", "red");
        getMockEndpoint("mock:result").allMessages().header("label").isEqualTo("orders");

        template.sendBodyAndHeaders("direct:start", "Hi",
                Map.of("greeting", "Hello World", "tag", "blue", "label", "orders"));
        template.sendBodyAndHeaders("direct:start", "Hi",
                Map.of("greeting", "Hello Camel", "tag", "red", "label", "orders"));

        assertMockEndpointsSatisfied();

        // the options that are evaluated by the endpoint keep the uri template, so both messages use the same endpoint
        long count = context.getEndpoints().stream().filter(e -> e.getEndpointUri().startsWith("greet:")).count();
        assertEquals(1, count);
    }

    @Test
    public void testPathIsUsedAsGiven() throws Exception {
        getMockEndpoint("mock:result").expectedHeaderReceived("kind", "loud");
        getMockEndpoint("mock:result").expectedHeaderReceived("path", "${header.other}");

        template.sendBodyAndHeaders("direct:path", "Hi", Map.of("kind", "loud", "path", "${header.other}", "other", "World"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testPathPropertyThatIsNotAnExpression() throws Exception {
        // the kind is a path property that the endpoint does not evaluate, so it is computed from the message as before,
        // while the name keeps the text of the uri template and is evaluated by the endpoint
        getMockEndpoint("mock:result").expectedHeaderValuesReceivedInAnyOrder("kind", "loud", "quiet");
        getMockEndpoint("mock:result").allMessages().header("path").isEqualTo("hello-World");

        template.sendBodyAndHeaders("direct:pathKind", "Hi", Map.of("kind", "loud", "name", "World"));
        template.sendBodyAndHeaders("direct:pathKind", "Hi", Map.of("kind", "quiet", "name", "World"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testOptionNotInUriIsRejected() {
        Map<String, Object> headers = Map.of("greeting", "Hi", "tag", "blue", "label", "orders&tags.size=${header.name}",
                "name", "World");
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeaders("direct:start", "Hi", headers));
        ResolveEndpointFailedException cause = assertInstanceOf(ResolveEndpointFailedException.class, e.getCause());
        assertTrue(cause.getMessage().contains("The option tags.size is evaluated by the greet endpoint"), cause.getMessage());
    }

    @Test
    public void testAnotherComponentName() throws Exception {
        getMockEndpoint("mock:result").expectedHeaderValuesReceivedInAnyOrder("greeting", "Hello World", "Hello Camel");

        template.sendBodyAndHeader("direct:anotherName", "Hi", "greeting", "Hello World");
        template.sendBodyAndHeader("direct:anotherName", "Hi", "greeting", "Hello Camel");

        assertMockEndpointsSatisfied();

        long count = context.getEndpoints().stream().filter(e -> e.getEndpointUri().startsWith("mygreet:")).count();
        assertEquals(1, count);
    }

    @Test
    public void testNotOptimised() throws Exception {
        getMockEndpoint("mock:result").expectedHeaderReceived("greeting", "Hello ${header.name}");

        template.sendBodyAndHeaders("direct:notOptimised", "Hi", Map.of("greeting", "Hello ${header.name}", "name", "World"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testEnrich() throws Exception {
        getMockEndpoint("mock:result").expectedHeaderReceived("greeting", "Hello ${header.name}");

        template.sendBodyAndHeaders("direct:enrich", "Hi", Map.of("greeting", "Hello ${header.name}", "name", "World"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testWireTap() {
        GreetComponent component = context.getComponent("greet", GreetComponent.class);

        template.sendBodyAndHeaders("direct:wireTap", "Hi", Map.of("greeting", "Hello ${header.name}", "name", "World"));

        await().atMost(20, TimeUnit.SECONDS).until(() -> !component.greetings.isEmpty());
        assertEquals("Hello ${header.name}", component.greetings.get(0));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .toD("greet:a:b?greeting=${header.greeting}&tags.color=${header.tag}&label=${header.label}")
                        .to("mock:result");

                from("direct:path").toD("greet:${header.kind}:${header.path}").to("mock:result");

                from("direct:pathKind").toD("greet:${header.kind}:hello-${header.name}").to("mock:result");

                from("direct:anotherName").toD("mygreet:a:b?greeting=${header.greeting}").to("mock:result");

                from("direct:notOptimised").toD("greet:a:b?greeting=${header.greeting}", false).to("mock:result");

                from("direct:enrich").enrich().simple("greet:a:b?greeting=${header.greeting}").end().to("mock:result");

                from("direct:wireTap").wireTap("greet:a:b?greeting=${header.greeting}");
            }
        };
    }

    /**
     * A component with the path kind:path that evaluates the path property, its greeting option and its tags as Simple
     * expressions for each message (and not the kind).
     */
    @Component("greet")
    private static final class GreetComponent extends DefaultComponent {

        private final List<String> greetings = new CopyOnWriteArrayList<>();

        @Override
        protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
            GreetEndpoint answer = new GreetEndpoint(uri, this);
            answer.kind = StringHelper.before(remaining, ":", remaining);
            answer.path = StringHelper.after(remaining, ":", "");
            answer.greeting = (String) parameters.remove("greeting");
            answer.label = (String) parameters.remove("label");
            answer.tags = PropertiesHelper.extractProperties(parameters, "tags.");
            return answer;
        }
    }

    private static final class GreetEndpoint extends DefaultEndpoint {

        private String kind;
        private String path;
        private String greeting;
        private String label;
        private Map<String, Object> tags;

        GreetEndpoint(String uri, GreetComponent component) {
            super(uri, component);
        }

        @Override
        public Producer createProducer() {
            return new DefaultProducer(this) {
                @Override
                public void process(Exchange exchange) {
                    String text = evaluate(exchange, greeting);
                    ((GreetComponent) getComponent()).greetings.add(text);
                    exchange.getMessage().setHeader("greeting", text);
                    exchange.getMessage().setHeader("kind", kind);
                    exchange.getMessage().setHeader("path", evaluate(exchange, path));
                    exchange.getMessage().setHeader("label", label);
                    Object tag = tags.get("color");
                    exchange.getMessage().setHeader("tag", evaluate(exchange, tag != null ? tag.toString() : null));
                }
            };
        }

        @Override
        public Consumer createConsumer(Processor processor) {
            throw new UnsupportedOperationException("Producer only");
        }

        private static String evaluate(Exchange exchange, String text) {
            if (text == null) {
                return null;
            }
            return exchange.getContext().resolveLanguage("simple").createExpression(text).evaluate(exchange, String.class);
        }
    }

    private static final class GreetEndpointUriFactory extends EndpointUriFactorySupport {

        @Override
        public boolean isEnabled(String scheme) {
            return "greet".equals(scheme);
        }

        @Override
        public String buildUri(String scheme, Map<String, Object> properties, boolean encode) {
            // not in use for this test
            return null;
        }

        @Override
        public Set<String> propertyNames() {
            return Set.of("kind", "path", "greeting", "label", "tags");
        }

        @Override
        public Set<String> secretPropertyNames() {
            return Set.of();
        }

        @Override
        public Set<String> expressionPropertyNames() {
            return Set.of("path", "greeting", "tags.");
        }

        @Override
        public String expressionPathSyntax() {
            return ":kind:path";
        }

        @Override
        public Map<String, String> multiValuePrefixes() {
            return Map.of("tags", "tags.");
        }

        @Override
        public boolean isLenientProperties() {
            return false;
        }
    }
}
