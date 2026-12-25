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

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.VertxBuilder;
import io.vertx.core.VertxOptions;
import io.vertx.core.eventbus.Message;
import io.vertx.core.eventbus.MessageConsumer;
import io.vertx.core.spi.VertxMetricsFactory;
import io.vertx.core.spi.VertxTracerFactory;
import io.vertx.core.spi.cluster.ClusterManager;
import io.vertx.core.transport.Transport;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * A component that created its own Vert.x creates a new one when it is started again after a stop, rather than reusing
 * the instance it closed.
 */
public class VertxComponentRestartTest {

    @Test
    public void shouldCreateANewVertxWhenTheComponentIsRestarted() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            VertxComponent component = new VertxComponent();
            component.setCamelContext(context);

            component.start();
            Vertx first = component.getVertx();
            assertNotNull(first);
            assertEquals("Hello World", requestReply(component, "Hello World"));

            component.stop();
            assertNull(component.getVertx(), "the component must forget the Vert.x it created and closed");

            component.start();
            Vertx second = component.getVertx();
            assertNotNull(second);
            assertNotSame(first, second, "the component must not reuse the Vert.x it closed");
            assertNull(component.getVertxOptions(), "the options derived on the first start must not be kept");
            assertNull(component.getVertxFactory(), "the builder derived on the first start must not be kept");
            assertEquals("Bye World", requestReply(component, "Bye World"));

            component.stop();
        }
    }

    @Test
    public void shouldBuildAClusteredVertxAgainOnRestart() throws Exception {
        AtomicInteger closed = new AtomicInteger();
        CountingVertxBuilder builder = new CountingVertxBuilder(closed);

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            VertxComponent component = new VertxComponent();
            component.setCamelContext(context);
            component.setHost("localhost");
            component.setVertxFactory(builder);

            component.start();
            Vertx first = component.getVertx();
            component.stop();
            assertEquals(1, closed.get(), "the component closes the Vert.x it created");
            assertNull(component.getVertx());

            component.start();
            Vertx second = component.getVertx();
            assertNotSame(first, second);
            // a restart must not turn into a non-clustered build because of options derived on the first start
            assertEquals(2, builder.clusteredBuilds.get());
            assertNull(component.getVertxOptions(), "the options derived from host and port must not be kept");
            assertSame(builder, component.getVertxFactory());

            component.stop();
            assertEquals(2, closed.get());
        }
    }

    @Test
    public void shouldNotCloseAVertxSetOnTheComponent() throws Exception {
        AtomicInteger closed = new AtomicInteger();
        Vertx vertx = recordingVertx(closed);

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            VertxComponent component = new VertxComponent();
            component.setCamelContext(context);
            component.setVertx(vertx);

            component.start();
            component.stop();
            component.start();

            assertSame(vertx, component.getVertx(), "a Vert.x set on the component is kept over a restart");
            assertEquals(0, closed.get(), "a Vert.x set on the component is not closed by the component");
        }
    }

    private static String requestReply(VertxComponent component, String body) throws Exception {
        Vertx vertx = component.getVertx();
        String address = "restart-" + UUID.randomUUID();
        MessageConsumer<String> consumer = vertx.eventBus().<String> consumer(address, m -> m.reply(m.body()));
        try {
            consumer.completion().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
            return vertx.eventBus().<String> request(address, body).map(Message::body)
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        } finally {
            consumer.unregister();
        }
    }

    private static Vertx recordingVertx(AtomicInteger closed) {
        return (Vertx) Proxy.newProxyInstance(Vertx.class.getClassLoader(), new Class<?>[] { Vertx.class },
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "close":
                            closed.incrementAndGet();
                            return Future.succeededFuture();
                        case "toString":
                            return "recording Vertx";
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == args[0];
                        default:
                            return null;
                    }
                });
    }

    /**
     * A builder that counts its clustered builds and hands out a new recording Vert.x for each.
     */
    private static final class CountingVertxBuilder implements VertxBuilder {

        private final AtomicInteger clusteredBuilds = new AtomicInteger();
        private final AtomicInteger closed;

        private CountingVertxBuilder(AtomicInteger closed) {
            this.closed = closed;
        }

        @Override
        public VertxBuilder with(VertxOptions options) {
            return this;
        }

        @Override
        public VertxBuilder withMetrics(VertxMetricsFactory factory) {
            return this;
        }

        @Override
        public VertxBuilder withTracer(VertxTracerFactory factory) {
            return this;
        }

        @Override
        public VertxBuilder withTransport(Transport transport) {
            return this;
        }

        @Override
        public VertxBuilder withClusterManager(ClusterManager clusterManager) {
            return this;
        }

        @Override
        public Vertx build() {
            throw new UnsupportedOperationException("a host is set, so the component must build a clustered Vert.x");
        }

        @Override
        public Future<Vertx> buildClustered() {
            clusteredBuilds.incrementAndGet();
            return Future.succeededFuture(recordingVertx(closed));
        }
    }

}
