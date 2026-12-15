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
package org.apache.camel.component.reactive.streams;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.reactive.streams.api.CamelReactiveStreamsService;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Exchange messages with Reactive Streams Publishers and Subscribers, such as those of Reactor or RxJava, with
 * backpressure.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = "reactive-streams", title = "Reactive Streams",
             syntax = "reactive-streams:stream",
             remote = false, category = { Category.MESSAGING }, headersClass = ReactiveStreamsConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.UNKNOWN,
                                   description = "The item the publisher emits, as it is (an Exchange it emits is routed"
                                                 + " as it is). With forwardOnComplete, the end of the stream comes as an"
                                                 + " exchange without a body; with forwardOnError, the error as a"
                                                 + " Throwable body. The CamelReactiveStreamsEventType header says which"),
           consumerReply = @BodyType(value = Carrier.ANY,
                                     description = "A caller of toStream or to() gets the exchange the route ends with,"
                                                   + " or its body converted to the type it asks for"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The exchange is handed to the subscribers of the stream as it is; a"
                                                + " subscriber that asks for a type gets the body converted to it"),
           producerOut = @BodyType(value = Carrier.UNCHANGED))
@ManagedResource(description = "Managed ReactiveStreamsEndpoint")
public class ReactiveStreamsEndpoint extends DefaultEndpoint {

    @UriPath(description = "The name of the stream, which routes and external code of the same CamelContext share."
                           + " A producer publishes the exchanges to the Subscribers of the stream"
                           + " (CamelReactiveStreamsService.fromStream), and completes each exchange once every"
                           + " Subscriber received it, or fails it with ReactiveStreamsNoActiveSubscriptionsException"
                           + " when the stream has no Subscriber. A consumer routes the items that a Publisher sends to"
                           + " the Subscriber of the stream (CamelReactiveStreamsService.streamSubscriber). A stream has"
                           + " at most one producer and one consumer.")
    private String stream;
    @UriParam(label = "consumer", defaultValue = "128",
              description = "The maximum number of items that the consumer has requested from the Publisher with"
                            + " request(n) and not finished routing yet (the items not received yet, plus the items"
                            + " queued or being routed). This is the backpressure of the consumer. A value of 0 or less"
                            + " requests Long.MAX_VALUE items, which disables backpressure.")
    private Integer maxInflightExchanges = 128;
    @UriParam(label = "consumer", defaultValue = "0.25",
              description = "When the consumer requests more items from the Publisher, as a fraction (from 0 to 1) of"
                            + " maxInflightExchanges: once the items requested and not finished routing drop to this"
                            + " fraction of maxInflightExchanges or below, the consumer calls request(n) for the items"
                            + " missing up to maxInflightExchanges. With 0, it requests a new batch of"
                            + " maxInflightExchanges items only after all the items of the previous batch are routed;"
                            + " with 1, it requests more items each time an item is routed. Not used when backpressure"
                            + " is disabled (maxInflightExchanges of 0 or less).")
    private double exchangesRefillLowWatermark = 0.25;
    @UriParam(label = "consumer", defaultValue = "1",
              description = "The number of threads that route the items received from the stream. With more than one"
                            + " thread, the items can be routed out of order.")
    private int concurrentConsumers = 1;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether to route an exchange when the Publisher signals onComplete: the exchange has no"
                            + " body and the CamelReactiveStreamsEventType header set to onComplete. Otherwise the"
                            + " completion is only logged.")
    private boolean forwardOnComplete;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether to route an exchange when the Publisher signals onError: the exchange has the"
                            + " Throwable as body and the CamelReactiveStreamsEventType header set to onError. The error"
                            + " is logged at ERROR level in any case.")
    private boolean forwardOnError;
    @UriParam(label = "producer",
              description = "The backpressure strategy of the stream that the producer publishes to, instead of the one"
                            + " of the component: what the Publisher of the stream does with the exchanges sent to it"
                            + " while a Subscriber has not requested them yet with request(n). BUFFER keeps all of them,"
                            + " OLDEST keeps only the oldest one and discards the newer ones, LATEST keeps only the"
                            + " newest one and discards the older one. A discarded exchange fails with"
                            + " ReactiveStreamsDiscardedException.")
    private ReactiveStreamsBackpressureStrategy backpressureStrategy;

    public ReactiveStreamsEndpoint(String endpointUri, ReactiveStreamsComponent component) {
        super(endpointUri, component);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new ReactiveStreamsProducer(this, stream, getReactiveStreamsService());
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        return new ReactiveStreamsConsumer(this, processor, getReactiveStreamsService());
    }

    @ManagedAttribute(description = "Name of the stream channel used by the endpoint to exchange messages")
    public String getStream() {
        return stream;
    }

    /**
     * The name of the stream, which routes and external code of the same CamelContext share. A producer publishes the
     * exchanges to the Subscribers of the stream (CamelReactiveStreamsService.fromStream), and completes each exchange
     * once every Subscriber received it, or fails it with ReactiveStreamsNoActiveSubscriptionsException when the stream
     * has no Subscriber. A consumer routes the items that a Publisher sends to the Subscriber of the stream
     * (CamelReactiveStreamsService.streamSubscriber). A stream has at most one producer and one consumer.
     */
    public void setStream(String stream) {
        this.stream = stream;
    }

    @ManagedAttribute(description = "Maximum number of exchanges concurrently being processed by Camel")
    public Integer getMaxInflightExchanges() {
        return maxInflightExchanges;
    }

    /**
     * The maximum number of items that the consumer has requested from the Publisher with request(n) and not finished
     * routing yet (the items not received yet, plus the items queued or being routed). This is the backpressure of the
     * consumer. A value of 0 or less requests Long.MAX_VALUE items, which disables backpressure.
     */
    public void setMaxInflightExchanges(Integer maxInflightExchanges) {
        this.maxInflightExchanges = maxInflightExchanges;
    }

    @ManagedAttribute(description = "Number of threads used to process exchanges in the Camel route")
    public int getConcurrentConsumers() {
        return concurrentConsumers;
    }

    /**
     * The number of threads that route the items received from the stream. With more than one thread, the items can be
     * routed out of order.
     */
    public void setConcurrentConsumers(int concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
    }

    public ReactiveStreamsBackpressureStrategy getBackpressureStrategy() {
        return backpressureStrategy;
    }

    /**
     * The backpressure strategy of the stream that the producer publishes to, instead of the one of the component: what
     * the Publisher of the stream does with the exchanges sent to it while a Subscriber has not requested them yet with
     * request(n). BUFFER keeps all of them, OLDEST keeps only the oldest one and discards the newer ones, LATEST keeps
     * only the newest one and discards the older one. A discarded exchange fails with
     * ReactiveStreamsDiscardedException.
     */
    public void setBackpressureStrategy(ReactiveStreamsBackpressureStrategy backpressureStrategy) {
        this.backpressureStrategy = backpressureStrategy;
    }

    @ManagedAttribute(description = "Determines if onComplete events should be pushed to the Camel route")
    public boolean isForwardOnComplete() {
        return forwardOnComplete;
    }

    /**
     * Whether to route an exchange when the Publisher signals onComplete: the exchange has no body and the
     * CamelReactiveStreamsEventType header set to onComplete. Otherwise the completion is only logged.
     */
    public void setForwardOnComplete(boolean forwardOnComplete) {
        this.forwardOnComplete = forwardOnComplete;
    }

    @ManagedAttribute(description = "Determines if onError events should be pushed to the Camel route")
    public boolean isForwardOnError() {
        return forwardOnError;
    }

    /**
     * Whether to route an exchange when the Publisher signals onError: the exchange has the Throwable as body and the
     * CamelReactiveStreamsEventType header set to onError. The error is logged at ERROR level in any case.
     */
    public void setForwardOnError(boolean forwardOnError) {
        this.forwardOnError = forwardOnError;
    }

    @ManagedAttribute(description = "The fraction of maxInflightExchanges (between 0 and 1) below which new items can be requested to the source subscription")
    public double getExchangesRefillLowWatermark() {
        return exchangesRefillLowWatermark;
    }

    /**
     * When the consumer requests more items from the Publisher, as a fraction (from 0 to 1) of maxInflightExchanges:
     * once the items requested and not finished routing drop to this fraction of maxInflightExchanges or below, the
     * consumer calls request(n) for the items missing up to maxInflightExchanges. With 0, it requests a new batch of
     * maxInflightExchanges items only after all the items of the previous batch are routed; with 1, it requests more
     * items each time an item is routed. Not used when backpressure is disabled (maxInflightExchanges of 0 or less).
     */
    public void setExchangesRefillLowWatermark(double exchangesRefillLowWatermark) {
        this.exchangesRefillLowWatermark = exchangesRefillLowWatermark;
    }

    CamelReactiveStreamsService getReactiveStreamsService() {
        return ((ReactiveStreamsComponent) getComponent()).getReactiveStreamsService();
    }

}
