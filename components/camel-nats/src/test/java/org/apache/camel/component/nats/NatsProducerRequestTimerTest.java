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
package org.apache.camel.component.nats;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.function.Supplier;

import io.nats.client.Connection;
import io.nats.client.Message;
import io.nats.client.Subscription;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.support.DefaultThreadPoolFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.nats.NatsConsumerPullConsumerDeletedTest.FakeServer.proxy;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The timer that fails a request after requestTimeout is dropped as soon as the request is over, so that it does not
 * hold the exchange and a slot of the scheduler queue until the timeout.
 */
class NatsProducerRequestTimerTest extends CamelTestSupport {

    private volatile Supplier<CompletableFuture<Message>> reply;
    private volatile ScheduledThreadPoolExecutor scheduler;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getExecutorServiceManager().setThreadPoolFactory(new DefaultThreadPoolFactory() {
            @Override
            public ScheduledExecutorService newScheduledThreadPool(ThreadPoolProfile profile, ThreadFactory threadFactory) {
                // as DefaultThreadPoolFactory, which removes a cancelled task from the queue, but without the
                // wrapper that hides the queue
                scheduler = new ScheduledThreadPoolExecutor(profile.getPoolSize(), threadFactory);
                scheduler.setRemoveOnCancelPolicy(true);
                return scheduler;
            }
        });
        context.getRegistry().bind("conn", connection());
        return context;
    }

    private Exchange request() {
        return template.send("nats:greetings?connection=#conn&requestTimeout=60000", ExchangePattern.InOut,
                e -> e.getIn().setBody("hello"));
    }

    @Test
    void timerIsDroppedWhenTheReplyArrives() {
        reply = () -> CompletableFuture.completedFuture(message("hi"));

        Exchange exchange = request();

        assertNull(exchange.getException());
        assertArrayEquals("hi".getBytes(StandardCharsets.UTF_8), exchange.getMessage().getBody(byte[].class));
        assertEquals(0, scheduler.getQueue().size());
    }

    @Test
    void timerIsDroppedWhenTheRequestCannotBeSent() {
        IllegalStateException failure = new IllegalStateException("Connection is Closed");
        reply = () -> {
            throw failure;
        };

        Exchange exchange = request();

        assertSame(failure, exchange.getException());
        assertEquals(0, scheduler.getQueue().size());
    }

    private Connection connection() {
        return proxy(Connection.class, (name, args) -> switch (name) {
            case "requestWithTimeout" -> reply.get();
            case "getStatus" -> Connection.Status.CONNECTED;
            default -> null;
        });
    }

    private static Message message(String data) {
        Subscription subscription = proxy(Subscription.class, (name, args) -> null);
        return proxy(Message.class, (name, args) -> switch (name) {
            case "getData" -> data.getBytes(StandardCharsets.UTF_8);
            case "getSubscription" -> subscription;
            default -> null;
        });
    }
}
