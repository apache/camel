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
package org.apache.camel.component.sjms.consumer;

import jakarta.jms.DeliveryMode;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.sjms.support.JmsTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * replyToDeliveryPersistent=false sends the replies of the consumer with the NON_PERSISTENT delivery mode.
 */
class InOutConsumerReplyToDeliveryPersistentTest extends JmsTestSupport {

    private static final String DEFAULT_QUEUE = "sjms:queue:reply.default.InOutConsumerReplyToDeliveryPersistentTest";
    private static final String NON_PERSISTENT_QUEUE
            = "sjms:queue:reply.nonpersistent.InOutConsumerReplyToDeliveryPersistentTest";
    private static final String EXPLICIT_QOS_QUEUE
            = "sjms:queue:reply.explicitqos.InOutConsumerReplyToDeliveryPersistentTest";
    private static final String NON_PERSISTENT_ENDPOINT_QUEUE
            = "sjms:queue:reply.nonpersistentendpoint.InOutConsumerReplyToDeliveryPersistentTest";

    @Test
    void replyIsPersistentByDefault() {
        assertEquals(DeliveryMode.PERSISTENT, replyDeliveryMode(DEFAULT_QUEUE));
    }

    @Test
    void replyIsNonPersistentWithReplyToDeliveryPersistentFalse() {
        assertEquals(DeliveryMode.NON_PERSISTENT, replyDeliveryMode(NON_PERSISTENT_QUEUE));
    }

    @Test
    void replyIsNonPersistentWithReplyToDeliveryPersistentFalseAndExplicitQos() {
        assertEquals(DeliveryMode.NON_PERSISTENT, replyDeliveryMode(EXPLICIT_QOS_QUEUE));
    }

    @Test
    void replyUsesDeliveryPersistentOfTheEndpointWhenReplyToDeliveryPersistentIsTrue() {
        assertEquals(DeliveryMode.NON_PERSISTENT, replyDeliveryMode(NON_PERSISTENT_ENDPOINT_QUEUE));
    }

    private int replyDeliveryMode(String uri) {
        Exchange out = template.request(uri, e -> e.getIn().setBody("Hello World"));
        assertEquals("Bye World", out.getMessage().getBody(String.class));
        return out.getMessage().getHeader("JMSDeliveryMode", Integer.class);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from(DEFAULT_QUEUE).transform().constant("Bye World");

                from(NON_PERSISTENT_QUEUE + "?replyToDeliveryPersistent=false").transform().constant("Bye World");

                // explicit QoS: the template sends the reply with its own delivery mode
                from(EXPLICIT_QOS_QUEUE + "?replyToDeliveryPersistent=false&deliveryMode=2&priority=6")
                        .transform().constant("Bye World");

                from(NON_PERSISTENT_ENDPOINT_QUEUE + "?deliveryPersistent=false").transform().constant("Bye World");
            }
        };
    }
}
