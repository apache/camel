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
package org.apache.camel.component.sjms.producer;

import java.util.concurrent.atomic.AtomicReference;

import jakarta.jms.Destination;
import jakarta.jms.JMSException;
import jakarta.jms.MessageConsumer;
import jakarta.jms.MessageProducer;
import jakarta.jms.TemporaryQueue;
import jakarta.jms.TextMessage;

import org.apache.camel.Producer;
import org.apache.camel.component.sjms.SjmsEndpoint;
import org.apache.camel.component.sjms.support.JmsTestSupport;
import org.apache.camel.support.service.ServiceHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * replyToType=Temporary together with replyTo fails when the producer starts, and without replyTo a temporary queue is
 * used whatever replyToType says.
 */
public class InOutReplyToTypeTest extends JmsTestSupport {

    private static final String QUEUE_NAME = "in.out.queue.producer.test.request.InOutReplyToTypeTest";

    @Test
    public void testTemporaryWithReplyToFailsOnStart() throws Exception {
        SjmsEndpoint endpoint = context.getEndpoint(
                "sjms:queue:" + QUEUE_NAME + "?replyTo=" + QUEUE_NAME + ".reply1&replyToType=Temporary", SjmsEndpoint.class);
        Producer producer = endpoint.createProducer();
        try {
            IllegalArgumentException e
                    = assertThrows(IllegalArgumentException.class, () -> ServiceHelper.startService(producer));
            assertTrue(e.getMessage().contains("ReplyToType Temporary is not supported when replyTo"), e.getMessage());
        } finally {
            ServiceHelper.stopService(producer);
        }
    }

    @Test
    public void testExclusiveWithReplyToStarts() throws Exception {
        SjmsEndpoint endpoint = context.getEndpoint(
                "sjms:queue:" + QUEUE_NAME + "?replyTo=" + QUEUE_NAME + ".reply2&replyToType=Exclusive", SjmsEndpoint.class);
        Producer producer = endpoint.createProducer();
        try {
            ServiceHelper.startService(producer);
            assertTrue(ServiceHelper.isStarted(producer));
        } finally {
            ServiceHelper.stopService(producer);
        }
    }

    @Test
    public void testReplyToWithoutReplyToTypeStarts() throws Exception {
        SjmsEndpoint endpoint = context.getEndpoint(
                "sjms:queue:" + QUEUE_NAME + "?replyTo=" + QUEUE_NAME + ".reply3", SjmsEndpoint.class);
        Producer producer = endpoint.createProducer();
        try {
            ServiceHelper.startService(producer);
            assertTrue(ServiceHelper.isStarted(producer));
        } finally {
            ServiceHelper.stopService(producer);
        }
    }

    @Test
    public void testExclusiveWithoutReplyToUsesTemporaryQueue() throws Exception {
        String queue = QUEUE_NAME + ".temp";
        AtomicReference<Destination> replyTo = new AtomicReference<>();
        MessageConsumer mc = createQueueConsumer(queue);
        try {
            mc.setMessageListener(message -> {
                try {
                    replyTo.set(message.getJMSReplyTo());
                    TextMessage response = getSession().createTextMessage("Bye " + ((TextMessage) message).getText());
                    response.setJMSCorrelationID(message.getJMSCorrelationID());
                    MessageProducer mp = getSession().createProducer(message.getJMSReplyTo());
                    mp.send(response);
                    mp.close();
                } catch (JMSException e) {
                    throw new IllegalStateException(e);
                }
            });

            Object reply = template.requestBody("sjms:queue:" + queue + "?exchangePattern=InOut&replyToType=Exclusive",
                    "World");
            assertEquals("Bye World", reply);
            assertNotNull(replyTo.get());
            assertInstanceOf(TemporaryQueue.class, replyTo.get());
        } finally {
            mc.close();
        }
    }
}
