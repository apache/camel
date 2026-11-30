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
package org.apache.camel.component.seda;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

/**
 * Regression test for CAMEL-27776: a message buffered in a seda queue before its consumer starts must not be lost when
 * the producer route that sent it is stopped before the consumer starts.
 * <p>
 * Root cause: {@link SedaComponent#onShutdownEndpoint(SedaEndpoint)} released the {@link QueueReference} from the
 * component's queue map even when the queue still held messages. When the consumer route started later,
 * {@link SedaEndpoint#registerQueueIfStale()} found no reference in the map and created a brand-new, empty queue —
 * silently discarding the buffered messages.
 * <p>
 * Fix: retain the {@link QueueReference} as long as {@link java.util.concurrent.BlockingQueue#isEmpty()} returns
 * {@code false}.
 */
class SedaMessageSentBeforeConsumerStartsTest extends ContextTestSupport {

    /**
     * Producer route is started, sends a message to seda:queue, then is stopped — triggering
     * {@link SedaComponent#onShutdownEndpoint} with no active consumer. The consumer route then starts and must receive
     * the previously buffered message.
     */
    @Test
    void testMessageBufferedByProducerRouteBeforeConsumerStartIsNotLost() throws Exception {
        context.getRouteController().startRoute("producer");

        template.sendBody("direct:start", "buffered-message");

        // stop the producer route: onShutdownEndpoint fires for seda:queue with no active consumer;
        // the bug would remove the QueueReference from the component map here, losing the message
        context.getRouteController().stopRoute("producer");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("buffered-message");

        // with the bug, startRoute creates a fresh empty queue for seda:queue — message is lost
        context.getRouteController().startRoute("consumer");

        mock.assertIsSatisfied();
    }

    /**
     * Same scenario with multiple messages buffered before the consumer starts.
     */
    @Test
    void testMultipleMessagesBufferedBeforeConsumerStartAreNotLost() throws Exception {
        context.getRouteController().startRoute("producer");

        template.sendBody("direct:start", "first");
        template.sendBody("direct:start", "second");
        template.sendBody("direct:start", "third");

        context.getRouteController().stopRoute("producer");

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("first", "second", "third");

        context.getRouteController().startRoute("consumer");

        mock.assertIsSatisfied();
    }

    /**
     * ProducerTemplate variant: a message sent directly via {@link ProducerTemplate} to {@code seda:queue} and then the
     * template is closed, triggering {@link SedaComponent#onShutdownEndpoint} with no active consumer. The consumer
     * route then starts and must receive the buffered message. This is the path that
     * {@code MasterRoutePolicyRouteLifecycleTest} exercises.
     */
    @Test
    void testMessageSentViaProducerTemplateBeforeConsumerStartIsNotLost() throws Exception {
        try (ProducerTemplate producerTemplate = context.createProducerTemplate()) {
            producerTemplate.sendBody("seda:queue", "template-message");
            // closing the template shuts down its producer for seda:queue, triggering onShutdownEndpoint
        }

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("template-message");

        // with the bug, startRoute creates a fresh empty queue — message is lost
        context.getRouteController().startRoute("consumer");

        mock.assertIsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // producer route: feeds seda:queue — not started at context start
                from("direct:start").routeId("producer").autoStartup(false).to("seda:queue");

                // consumer route: drains seda:queue — not started at context start
                from("seda:queue").routeId("consumer").autoStartup(false).to("mock:result");
            }
        };
    }
}
