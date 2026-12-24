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
package org.apache.camel.component.atom;

import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.ScheduledPollConsumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class AtomConsumerDelayTest {

    private CamelContext context;

    @BeforeEach
    public void setup() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    public void teardown() {
        context.stop();
    }

    private ScheduledPollConsumer createConsumer(String uri) throws Exception {
        AtomEndpoint endpoint = context.getEndpoint(uri, AtomEndpoint.class);
        return (ScheduledPollConsumer) endpoint.createConsumer(exchange -> {
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    public void defaultDelayIsSixtySeconds(boolean splitEntries) throws Exception {
        ScheduledPollConsumer consumer
                = createConsumer("atom:file:src/test/data/feed.atom?splitEntries=" + splitEntries);

        assertEquals(60000, consumer.getDelay());
        assertEquals(TimeUnit.MILLISECONDS, consumer.getTimeUnit());
        assertEquals(60000, ((AtomEndpoint) consumer.getEndpoint()).getDefaultDelay());
    }

    @Test
    public void defaultDelayInOtherTimeUnit() throws Exception {
        ScheduledPollConsumer consumer = createConsumer("atom:file:src/test/data/feed.atom?timeUnit=SECONDS");

        assertEquals(60, consumer.getDelay());
        assertEquals(TimeUnit.SECONDS, consumer.getTimeUnit());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    public void configuredDelay(boolean splitEntries) throws Exception {
        ScheduledPollConsumer consumer
                = createConsumer("atom:file:src/test/data/feed.atom?delay=2000&splitEntries=" + splitEntries);

        assertEquals(2000, consumer.getDelay());
    }
}
