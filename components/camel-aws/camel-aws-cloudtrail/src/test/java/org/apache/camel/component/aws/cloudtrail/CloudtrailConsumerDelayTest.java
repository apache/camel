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
package org.apache.camel.component.aws.cloudtrail;

import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.ScheduledPollConsumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.cloudtrail.CloudTrailClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

public class CloudtrailConsumerDelayTest {

    private CamelContext context;

    @BeforeEach
    public void setup() {
        context = new DefaultCamelContext();
        context.getRegistry().bind("client", mock(CloudTrailClient.class));
        context.start();
    }

    @AfterEach
    public void teardown() {
        context.stop();
    }

    private ScheduledPollConsumer createConsumer(String uri) throws Exception {
        CloudtrailEndpoint endpoint = context.getEndpoint(uri, CloudtrailEndpoint.class);
        Consumer consumer = endpoint.createConsumer(exchange -> {
        });
        return (ScheduledPollConsumer) consumer;
    }

    @Test
    public void defaultDelayIsFiveSeconds() throws Exception {
        ScheduledPollConsumer consumer = createConsumer("aws-cloudtrail:test?cloudTrailClient=#client");

        assertEquals(5000, consumer.getDelay());
        assertEquals(TimeUnit.MILLISECONDS, consumer.getTimeUnit());
        assertEquals(5000, ((CloudtrailEndpoint) consumer.getEndpoint()).getDefaultDelay());
    }

    @Test
    public void defaultDelayInOtherTimeUnit() throws Exception {
        ScheduledPollConsumer consumer = createConsumer("aws-cloudtrail:test?cloudTrailClient=#client&timeUnit=SECONDS");

        assertEquals(5, consumer.getDelay());
        assertEquals(TimeUnit.SECONDS, consumer.getTimeUnit());
    }

    @Test
    public void delayCanBeSet() throws Exception {
        ScheduledPollConsumer consumer = createConsumer("aws-cloudtrail:test?cloudTrailClient=#client&delay=500");

        assertEquals(500, consumer.getDelay());
        assertEquals(500, ((CloudtrailEndpoint) consumer.getEndpoint()).getDelay());
    }
}
