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

import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.sjms.support.JmsTestSupport;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.sjms.batch.BatchTestHelper.assertBatchSizesInOrder;
import static org.awaitility.Awaitility.await;

public class BatchConsumerIntervalTest extends JmsTestSupport {

    private static final int BATCH_INTERVAL = 6000;
    private static final String SJMS_FROMF_URI = "%s?batching=true&batchSize=100&batchInterval=" + BATCH_INTERVAL;
    private static final String SJMS_QUEUE_NAME
            = "sjms:queue:batch.consumer.queue.BatchConsumerIntervalTest";
    private static final String MOCK_RESULT = "mock:result";

    @Test
    public void testBatchConsumerIntervalOneBatch() throws Exception {
        MockEndpoint mock = getMockEndpoint(MOCK_RESULT);
        mock.expectedMessageCount(1);

        // the messages are sent without delay, so that they arrive well within the interval, even on a slow machine
        for (int i = 0; i < 3; i++) {
            template.sendBody(SJMS_QUEUE_NAME, "Message");
        }

        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
        assertBatchSizesInOrder(mock, 3);
    }

    @Test
    public void testBatchConsumerIntervalMultipleBatches() throws Exception {
        MockEndpoint mock = getMockEndpoint(MOCK_RESULT);
        mock.expectedMessageCount(3);

        // a message is sent only once the batch of the previous one is dispatched, so that the messages cannot share a
        // batch, whatever the speed of the machine
        for (int i = 1; i <= 3; i++) {
            template.sendBody(SJMS_QUEUE_NAME, "Message");
            int expected = i;
            await().atMost(30, TimeUnit.SECONDS).until(() -> mock.getReceivedCounter() >= expected);
        }

        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
        assertBatchSizesInOrder(mock, 1, 1, 1);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                fromF(SJMS_FROMF_URI, SJMS_QUEUE_NAME)
                        .to(MOCK_RESULT);
            }
        };
    }
}
