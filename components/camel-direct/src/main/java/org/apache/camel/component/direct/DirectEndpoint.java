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
package org.apache.camel.component.direct;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.StringHelper;

/**
 * Call another route in the same CamelContext synchronously.
 *
 * This endpoint can be used to connect existing routes in the same CamelContext.
 */
@UriEndpoint(firstVersion = "1.0.0", scheme = "direct", title = "Direct", syntax = "direct:name",
             remote = false, internal = true, category = { Category.CORE, Category.MESSAGING })
@BodyTypes(consumerOut = @BodyType(value = Carrier.UNCHANGED, description = "The body the caller sent"),
           producerIn = @BodyType(Carrier.ANY),
           producerOut = @BodyType(value = Carrier.UNKNOWN, description = "The body the route it calls ends with"))
public class DirectEndpoint extends DefaultEndpoint {

    private final DirectComponent component;
    private final String key;

    @UriPath(description = "The name of the direct endpoint. A producer calls the route that consumes from the direct endpoint"
                           + " with the same name in the same CamelContext. Only one route can consume from a name.")
    @Metadata(required = true)
    private String name;
    @UriParam(label = "advanced",
              description = "Whether the caller thread blocks until the called route has completed the exchange. The route"
                            + " starts on the caller thread in any case, so this matters only when the route continues on"
                            + " another thread, for example after an asynchronous component or the Threads EIP. When"
                            + " disabled, the caller thread is then freed, and the caller continues on the thread that"
                            + " completes the route. Set on a producer endpoint it applies to the calls of that producer;"
                            + " set on the consumer endpoint (from) it applies to every call of the route.")
    private boolean synchronous;

    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the producer waits, for up to the time set by timeout, when no consumer is active on the endpoint, because no route"
                            + " consumes from it, or its route is not started yet, or is suspended or stopped. The producer"
                            + " waits on the caller thread, and calls the route as soon as it starts or resumes. When disabled,"
                            + " the producer does not wait, and failIfNoConsumers decides what happens.")
    private boolean block = true;
    @UriParam(label = "producer", defaultValue = "30000",
              description = "The time in milliseconds that the producer waits for an active consumer when block is enabled. When it expires"
                            + " and there is still no consumer, failIfNoConsumers decides whether the exchange fails or the"
                            + " message is dropped. Zero or a negative value means that the producer does not wait.")
    private long timeout = 30000L;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the exchange fails with a DirectConsumerNotAvailableException when no consumer is"
                            + " active on the endpoint (after waiting, when block is enabled). When disabled, the message is"
                            + " dropped: the producer logs it at DEBUG level, and the exchange continues unchanged without"
                            + " calling a route.")
    private boolean failIfNoConsumers = true;

    public DirectEndpoint(String uri, DirectComponent component) {
        super(uri, component);
        this.component = component;

        this.key = StringHelper.before(uri, "?", uri);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new DirectProducer(this, key);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        Consumer answer = new DirectConsumer(this, processor, key);
        configureConsumer(answer);
        return answer;
    }

    /**
     * The key of the consumer in the component: the endpoint uri without its options.
     */
    String getKey() {
        return key;
    }

    @Deprecated
    public DirectConsumer getConsumer() throws InterruptedException {
        return component.getConsumer(key, block, timeout);
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the caller thread blocks until the called route has completed the exchange. The route starts on the
     * caller thread in any case, so this matters only when the route continues on another thread, for example after an
     * asynchronous component or the Threads EIP. When disabled, the caller thread is then freed, and the caller
     * continues on the thread that completes the route. Set on a producer endpoint it applies to the calls of that
     * producer; set on the consumer endpoint (from) it applies to every call of the route.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    public boolean isBlock() {
        return block;
    }

    /**
     * Whether the producer waits, for up to the time set by timeout, when no consumer is active on the endpoint,
     * because no route consumes from it, or its route is not started yet, or is suspended or stopped. The producer
     * waits on the caller thread, and calls the route as soon as it starts or resumes. When disabled, the producer does
     * not wait, and failIfNoConsumers decides what happens.
     */
    public void setBlock(boolean block) {
        this.block = block;
    }

    public long getTimeout() {
        return timeout;
    }

    /**
     * The time in milliseconds that the producer waits for an active consumer when block is enabled. When it expires
     * and there is still no consumer, failIfNoConsumers decides whether the exchange fails or the message is dropped.
     * Zero or a negative value means that the producer does not wait.
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    public boolean isFailIfNoConsumers() {
        return failIfNoConsumers;
    }

    /**
     * Whether the exchange fails with a DirectConsumerNotAvailableException when no consumer is active on the endpoint
     * (after waiting, when block is enabled). When disabled, the message is dropped: the producer logs it at DEBUG
     * level, and the exchange continues unchanged without calling a route.
     */
    public void setFailIfNoConsumers(boolean failIfNoConsumers) {
        this.failIfNoConsumers = failIfNoConsumers;
    }

}
