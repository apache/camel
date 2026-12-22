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
package org.apache.camel.component.rocketmq.reply;

import java.lang.reflect.Field;

import org.apache.camel.CamelContext;
import org.apache.camel.component.rocketmq.RocketMQEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.rocketmq.acl.common.AclClientRPCHook;
import org.apache.rocketmq.client.AccessChannel;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.impl.consumer.DefaultMQPushConsumerImpl;
import org.apache.rocketmq.remoting.RPCHook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The consumer of replyToTopic uses the ACL credentials, the namespace, the access channel and the trace setting of the
 * endpoint, like the producer that sends the request. The consumer is created but not started (that needs a broker).
 */
public class RocketMQReplyManagerConsumerTest {

    private CamelContext context;
    private DefaultMQPushConsumer consumer;

    @BeforeEach
    public void setUp() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    public void tearDown() {
        if (consumer != null) {
            consumer.shutdown();
        }
        context.stop();
    }

    @Test
    public void testReplyConsumerUsesEndpointSettings() throws Exception {
        RocketMQEndpoint endpoint = context.getEndpoint("rocketmq:REQUEST_TOPIC?producerGroup=p1"
                                                        + "&replyToTopic=REPLY_TOPIC&replyToConsumerGroup=replyGroup"
                                                        + "&namesrvAddr=host1:9876&namespace=myns&enableTrace=true"
                                                        + "&accessChannel=CLOUD&accessKey=myAccessKey&secretKey=mySecretKey",
                RocketMQEndpoint.class);

        consumer = createConsumer(endpoint);

        assertEquals("host1:9876", consumer.getNamesrvAddr());
        assertEquals("myns", consumer.getNamespaceV2());
        assertTrue(consumer.isEnableTrace());
        assertEquals(AccessChannel.CLOUD, consumer.getAccessChannel());
        // with namespaceV2 the RocketMQ client sends the namespace with each request, the topic name stays as is
        assertTrue(consumer.getDefaultMQPushConsumerImpl().getSubscriptionInner().containsKey("REPLY_TOPIC"));
        AclClientRPCHook hook = assertInstanceOf(AclClientRPCHook.class, rpcHook(consumer));
        assertEquals("myAccessKey", hook.getSessionCredentials().getAccessKey());
        assertEquals("mySecretKey", hook.getSessionCredentials().getSecretKey());
    }

    @Test
    public void testReplyConsumerWithDefaults() throws Exception {
        RocketMQEndpoint endpoint = context.getEndpoint("rocketmq:REQUEST_TOPIC?producerGroup=p1"
                                                        + "&replyToTopic=REPLY_TOPIC&replyToConsumerGroup=replyGroup",
                RocketMQEndpoint.class);

        consumer = createConsumer(endpoint);

        assertEquals("replyGroup", consumer.getConsumerGroup());
        assertNull(consumer.getNamespaceV2());
        assertFalse(consumer.isEnableTrace());
        assertEquals(AccessChannel.LOCAL, consumer.getAccessChannel());
        assertTrue(consumer.getDefaultMQPushConsumerImpl().getSubscriptionInner().containsKey("REPLY_TOPIC"));
        assertNull(rpcHook(consumer));
    }

    private DefaultMQPushConsumer createConsumer(RocketMQEndpoint endpoint) throws Exception {
        RocketMQReplyManagerSupport replyManager = new RocketMQReplyManagerSupport(context);
        replyManager.setEndpoint(endpoint);
        return replyManager.createConsumer();
    }

    private static RPCHook rpcHook(DefaultMQPushConsumer consumer) throws Exception {
        // the RocketMQ client has no getter of the RPC hook of the consumer
        Field field = DefaultMQPushConsumerImpl.class.getDeclaredField("rpcHook");
        field.setAccessible(true);
        return (RPCHook) field.get(consumer.getDefaultMQPushConsumerImpl());
    }
}
