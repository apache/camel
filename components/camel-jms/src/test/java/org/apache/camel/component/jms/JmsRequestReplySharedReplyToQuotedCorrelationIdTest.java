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
package org.apache.camel.component.jms;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Request/reply over a shared reply queue, where the correlation id of a request, such as a business key taken from the
 * incoming message, contains a single quote.
 */
public class JmsRequestReplySharedReplyToQuotedCorrelationIdTest extends AbstractJMSTest {

    private static final String QUEUE = "JmsRequestReplySharedReplyToQuotedCorrelationIdTest";

    @Order(2)
    @RegisterExtension
    public static CamelContextExtension camelContextExtension = new DefaultCamelContextExtension();
    protected CamelContext context;
    protected ProducerTemplate template;
    protected ConsumerTemplate consumer;

    @Test
    public void replyIsReceivedWhenIncomingCorrelationIdContainsSingleQuote() {
        String reply = template.requestBodyAndHeader("activemq:queue:" + QUEUE, "A", "JMSCorrelationID", "O'Brien-42",
                String.class);

        assertEquals("Hello A", reply);
    }

    @Test
    public void otherRequestsKeepReceivingRepliesMeanwhile() throws Exception {
        String uri = "activemq:queue:" + QUEUE + ".manual?replyTo=" + QUEUE + ".manualReply&replyToType=Shared";
        CompletableFuture<String> quoted
                = template.asyncRequestBodyAndHeader(uri, "B", "JMSCorrelationID", "O'Brien-43", String.class);
        CompletableFuture<String> plain
                = template.asyncRequestBodyAndHeader(uri, "C", "JMSCorrelationID", "Smith-44", String.class);

        // no route consumes these requests: the test replies to them itself, once both are waiting for their reply
        assertNotNull(consumer.receiveBody("activemq:queue:" + QUEUE + ".manual", 10000));
        assertNotNull(consumer.receiveBody("activemq:queue:" + QUEUE + ".manual", 10000));

        // the request with the plain correlation id gets its reply while the other one is still waiting
        template.sendBodyAndHeader("activemq:queue:" + QUEUE + ".manualReply", "Hello C", "JMSCorrelationID", "Smith-44");
        assertEquals("Hello C", plain.get(30, TimeUnit.SECONDS));

        template.sendBodyAndHeader("activemq:queue:" + QUEUE + ".manualReply", "Hello B", "JMSCorrelationID", "O'Brien-43");
        assertEquals("Hello B", quoted.get(30, TimeUnit.SECONDS));
    }

    @Override
    protected String getComponentName() {
        return "activemq";
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // passes the request on, with the correlation id of the incoming message, over a shared reply queue
                from("activemq:queue:" + QUEUE)
                        .to("activemq:queue:" + QUEUE + ".backend?replyTo=" + QUEUE + ".reply&replyToType=Shared");

                from("activemq:queue:" + QUEUE + ".backend")
                        .transform(body().prepend("Hello "));
            }
        };
    }

    @Override
    public CamelContextExtension getCamelContextExtension() {
        return camelContextExtension;
    }

    @BeforeEach
    void setUpRequirements() {
        context = camelContextExtension.getContext();
        template = camelContextExtension.getProducerTemplate();
        consumer = camelContextExtension.getConsumerTemplate();
    }
}
