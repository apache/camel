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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.Exchange;
import org.apache.camel.component.reactive.streams.api.CamelReactiveStreamsService;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

import static org.junit.jupiter.api.Assertions.*;

class CamelPublisherTest {

    @Test
    void testCustomComponentNameUsesConfiguredBackpressureStrategy() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();

        ReactiveStreamsComponent component = new ReactiveStreamsComponent();
        component.setBackpressureStrategy(ReactiveStreamsBackpressureStrategy.LATEST);

        context.addComponent("my-streams", component);

        try {
            context.start();

            CamelReactiveStreamsService service = component.getReactiveStreamsService();

            CountDownLatch received = new CountDownLatch(1);
            AtomicReference<Exchange> receivedExchange = new AtomicReference<>();
            AtomicReference<Subscription> subscriptionRef = new AtomicReference<>();
            AtomicReference<Throwable> errorRef = new AtomicReference<>();

            Subscriber<Exchange> subscriber = new Subscriber<>() {
                @Override
                public void onSubscribe(Subscription subscription) {
                    subscriptionRef.set(subscription);
                }

                @Override
                public void onNext(Exchange exchange) {
                    receivedExchange.set(exchange);
                    received.countDown();
                }

                @Override
                public void onError(Throwable throwable) {
                    errorRef.set(throwable);
                    received.countDown();
                }

                @Override
                public void onComplete() {
                }
            };

            service.fromStream("test-stream").subscribe(subscriber);

            Exchange first = new DefaultExchange(context);
            first.getIn().setBody("first");

            Exchange second = new DefaultExchange(context);
            second.getIn().setBody("second");

            Exchange third = new DefaultExchange(context);
            third.getIn().setBody("third");

            service.sendCamelExchange("test-stream", first);
            service.sendCamelExchange("test-stream", second);
            service.sendCamelExchange("test-stream", third);

            // Request only one exchange after publishing all three.
            subscriptionRef.get().request(1);

            assertTrue(received.await(20, TimeUnit.SECONDS));
            assertNull(errorRef.get());
            assertEquals("third", receivedExchange.get().getIn().getBody());

        } finally {
            context.stop();
        }
    }
}
