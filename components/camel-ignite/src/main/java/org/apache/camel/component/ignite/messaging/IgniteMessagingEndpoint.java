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
package org.apache.camel.component.ignite.messaging;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.ignite.AbstractIgniteEndpoint;
import org.apache.camel.component.ignite.ClusterGroupExpression;
import org.apache.camel.component.ignite.IgniteConstants;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.ignite.Ignite;
import org.apache.ignite.IgniteMessaging;

import static org.apache.camel.component.ignite.IgniteConstants.SCHEME_MESSAGING;

/**
 * Send and receive messages from an <a href="https://apacheignite.readme.io/docs/messaging">Ignite topic</a>.
 *
 * This endpoint supports producers (to send messages) and consumers (to receive messages).
 */
@UriEndpoint(firstVersion = "2.17.0", scheme = SCHEME_MESSAGING, title = "Ignite Messaging",
             syntax = "ignite-messaging:topic", category = { Category.MESSAGING }, headersClass = IgniteConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.UNKNOWN,
                                   description = "The message as it was sent to the topic, with the topic in the"
                                                 + " CamelIgniteMessagingTopic header and the ID of the node that sent it in"
                                                 + " CamelIgniteMessagingUUID"),
           producerIn = @BodyType(value = {
                   Carrier.TEXT, Carrier.BYTES, Carrier.VALUE, Carrier.MAP, Carrier.LIST, Carrier.POJO },
                                  description = "The message to send, as the object: it must be serializable for the other"
                                                + " nodes, so a stream is not read. In UNORDERED mode a Collection is one message"
                                                + " per element, unless treatCollectionsAsCacheObjects=true. No body fails. The"
                                                + " topic is the CamelIgniteMessagingTopic header, or else the endpoint topic"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = @BodyType.When(option = "propagateIncomingBodyIfNoReturnValue", value = "false",
                                                             carriers = Carrier.NULL)))
public class IgniteMessagingEndpoint extends AbstractIgniteEndpoint {

    @UriPath
    @Metadata(required = true,
              description = "The Ignite topic to send messages to, or to receive messages from. The"
                            + " CamelIgniteMessagingTopic header overrides it for the producer.")
    private String topic;

    @UriParam(label = "common",
              description = "A ClusterGroupExpression that returns the ClusterGroup whose nodes the producer sends"
                            + " the messages to (Ignite.message(ClusterGroup)). By default all nodes of the cluster."
                            + " The consumer listens on the local node (IgniteMessaging.localListen), and receives"
                            + " the messages of the topic from any node.")
    private ClusterGroupExpression clusterGroupExpression;

    @UriParam(label = "producer", defaultValue = "UNORDERED",
              description = "How the producer sends: UNORDERED with IgniteMessaging.send, or ORDERED with"
                            + " IgniteMessaging.sendOrdered, which delivers the messages of the topic in the order"
                            + " they were sent and needs the timeout option. Ignite does not allow ordered and"
                            + " unordered messages on the same topic.")
    private IgniteMessagingSendMode sendMode = IgniteMessagingSendMode.UNORDERED;

    @UriParam(label = "producer",
              description = "For the ORDERED send mode, how long in milliseconds a message that arrives out of order"
                            + " waits for the messages ordered ahead of it; when it expires, the missing messages are"
                            + " skipped. 0 uses the networkTimeout of the IgniteConfiguration. Required with ORDERED,"
                            + " not used with UNORDERED.")
    private Long timeout;

    public IgniteMessagingEndpoint(String endpointUri, String remaining, Map<String, Object> parameters,
                                   IgniteMessagingComponent igniteComponent) {
        super(endpointUri, igniteComponent);
        topic = remaining;
    }

    @Override
    public Producer createProducer() throws Exception {
        // Validate options.
        if (topic == null) {
            throw new IllegalStateException("Cannot initialize an Ignite Messaging Producer with a null topic.");
        }

        if (sendMode == IgniteMessagingSendMode.ORDERED && timeout == null) {
            throw new IllegalStateException(
                    "Cannot initialize an Ignite Messaging Producer in ORDERED send mode without a timeout.");
        }

        // Initialize the Producer.
        IgniteMessaging messaging = createIgniteMessaging();
        return new IgniteMessagingProducer(this, igniteComponent().getIgnite(), messaging);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        // Validate options.
        if (topic == null) {
            throw new IllegalStateException("Cannot initialize an Ignite Messaging Consumer with a null topic.");
        }

        // Initialize the Consumer.
        IgniteMessaging messaging = createIgniteMessaging();
        IgniteMessagingConsumer consumer = new IgniteMessagingConsumer(this, processor, messaging);
        configureConsumer(consumer);
        return consumer;
    }

    private IgniteMessaging createIgniteMessaging() {
        Ignite ignite = ignite();
        return clusterGroupExpression == null
                ? ignite.message() : ignite.message(clusterGroupExpression.getClusterGroup(ignite));
    }

    public String getTopic() {
        return topic;
    }

    /**
     * The Ignite topic to send messages to, or to receive messages from. The CamelIgniteMessagingTopic header overrides
     * it for the producer.
     */
    public void setTopic(String topic) {
        this.topic = topic;
    }

    public ClusterGroupExpression getClusterGroupExpression() {
        return clusterGroupExpression;
    }

    /**
     * A ClusterGroupExpression that returns the ClusterGroup whose nodes the producer sends the messages to
     * (Ignite.message(ClusterGroup)). By default all nodes of the cluster. The consumer listens on the local node
     * (IgniteMessaging.localListen), and receives the messages of the topic from any node.
     */
    public void setClusterGroupExpression(ClusterGroupExpression clusterGroupExpression) {
        this.clusterGroupExpression = clusterGroupExpression;
    }

    public Long getTimeout() {
        return timeout;
    }

    /**
     * For the ORDERED send mode, how long in milliseconds a message that arrives out of order waits for the messages
     * ordered ahead of it; when it expires, the missing messages are skipped. 0 uses the networkTimeout of the
     * IgniteConfiguration. Required with ORDERED, not used with UNORDERED.
     */
    public void setTimeout(Long timeout) {
        this.timeout = timeout;
    }

    public IgniteMessagingSendMode getSendMode() {
        return sendMode;
    }

    /**
     * How the producer sends: UNORDERED with IgniteMessaging.send, or ORDERED with IgniteMessaging.sendOrdered, which
     * delivers the messages of the topic in the order they were sent and needs the timeout option. Ignite does not
     * allow ordered and unordered messages on the same topic.
     */
    public void setSendMode(IgniteMessagingSendMode sendMode) {
        this.sendMode = sendMode;
    }

}
