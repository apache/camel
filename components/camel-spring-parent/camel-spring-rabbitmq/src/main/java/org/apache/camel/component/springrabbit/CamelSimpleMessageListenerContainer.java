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
package org.apache.camel.component.springrabbit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;

public class CamelSimpleMessageListenerContainer extends SimpleMessageListenerContainer implements MessageListenerContainer {

    private static final Logger LOG = LoggerFactory.getLogger(CamelSimpleMessageListenerContainer.class);

    private final SpringRabbitMQEndpoint endpoint;

    public CamelSimpleMessageListenerContainer(SpringRabbitMQEndpoint endpoint) {
        super(endpoint.getConnectionFactory());
        this.endpoint = endpoint;
        this.setConcurrentConsumers(endpoint.getConcurrentConsumers());
        if (endpoint.getMaxConcurrentConsumers() != null) {
            this.setMaxConcurrentConsumers(endpoint.getMaxConcurrentConsumers());
        }
    }

    @Override
    public AmqpAdmin getAmqpAdmin() {
        return super.getAmqpAdmin();
    }

    /**
     * Declares the elements of the endpoint again when a queue is missing, before the consumers consume: an auto-delete
     * queue (such as a queue with a generated name) is deleted when its last consumer is cancelled, while the
     * connection stays open.
     */
    @Override
    protected void redeclareElementsIfNecessary() {
        super.redeclareElementsIfNecessary();
        try {
            endpoint.redeclareMissingQueues(this, getAmqpAdmin());
        } catch (AmqpConnectException e) {
            // the consumers cannot connect either: the queue is declared when the connection is created
            LOG.debug("Cannot check the queues of {} as the broker is not available: {}", endpoint, e.getMessage());
        } catch (Exception e) {
            // the consumers fail on the missing queue, and are restarted
            LOG.warn("Cannot declare the exchange, queue and binding of {} again. This exception is ignored.", endpoint, e);
        }
    }
}
