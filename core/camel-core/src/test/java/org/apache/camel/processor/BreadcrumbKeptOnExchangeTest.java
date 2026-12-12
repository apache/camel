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

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultMessage;
import org.apache.camel.support.ExchangeHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The breadcrumb is kept on the exchange, so Camel still knows it when the message no longer has the breadcrumbId
 * header: the route removed the headers, or the message was replaced with the original message.
 */
public class BreadcrumbKeptOnExchangeTest extends ContextTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.setUseBreadcrumb(true);
        return context;
    }

    @Test
    public void testGeneratedBreadcrumbIsKeptOnTheExchange() throws Exception {
        Exchange received = sendAndReceive("direct:plain", "mock:plain", null);

        String breadcrumb = received.getIn().getHeader(Exchange.BREADCRUMB_ID, String.class);
        assertEquals(received.getExchangeId(), breadcrumb);
        assertEquals(breadcrumb, received.getProperty(ExchangePropertyKey.BREADCRUMB_ID));
        assertEquals(breadcrumb, ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testBreadcrumbOfTheCallerIsKeptOnTheExchange() throws Exception {
        Exchange received = sendAndReceive("direct:plain", "mock:plain", "abc");

        assertEquals("abc", received.getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals("abc", received.getProperty(ExchangePropertyKey.BREADCRUMB_ID));
    }

    @Test
    public void testKeptWhenTheHeadersAreRemoved() throws Exception {
        Exchange received = sendAndReceive("direct:removed", "mock:removed", null);

        assertNull(received.getIn().getHeader(Exchange.BREADCRUMB_ID), "The header must stay removed");
        assertEquals(received.getExchangeId(), ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testHeaderSetByTheRouteWins() throws Exception {
        Exchange received = sendAndReceive("direct:override", "mock:override", null);

        assertEquals("custom", ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testBreadcrumbSetByTheRouteIsKeptWhenTheHeadersAreRemoved() throws Exception {
        Exchange received = sendAndReceive("direct:overrideRemoved", "mock:overrideRemoved", null);

        assertNull(received.getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals("custom", ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testBreadcrumbSetByTheRouteIsKeptWhenItsHeaderIsRemoved() throws Exception {
        Exchange received = sendAndReceive("direct:overrideRemovedByName", "mock:overrideRemovedByName", null);

        assertNull(received.getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals("custom", ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testHeaderRemovedByAProcessorFallsBackToTheBreadcrumbTheExchangeStartedWith() throws Exception {
        Exchange received = sendAndReceive("direct:overrideRemovedByProcessor", "mock:overrideRemovedByProcessor", null);

        // Camel does not see the code of the processor remove the header, and reading the breadcrumb does not store it
        assertEquals("custom", received.getProperty("read"));
        assertNull(received.getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals(received.getExchangeId(), ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testRemovingOtherHeadersDoesNotStoreTheBreadcrumbSetByTheRoute() throws Exception {
        Exchange received = sendAndReceive("direct:otherRemoved", "mock:otherRemoved", null);

        assertEquals("custom", received.getProperty("read"));
        assertEquals(received.getExchangeId(), ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testPollEnrichIntoAVariableKeepsTheBreadcrumbOfTheExchange() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:poll");
        mock.expectedMessageCount(1);

        // the polled exchange keeps a breadcrumb of its own
        template.send("seda:polled", e -> e.getIn().setBody("Polled"));
        Exchange out = template.send("direct:poll", e -> e.getIn().setBody("Hello"));

        assertMockEndpointsSatisfied();
        Exchange received = mock.getReceivedExchanges().get(0);
        assertEquals("Polled", received.getVariable("polled"));
        assertEquals("Hello", received.getIn().getBody());
        assertNull(received.getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals(out.getExchangeId(), ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testOnExceptionUseOriginalMessage() throws Exception {
        Exchange received = sendAndReceive("direct:fail", "mock:handled", null);

        // the original message is restored as it was received: without the header that the route added, and without
        // the breadcrumb that Camel generated
        assertNull(received.getIn().getHeader("foo"));
        assertNull(received.getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals(received.getExchangeId(), ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testOnExceptionUseOriginalMessageKeepsTheBreadcrumbSetByTheRoute() throws Exception {
        Exchange received = sendAndReceive("direct:failOverride", "mock:handled", null);

        assertNull(received.getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals("custom", ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testOnExceptionUseOriginalMessageKeepsTheBreadcrumbOfTheCaller() throws Exception {
        Exchange received = sendAndReceive("direct:fail", "mock:handled", "abc");

        // the caller sent it, so it is part of the original message
        assertEquals("abc", received.getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals("abc", ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testDeadLetterChannelUseOriginalMessage() throws Exception {
        Exchange received = sendAndReceive("direct:dead", "mock:dead", null);

        // the dead letter endpoint gets the message as it was received
        assertNull(received.getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals(received.getExchangeId(), ExchangeHelper.getBreadcrumbId(received));
    }

    @Test
    public void testSplitAfterTheHeadersAreRemovedContinuesTheBreadcrumb() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedMessageCount(2);

        Exchange out = template.send("direct:split", e -> e.getIn().setBody("A,B"));

        assertMockEndpointsSatisfied();
        for (Exchange child : mock.getReceivedExchanges()) {
            assertEquals(out.getExchangeId(), child.getIn().getHeader(Exchange.BREADCRUMB_ID));
        }
    }

    @Test
    public void testSplitContinuesTheBreadcrumbSetByTheRouteAfterTheHeadersAreRemoved() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:overrideSplit");
        mock.expectedMessageCount(2);

        template.send("direct:overrideSplit", e -> e.getIn().setBody("A,B"));

        assertMockEndpointsSatisfied();
        for (Exchange child : mock.getReceivedExchanges()) {
            assertEquals("custom", child.getIn().getHeader(Exchange.BREADCRUMB_ID));
        }
    }

    @Test
    public void testRemovingTheHeaderAndThenThePropertyStartsNewBreadcrumbs() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:fresh");
        mock.expectedMessageCount(2);

        Exchange out = template.send("direct:fresh", e -> e.getIn().setBody("A,B"));

        assertMockEndpointsSatisfied();
        assertNull(ExchangeHelper.getBreadcrumbId(out), "The exchange must no longer have a breadcrumb");
        for (Exchange child : mock.getReceivedExchanges()) {
            assertEquals(child.getExchangeId(), child.getIn().getHeader(Exchange.BREADCRUMB_ID));
            assertNotEquals(out.getExchangeId(), child.getIn().getHeader(Exchange.BREADCRUMB_ID));
        }
    }

    @Test
    public void testSplitMessageWithItsOwnBreadcrumbKeepsIt() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:splitMessages");
        mock.expectedMessageCount(2);

        Message own = new DefaultMessage(context);
        own.setBody("A");
        own.setHeader(Exchange.BREADCRUMB_ID, "record-1");
        Message none = new DefaultMessage(context);
        none.setBody("B");
        Exchange out = template.send("direct:splitMessages", e -> e.getIn().setBody(List.of(own, none)));

        assertMockEndpointsSatisfied();
        List<Exchange> children = mock.getReceivedExchanges();
        assertEquals("record-1", children.get(0).getIn().getHeader(Exchange.BREADCRUMB_ID));
        assertEquals(out.getExchangeId(), children.get(1).getIn().getHeader(Exchange.BREADCRUMB_ID));
    }

    @Test
    public void testOnCompletionUseOriginalMessageContinuesTheBreadcrumb() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:completion");
        mock.expectedMessageCount(1);

        Exchange out = template.send("direct:completion", e -> e.getIn().setBody("Hello"));

        assertMockEndpointsSatisfied();
        Exchange completion = mock.getReceivedExchanges().get(0);
        assertNull(completion.getIn().getHeader("foo"));
        // the completion runs on a new exchange with its own unit of work, which adds the breadcrumbId header as it
        // always did: now the breadcrumb of the exchange that completed, instead of a new one
        assertEquals(out.getExchangeId(), completion.getIn().getHeader(Exchange.BREADCRUMB_ID));
    }

    @Test
    public void testOnCompletionUseOriginalMessageContinuesTheBreadcrumbSetByTheRoute() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:completion");
        mock.expectedMessageCount(1);

        template.send("direct:completionOverride", e -> e.getIn().setBody("Hello"));

        assertMockEndpointsSatisfied();
        assertEquals("custom", mock.getReceivedExchanges().get(0).getIn().getHeader(Exchange.BREADCRUMB_ID));
    }

    @Test
    public void testNothingIsKeptWhenBreadcrumbIsDisabled() throws Exception {
        try (CamelContext disabled = new DefaultCamelContext()) {
            disabled.setUseBreadcrumb(false);
            disabled.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start")
                            .setHeader(Exchange.BREADCRUMB_ID, constant("custom")).to("mock:set")
                            .removeHeaders("*").to("mock:removed");
                }
            });
            disabled.start();

            MockEndpoint set = disabled.getEndpoint("mock:set", MockEndpoint.class);
            MockEndpoint removed = disabled.getEndpoint("mock:removed", MockEndpoint.class);
            set.expectedMessageCount(1);
            removed.expectedMessageCount(1);

            try (ProducerTemplate producer = disabled.createProducerTemplate()) {
                producer.sendBody("direct:start", "Hello");
            }

            MockEndpoint.assertIsSatisfied(disabled);
            // a header of the route is still read, but it is not kept
            assertEquals("custom", ExchangeHelper.getBreadcrumbId(set.getReceivedExchanges().get(0)));
            assertNull(ExchangeHelper.getBreadcrumbId(removed.getReceivedExchanges().get(0)));
            assertNull(removed.getReceivedExchanges().get(0).getProperty(ExchangePropertyKey.BREADCRUMB_ID));
        }
    }

    private Exchange sendAndReceive(String uri, String mockUri, String breadcrumb) throws Exception {
        MockEndpoint mock = getMockEndpoint(mockUri);
        mock.expectedMessageCount(1);

        template.send(uri, e -> {
            e.getIn().setBody("Hello");
            if (breadcrumb != null) {
                e.getIn().setHeader(Exchange.BREADCRUMB_ID, breadcrumb);
            }
        });

        assertMockEndpointsSatisfied();
        return mock.getReceivedExchanges().get(0);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                onException(IllegalStateException.class).handled(true).useOriginalMessage()
                        .to("mock:handled");

                from("direct:plain").to("mock:plain");

                from("direct:removed").removeHeaders("*").to("mock:removed");

                from("direct:override").setHeader(Exchange.BREADCRUMB_ID, constant("custom")).to("mock:override");

                from("direct:overrideRemoved")
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"))
                        .removeHeaders("*").to("mock:overrideRemoved");

                from("direct:overrideRemovedByName")
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"))
                        .removeHeader(Exchange.BREADCRUMB_ID).to("mock:overrideRemovedByName");

                from("direct:overrideRemovedByProcessor")
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"))
                        .process(e -> {
                            e.setProperty("read", ExchangeHelper.getBreadcrumbId(e));
                            e.getIn().removeHeader(Exchange.BREADCRUMB_ID);
                        })
                        .to("mock:overrideRemovedByProcessor");

                from("direct:otherRemoved")
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"))
                        .removeHeaders("foo*")
                        .process(e -> {
                            e.setProperty("read", ExchangeHelper.getBreadcrumbId(e));
                            e.getIn().removeHeader(Exchange.BREADCRUMB_ID);
                        })
                        .to("mock:otherRemoved");

                from("direct:poll")
                        .removeHeaders("*")
                        .pollEnrich().constant("seda:polled").variableReceive("polled").timeout(10000)
                        .to("mock:poll");

                from("direct:overrideSplit")
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"))
                        .removeHeaders("*")
                        .split(body().tokenize(",")).to("mock:overrideSplit");

                from("direct:fail")
                        .setHeader("foo", constant("bar"))
                        .throwException(new IllegalStateException("Forced"));

                from("direct:failOverride")
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"))
                        .throwException(new IllegalStateException("Forced"));

                from("direct:dead")
                        .errorHandler(deadLetterChannel("mock:dead").useOriginalMessage())
                        .setHeader("foo", constant("bar"))
                        .throwException(new IllegalArgumentException("Forced"));

                from("direct:split")
                        .removeHeaders("*")
                        .split(body().tokenize(",")).to("mock:split");

                from("direct:fresh")
                        .removeHeader(Exchange.BREADCRUMB_ID)
                        .removeProperty(Exchange.BREADCRUMB_ID_PROPERTY)
                        .split(body().tokenize(",")).to("mock:fresh");

                from("direct:splitMessages")
                        .split(body()).to("mock:splitMessages");

                from("direct:completion")
                        .onCompletion().useOriginalMessage().to("mock:completion").end()
                        .setHeader("foo", constant("bar"));

                from("direct:completionOverride")
                        .onCompletion().useOriginalMessage().to("mock:completion").end()
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"));
            }
        };
    }
}
