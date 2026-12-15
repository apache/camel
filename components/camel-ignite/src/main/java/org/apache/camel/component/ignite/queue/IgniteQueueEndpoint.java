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
package org.apache.camel.component.ignite.queue;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.ignite.AbstractIgniteEndpoint;
import org.apache.camel.component.ignite.IgniteConstants;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.apache.ignite.IgniteQueue;
import org.apache.ignite.configuration.CollectionConfiguration;

import static org.apache.camel.component.ignite.IgniteConstants.SCHEME_QUEUE;

/**
 * Add, take and inspect the elements of a distributed Ignite queue.
 *
 * This endpoint only supports producers.
 */
@UriEndpoint(firstVersion = "2.17.0", scheme = SCHEME_QUEUE, title = "Ignite Queues", syntax = "ignite-queue:name",
             category = { Category.CACHE, Category.CLUSTERING, Category.MESSAGING }, producerOnly = true,
             headersClass = IgniteConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "ADD, OFFER, PUT, CONTAINS, REMOVE and RETAIN_ALL use the body as the"
                                                + " element, and a Collection as several elements unless"
                                                + " treatCollectionsAsCacheObjects=true; no body fails them. DRAIN drains into"
                                                + " a Collection body, or a new List. The other operations do not use the body."
                                                + " The operation is the operation option or the CamelIgniteQueueOperation"
                                                + " header; with neither the producer fails"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   dependsOn = "propagateIncomingBodyIfNoReturnValue",
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "ADD", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "OFFER", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "CONTAINS", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "REMOVE", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "RETAIN_ALL",
                                                          carriers = Carrier.VALUE, javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "SIZE", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Integer"),
                                           @BodyType.When(option = "operation", value = "ITERATOR",
                                                          carriers = Carrier.ITERATOR),
                                           @BodyType.When(option = "operation", value = "ARRAY", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "DRAIN", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "CLEAR",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "PUT", carriers = Carrier.UNCHANGED) },
                                   description = "true or false for ADD, OFFER, CONTAINS, REMOVE and RETAIN_ALL, the number of"
                                                 + " elements for SIZE, an Iterator for ITERATOR, an Object array for ARRAY, and"
                                                 + " the Collection of the drained elements for DRAIN, with their count in the"
                                                 + " CamelIgniteQueueTransferredCount header. ELEMENT, TAKE, PEEK and POLL give"
                                                 + " the head element; PEEK and POLL give null for an empty queue. CLEAR and PUT"
                                                 + " leave the body"))
public class IgniteQueueEndpoint extends AbstractIgniteEndpoint {

    @UriPath
    @Metadata(required = true,
              description = "The name of the IgniteQueue. It is created with capacity and configuration when it does"
                            + " not exist.")
    private String name;

    @UriParam(label = "producer",
              description = "The capacity of the queue when this endpoint creates it. 0 (the default) is unbounded."
                            + " Ignored when the queue exists.")
    private int capacity;

    @UriParam(label = "producer",
              description = "The CollectionConfiguration of the queue when this endpoint creates it, such as the"
                            + " cache mode, backups and collocation. Its properties can also be set with"
                            + " configuration.xyz=123 options, such as configuration.backups=1. Ignored when the"
                            + " queue exists.")
    private CollectionConfiguration configuration = new CollectionConfiguration();

    @UriParam(label = "producer",
              description = "The timeout in milliseconds that OFFER waits for space, and POLL for an element. By"
                            + " default they do not wait. The CamelIgniteQueueTimeoutMillis header overrides it. PUT"
                            + " and TAKE do not use it: they wait as long as needed.")
    private Long timeoutMillis;

    @UriParam(label = "producer",
              description = "The queue operation to invoke. The CamelIgniteQueueOperation header overrides it; with"
                            + " neither, the producer fails.")
    private IgniteQueueOperation operation;

    public IgniteQueueEndpoint(String endpointUri, String remaining, Map<String, Object> parameters,
                               IgniteQueueComponent igniteComponent) {
        super(endpointUri, igniteComponent);
        name = remaining;

        ObjectHelper.notNull(name, "Queue name");

        // Set the configuration values.
        if (!parameters.containsKey("configuration")) {
            Map<String, Object> configProps = PropertiesHelper.extractProperties(parameters, "config.");
            PropertyBindingSupport.bindProperties(this.getCamelContext(), parameters, configProps);
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        IgniteQueue<Object> queue = ignite().queue(name, capacity, configuration);

        return new IgniteQueueProducer(this, queue);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("The Ignite Queue endpoint doesn't support consumers.");
    }

    public String getName() {
        return name;
    }

    /**
     * The name of the IgniteQueue. It is created with capacity and configuration when it does not exist.
     */
    public void setName(String name) {
        this.name = name;
    }

    public IgniteQueueOperation getOperation() {
        return operation;
    }

    /**
     * The queue operation to invoke. The CamelIgniteQueueOperation header overrides it; with neither, the producer
     * fails.
     */
    public void setOperation(IgniteQueueOperation operation) {
        this.operation = operation;
    }

    public int getCapacity() {
        return capacity;
    }

    /**
     * The capacity of the queue when this endpoint creates it. 0 (the default) is unbounded. Ignored when the queue
     * exists.
     */
    public void setCapacity(int capacity) {
        this.capacity = capacity;
    }

    public CollectionConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The CollectionConfiguration of the queue when this endpoint creates it, such as the cache mode, backups and
     * collocation. Its properties can also be set with configuration.xyz=123 options, such as configuration.backups=1.
     * Ignored when the queue exists.
     */
    public void setConfiguration(CollectionConfiguration configuration) {
        this.configuration = configuration;
    }

    public Long getTimeoutMillis() {
        return timeoutMillis;
    }

    /**
     * The timeout in milliseconds that OFFER waits for space, and POLL for an element. By default they do not wait. The
     * CamelIgniteQueueTimeoutMillis header overrides it. PUT and TAKE do not use it: they wait as long as needed.
     */
    public void setTimeoutMillis(Long timeoutMillis) {
        this.timeoutMillis = timeoutMillis;
    }

}
