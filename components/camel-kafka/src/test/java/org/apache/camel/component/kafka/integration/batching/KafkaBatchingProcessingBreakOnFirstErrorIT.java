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

package org.apache.camel.component.kafka.integration.batching;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.kafka.integration.common.KafkaTestUtil;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With breakOnFirstError in batching mode with auto commit, a failed batch is not committed: the consumer reconnects
 * and consumes the whole batch again (CAMEL-28300).
 */
public class KafkaBatchingProcessingBreakOnFirstErrorIT extends BatchingProcessingITSupport {
    private static final Logger LOG = LoggerFactory.getLogger(KafkaBatchingProcessingBreakOnFirstErrorIT.class);

    public static final String TOPIC = "testBatchingProcessingBreakOnFirstError";

    // message-3 fails on its first attempt only
    private final AtomicInteger attemptsWithMessage3 = new AtomicInteger();
    private final Set<String> processed = ConcurrentHashMap.newKeySet();

    @AfterEach
    public void after() {
        cleanupKafka(TOPIC);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        String from = "kafka:" + TOPIC
                      + "?groupId=KafkaBatchingProcessingBreakOnFirstErrorIT"
                      + "&pollTimeoutMs=1000"
                      + "&batching=true"
                      + "&maxPollRecords=10"
                      + "&autoOffsetReset=earliest"
                      + "&breakOnFirstError=true"
                      + "&autoCommitEnable=true"; // Explicitly test auto commit mode

        return new RouteBuilder() {

            @Override
            public void configure() {

                from(from).routeId("batching").process(e -> {
                    // The received records are stored as exchanges in a list. This gets the list of those exchanges
                    final List<?> exchanges = e.getMessage().getBody(List.class);

                    // Ensure we are actually receiving what we are asking for
                    if (exchanges == null || exchanges.isEmpty()) {
                        return;
                    }

                    for (Object o : exchanges) {
                        if (o instanceof Exchange exchange) {
                            String body = exchange.getMessage().getBody(String.class);
                            LOG.info("Processing exchange with body {}", body);

                            if ("message-3".equals(body) && attemptsWithMessage3.incrementAndGet() == 1) {
                                throw new RuntimeException("ERROR TRIGGERED BY TEST for breakOnFirstError in batching mode");
                            }
                        }
                    }
                    for (Object o : exchanges) {
                        if (o instanceof Exchange exchange) {
                            processed.add(exchange.getMessage().getBody(String.class));
                        }
                    }
                }).to(KafkaTestUtil.MOCK_RESULT);
            }
        };
    }

    @Test
    public void kafkaBreakOnFirstErrorInBatchingModeConsumesTheFailedBatchAgain() throws Exception {
        // Send 6 messages where message-3 fails on its first attempt
        sendRecords(0, 6, TOPIC);

        // The failed batch is not committed, so the consumer reconnects and consumes it again from its first record
        Awaitility.await()
                .atMost(20, TimeUnit.SECONDS)
                .until(() -> processed.size() == 6);

        assertTrue(attemptsWithMessage3.get() >= 2, "The batch with message-3 should be consumed again");
        for (int i = 0; i < 6; i++) {
            assertTrue(processed.contains("message-" + i), "message-" + i + " should be processed");
        }

        // The messages sent after the failure are processed as well
        sendRecords(10, 13, TOPIC); // message-10, message-11, message-12
        Awaitility.await()
                .atMost(15, TimeUnit.SECONDS)
                .until(() -> processed.size() == 9);

        assertEquals(9, processed.size());
    }
}
