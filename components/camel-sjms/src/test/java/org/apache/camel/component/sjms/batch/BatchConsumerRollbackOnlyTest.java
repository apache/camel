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
package org.apache.camel.component.sjms.batch;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.sjms.support.JmsTestSupport;
import org.junit.jupiter.api.Test;

import static java.lang.String.format;
import static org.apache.camel.component.sjms.batch.BatchTestHelper.BATCH_ROUTEBUILDER_MOCK_FINISH;
import static org.apache.camel.component.sjms.batch.BatchTestHelper.BATCH_ROUTEBUILDER_MOCK_START;
import static org.apache.camel.component.sjms.batch.BatchTestHelper.assertBatchRedelivered;
import static org.apache.camel.component.sjms.batch.BatchTestHelper.assertBatchSizesInOrder;
import static org.apache.camel.component.sjms.batch.BatchTestHelper.createBatchRoute;
import static org.apache.camel.component.sjms.batch.BatchTestHelper.getBatchBodiesAsString;
import static org.apache.camel.component.sjms.batch.BatchTestHelper.sendMessages;
import static org.apache.camel.component.sjms.batch.BatchTestHelper.sendMessagesWithText;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class BatchConsumerRollbackOnlyTest extends JmsTestSupport {

    private static final String QUEUE_NAME_TEMPLATE = "batch.consumer.%s.BatchConsumerRollbackOnlyTest";
    private static final String ROUTE_ID_AUTO_ACK = "auto-ack";
    private static final String ROUTE_ID_SESSION_TX = "session-tx";
    private static final String ROUTE_ID_CLIENT_ACK = "client-ack";
    private static final String MESSAGE_TEXT = "Message %d";
    // the batches of these tests are complete by size: a short interval would dispatch a partial batch on a slow machine
    private static final int LONG_BATCH_INTERVAL = 60000;

    @Test
    public void testRollbackAutoAcknowledge() throws Exception {
        MockEndpoint mockStart = getMockEndpoint(format(BATCH_ROUTEBUILDER_MOCK_START, ROUTE_ID_AUTO_ACK));
        mockStart.expectedMessageCount(1);

        MockEndpoint mockFinish = getMockEndpoint(format(BATCH_ROUTEBUILDER_MOCK_FINISH, ROUTE_ID_AUTO_ACK));
        // With AUTO_ACKNOWLEDGE the messages in the batch will not be redelivered and reach the end of the route
        mockFinish.expectedMessageCount(0);

        sendMessages(template, format("sjms:queue:" + QUEUE_NAME_TEMPLATE, ROUTE_ID_AUTO_ACK),
                5);

        MockEndpoint.assertIsSatisfied(context);
        assertBatchSizesInOrder(mockStart, 5);
    }

    @Test
    public void testRollbackSessionTransacted() throws Exception {
        MockEndpoint mockStart = getMockEndpoint(format(BATCH_ROUTEBUILDER_MOCK_START, ROUTE_ID_SESSION_TX));
        mockStart.expectedMessageCount(2);

        MockEndpoint mockFinish = getMockEndpoint(format(BATCH_ROUTEBUILDER_MOCK_FINISH, ROUTE_ID_SESSION_TX));
        // With session transacted the messages in the batch will be redelivered and reach the end of the route
        mockFinish.expectedMessageCount(1);

        sendMessagesWithText(template, format("sjms:queue:" + QUEUE_NAME_TEMPLATE, ROUTE_ID_SESSION_TX),
                5, MESSAGE_TEXT);

        MockEndpoint.assertIsSatisfied(context);
        assertBatchSizesInOrder(mockFinish, 5);
        assertEquals(
                IntStream.rangeClosed(1, 5)
                        .mapToObj(i -> String.format(MESSAGE_TEXT, i))
                        .toList(),
                getBatchBodiesAsString(mockFinish.getExchanges().get(0)));
        assertBatchRedelivered(mockFinish.getExchanges().get(0), "Message 1", true);
    }

    @Test
    public void testRollbackClientAcknowledge() throws Exception {
        MockEndpoint mockStart = getMockEndpoint(format(BATCH_ROUTEBUILDER_MOCK_START, ROUTE_ID_CLIENT_ACK));
        mockStart.expectedMessageCount(2);

        MockEndpoint mockFinish = getMockEndpoint(format(BATCH_ROUTEBUILDER_MOCK_FINISH, ROUTE_ID_CLIENT_ACK));
        // With CLIENT_ACKNOWLEDGE the messages in the batch will be redelivered and reach the end of the route
        mockFinish.expectedMessageCount(1);

        sendMessagesWithText(template, format("sjms:queue:" + QUEUE_NAME_TEMPLATE, ROUTE_ID_CLIENT_ACK),
                5, MESSAGE_TEXT);

        MockEndpoint.assertIsSatisfied(context);
        assertBatchSizesInOrder(mockFinish, 5);
        assertEquals(
                IntStream.rangeClosed(1, 5)
                        .mapToObj(i -> String.format(MESSAGE_TEXT, i))
                        .toList(),
                getBatchBodiesAsString(mockFinish.getExchanges().get(0)));
        assertBatchRedelivered(mockFinish.getExchanges().get(0), "Message 1", true);
    }

    @Override
    protected RoutesBuilder[] createRouteBuilders() {
        return new RoutesBuilder[] {
                createBatchRoute(QUEUE_NAME_TEMPLATE, ROUTE_ID_AUTO_ACK, 5, LONG_BATCH_INTERVAL,
                        false, "AUTO_ACKNOWLEDGE", 1,
                        new MarkRollBackProcessor(), null),
                createBatchRoute(QUEUE_NAME_TEMPLATE, ROUTE_ID_SESSION_TX, 5, LONG_BATCH_INTERVAL,
                        true, null, 1,
                        new MarkRollBackProcessor(), null),
                createBatchRoute(QUEUE_NAME_TEMPLATE, ROUTE_ID_CLIENT_ACK, 5, LONG_BATCH_INTERVAL,
                        false, "CLIENT_ACKNOWLEDGE", 1,
                        new MarkRollBackProcessor(), null)
        };
    }

    private static class MarkRollBackProcessor implements Processor {
        private final AtomicInteger counter = new AtomicInteger();

        @Override
        public void process(Exchange exchange) {
            int minimumBatchAttempt = 1;
            if (counter.incrementAndGet() <= minimumBatchAttempt) {
                exchange.setRollbackOnly(true);
            }
        }
    }
}
