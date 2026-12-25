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
package org.apache.camel.component.vertx;

import io.vertx.core.Vertx;
import io.vertx.core.eventbus.DeliveryOptions;
import io.vertx.core.eventbus.EventBus;
import org.apache.camel.AsyncEndpoint;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.MultipleConsumersSupport;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Send and receive messages to and from an address on the Vert.x event bus.
 */
@UriEndpoint(firstVersion = "2.12.0", scheme = "vertx", title = "Vert.x", syntax = "vertx:address",
             category = { Category.MESSAGING })
@BodyTypes(consumerOut = @BodyType(value = Carrier.UNKNOWN,
                                   description = "The body of the event bus message, as the sender sent it: a String, a byte"
                                                 + " array, a number or a boolean, a JsonObject or a JsonArray, or a"
                                                 + " Serializable object such as a HashMap. A Buffer becomes a stream with"
                                                 + " stream caching enabled. A message sent without a body has a null"
                                                 + " body"),
           consumerReply = @BodyType(value = {
                   Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.VALUE, Carrier.MAP, Carrier.LIST, Carrier.POJO,
                   Carrier.NULL },
                                     description = "A message with a reply address is answered with the body the route ends"
                                                   + " with, as the producer sends it. A stream, such as a received Buffer the"
                                                   + " route did not change, is replied as a Buffer. A POJO that is not"
                                                   + " Serializable (without a codec registered for it) is answered with a"
                                                   + " failure"),
           producerIn = @BodyType(value = {
                   Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.VALUE, Carrier.MAP, Carrier.LIST, Carrier.POJO,
                   Carrier.NULL },
                                  description = "Sent as is, with the event bus codec of its type: a String, a byte array, a"
                                                + " number or a boolean, a JsonObject, a JsonArray or a Buffer, or a"
                                                + " Serializable object such as a HashMap. A stream, such as a received"
                                                + " Buffer the route did not change, is sent as a Buffer. A POJO that is not"
                                                + " Serializable (without a codec registered for it) fails: convert it"
                                                + " first. A message without a body is sent with a null body"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = @BodyType.When(option = "exchangePattern", value = "InOnly",
                                                             carriers = Carrier.UNCHANGED),
                                   description = "Unchanged for a message that expects no reply (InOnly). A message that"
                                                 + " expects one (InOut) is sent as a request, also with pubSub, and gets"
                                                 + " the body of the reply"))
public class VertxEndpoint extends DefaultEndpoint implements AsyncEndpoint, MultipleConsumersSupport, EndpointServiceLocation {

    @UriPath(description = "The address on the Vert.x event bus. The producer sends, publishes or requests messages to"
                           + " it, and the consumer registers a message consumer on it, which receives the messages that"
                           + " are sent, published or requested to the address.")
    @Metadata(required = true)
    private String address;
    @UriParam(defaultValue = "false",
              description = "Whether the producer publishes the message to all the consumers registered on the address"
                            + " (EventBus.publish), instead of sending it to one of them (EventBus.send). Only applies to"
                            + " an InOnly exchange: an InOut exchange is always sent as a request (EventBus.request) to"
                            + " one consumer, and waits for its reply for at most the requestTimeout.")
    private Boolean pubSub;
    @UriParam(label = "producer", defaultValue = "30000", javaType = "java.time.Duration",
              description = "The timeout in milliseconds that a request/reply (InOut) exchange waits for the reply of"
                            + " the consumer. If no reply arrives in time, the exchange fails with a Vert.x ReplyException"
                            + " of the failure type TIMEOUT. It is the send timeout of the Vert.x DeliveryOptions, and the"
                            + " default is the Vert.x default of 30 seconds. Must be a positive value.")
    private long requestTimeout = DeliveryOptions.DEFAULT_TIMEOUT;

    public VertxEndpoint(String uri, VertxComponent component, String address) {
        super(uri, component);
        this.address = address;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        if (requestTimeout <= 0) {
            throw new IllegalArgumentException(
                    "The requestTimeout option must be a positive value (milliseconds), was: " + requestTimeout);
        }
    }

    @Override
    public VertxComponent getComponent() {
        return (VertxComponent) super.getComponent();
    }

    @Override
    public String getServiceUrl() {
        if (getComponent().getHost() != null) {
            return getComponent().getHost() + ":" + getComponent().getPort();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "vertx";
    }

    @Override
    public Producer createProducer() throws Exception {
        return new VertxProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        VertxConsumer consumer = new VertxConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public boolean isMultipleConsumersSupported() {
        return true;
    }

    public EventBus getEventBus() {
        if (getVertx() != null) {
            return getVertx().eventBus();
        } else {
            return null;
        }
    }

    public Vertx getVertx() {
        return getComponent().getVertx();
    }

    public String getAddress() {
        return address;
    }

    /**
     * The address on the Vert.x event bus. The producer sends, publishes or requests messages to it, and the consumer
     * registers a message consumer on it, which receives the messages that are sent, published or requested to the
     * address.
     */
    public void setAddress(String address) {
        this.address = address;
    }

    public boolean isPubSub() {
        return pubSub != null && pubSub;
    }

    public Boolean getPubSub() {
        return pubSub;
    }

    /**
     * Whether the producer publishes the message to all the consumers registered on the address (EventBus.publish),
     * instead of sending it to one of them (EventBus.send). Only applies to an InOnly exchange: an InOut exchange is
     * always sent as a request (EventBus.request) to one consumer, and waits for its reply for at most the
     * requestTimeout.
     */
    public void setPubSub(Boolean pubSub) {
        this.pubSub = pubSub;
    }

    public long getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * The timeout in milliseconds that a request/reply (InOut) exchange waits for the reply of the consumer. If no
     * reply arrives in time, the exchange fails with a Vert.x ReplyException of the failure type TIMEOUT. It is the
     * send timeout of the Vert.x DeliveryOptions, and the default is the Vert.x default of 30 seconds. Must be a
     * positive value.
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

}
