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
package org.apache.camel.processor.enricher;

import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Consumer;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.PollingConsumerSupport;
import org.apache.camel.support.component.EndpointUriFactorySupport;
import org.apache.camel.util.PropertiesHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An option that only the producer evaluates as an expression: a dynamic pollEnrich must give the consumer the value
 * that is computed from the message, as nobody else evaluates the expression (CAMEL-28884).
 */
public class PollEnrichProducerExpressionOptionTest extends ContextTestSupport {

    private static final String OPTIONS = "find:it?name=${header.name}&args.id=${header.id}";

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.addComponent("find", new FindComponent());
        context.getRegistry().bind("findFactory", new FindEndpointUriFactory());
        return context;
    }

    @Test
    public void testPollEnrichComputesProducerOnlyOption() {
        // name is not marked as producer only, so it keeps the text of the uri for the consumer to evaluate
        assertEquals("name=${header.name},id=5", send("direct:poll", "5"));
        assertEquals("name=${header.name},id=6", send("direct:poll", "6"));
    }

    @Test
    public void testPollEnrichUsesTheValueOfTheMessageAsGiven() {
        assertEquals("name=${header.name},id=${header.name}", send("direct:poll", "${header.name}"));
    }

    @Test
    public void testPoll() {
        assertEquals("name=${header.name},id=5", send("direct:pollEip", "5"));
    }

    @Test
    public void testPollEnrichProducerOnlyOptionThatIsOnlyInTheComputedUri() {
        // the consumer uses the value as it is, so the option does not have to be in the uri as written in the route
        assertEquals("name=World,id=${header.name}",
                template.requestBodyAndHeader("direct:pollOptions", "Hi", "options", "args.id=${header.name}", String.class));
    }

    @Test
    public void testPollEnrichRejectsEvaluatedOptionThatIsOnlyInTheComputedUri() {
        // the consumer would evaluate a value that comes from the message
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBodyAndHeader("direct:pollId", "Hi", "id", "5&name=${header.id}", String.class));
        ResolveEndpointFailedException cause = assertInstanceOf(ResolveEndpointFailedException.class, e.getCause());
        assertTrue(cause.getMessage().contains("The option name is evaluated by the find endpoint"), cause.getMessage());
    }

    @Test
    public void testProducerKeepsTheTextOfBothOptions() {
        String expected = "name=${header.name},id=${header.id}";
        assertEquals(expected, send("direct:toD", "5"));
        assertEquals(expected, send("direct:enrich", "5"));
    }

    private String send(String uri, String id) {
        return template.requestBodyAndHeaders(uri, "Hi", Map.of("name", "World", "id", id), String.class);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:poll").pollEnrich().simple(OPTIONS).timeout(1000);

                from("direct:pollEip").poll(OPTIONS, 1000);

                from("direct:pollOptions").pollEnrich().simple("find:it?name=World&${header.options}").timeout(1000);

                from("direct:pollId").pollEnrich().simple("find:it?args.id=${header.id}").timeout(1000);

                from("direct:toD").toD(OPTIONS);

                from("direct:enrich").enrich().simple(OPTIONS);
            }
        };
    }

    /**
     * A component that returns the options that its endpoint was created with.
     */
    private static final class FindComponent extends DefaultComponent {

        @Override
        protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
            Object name = parameters.remove("name");
            Object id = PropertiesHelper.extractProperties(parameters, "args.").get("id");
            return new FindEndpoint(uri, this, "name=" + name + ",id=" + id);
        }
    }

    private static final class FindEndpoint extends DefaultEndpoint {

        private final String options;

        FindEndpoint(String uri, FindComponent component, String options) {
            super(uri, component);
            this.options = options;
        }

        @Override
        public Producer createProducer() {
            return new DefaultProducer(this) {
                @Override
                public void process(Exchange exchange) {
                    exchange.getMessage().setBody(options);
                }
            };
        }

        @Override
        public Consumer createConsumer(Processor processor) {
            throw new UnsupportedOperationException("Polling consumer only");
        }

        @Override
        public PollingConsumer createPollingConsumer() {
            return new PollingConsumerSupport(this) {
                @Override
                public Exchange receive() {
                    Exchange answer = getEndpoint().createExchange();
                    answer.getMessage().setBody(options);
                    return answer;
                }

                @Override
                public Exchange receiveNoWait() {
                    return receive();
                }

                @Override
                public Exchange receive(long timeout) {
                    return receive();
                }
            };
        }
    }

    private static final class FindEndpointUriFactory extends EndpointUriFactorySupport {

        @Override
        public boolean isEnabled(String scheme) {
            return "find".equals(scheme);
        }

        @Override
        public String buildUri(String scheme, Map<String, Object> properties, boolean encode) {
            // not in use for this test
            return null;
        }

        @Override
        public Set<String> propertyNames() {
            return Set.of("path", "name", "args");
        }

        @Override
        public Set<String> secretPropertyNames() {
            return Set.of();
        }

        @Override
        public Set<String> expressionPropertyNames() {
            return Set.of("name", "args.");
        }

        @Override
        public Set<String> producerExpressionPropertyNames() {
            return Set.of("args.");
        }

        @Override
        public Map<String, String> multiValuePrefixes() {
            return Map.of("args", "args.");
        }

        @Override
        public boolean isLenientProperties() {
            return false;
        }
    }
}
