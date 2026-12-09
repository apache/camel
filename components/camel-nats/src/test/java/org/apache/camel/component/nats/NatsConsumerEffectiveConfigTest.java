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

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.nats.client.Connection;
import io.nats.client.Dispatcher;
import io.nats.client.JetStream;
import io.nats.client.JetStreamManagement;
import io.nats.client.JetStreamSubscription;
import io.nats.client.Message;
import io.nats.client.MessageHandler;
import io.nats.client.PullSubscribeOptions;
import io.nats.client.PushSubscribeOptions;
import io.nats.client.Subscription;
import io.nats.client.api.AckPolicy;
import io.nats.client.api.ConsumerConfiguration;
import io.nats.client.api.ServerInfo;
import io.nats.client.api.StreamInfo;
import io.nats.client.impl.NatsJetStreamMetaData;
import io.nats.client.impl.NatsMessage;
import io.nats.client.support.DateTimeUtils;
import io.nats.client.support.JsonParser;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies effective JetStream {@link ConsumerConfiguration} handling in {@link NatsConsumer}: ack/nak behavior on
 * failure uses the effective {@link AckPolicy} from {@link ConsumerConfiguration}, and an empty {@code durableName}
 * creates an ephemeral consumer rather than {@code "-durable"}.
 */
class NatsConsumerEffectiveConfigTest extends CamelTestSupport {

    NatsConsumerEffectiveConfigTest() {
        testConfiguration().withUseRouteBuilder(false);
    }

    @Test
    void failedExchangeAcksWhenConsumerConfigurationUsesAckPolicyNone() throws Exception {
        FakePullServer server = new FakePullServer();
        ConsumerConfiguration cc = ConsumerConfiguration.builder().ackPolicy(AckPolicy.None).build();
        context.getRegistry().bind("conn", server.connection());
        context.getRegistry().bind("cc", cc);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("nats:orders?connection=#conn&jetstreamEnabled=true&jetstreamName=ORDERS"
                     + "&pullFetchTimeout=100&consumerConfiguration=#cc")
                        .routeId("orders")
                        .process(e -> {
                            throw new IllegalStateException("boom");
                        });
            }
        });
        context.start();
        await().atMost(10, TimeUnit.SECONDS).until(() -> !server.subscribed.isEmpty());

        server.deliverOnce("order-1");

        await().atMost(10, TimeUnit.SECONDS).until(() -> server.acks.get() + server.naks.get() >= 1);
        assertEquals(1, server.acks.get(), "AckPolicy.None in consumerConfiguration must ack on failure");
        assertEquals(0, server.naks.get(), "AckPolicy.None in consumerConfiguration must not nak on failure");
    }

    @Test
    void failedExchangeNaksWhenConsumerConfigurationUsesAckPolicyExplicitDespiteUriAckPolicyNone() throws Exception {
        FakePullServer server = new FakePullServer();
        ConsumerConfiguration cc = ConsumerConfiguration.builder().ackPolicy(AckPolicy.Explicit).build();
        context.getRegistry().bind("conn", server.connection());
        context.getRegistry().bind("cc", cc);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("nats:orders?connection=#conn&jetstreamEnabled=true&jetstreamName=ORDERS"
                     + "&pullFetchTimeout=100&ackPolicy=None&consumerConfiguration=#cc")
                        .routeId("orders")
                        .process(e -> {
                            throw new IllegalStateException("boom");
                        });
            }
        });
        context.start();
        await().atMost(10, TimeUnit.SECONDS).until(() -> !server.subscribed.isEmpty());

        server.deliverOnce("order-1");

        await().atMost(10, TimeUnit.SECONDS).until(() -> server.acks.get() + server.naks.get() >= 1);
        assertEquals(0, server.acks.get(), "AckPolicy.Explicit in consumerConfiguration must not ack on failure");
        assertEquals(1, server.naks.get(), "AckPolicy.Explicit in consumerConfiguration must nak on failure");
    }

    @Test
    void emptyDurableNameCreatesEphemeralPullConsumer() throws Exception {
        FakePullServer server = new FakePullServer();
        context.getRegistry().bind("conn", server.connection());
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("nats:orders?connection=#conn&jetstreamEnabled=true&jetstreamName=ORDERS"
                     + "&pullFetchTimeout=100&durableName=")
                        .routeId("orders")
                        .to("mock:result");
            }
        });
        context.start();

        await().atMost(10, TimeUnit.SECONDS).until(() -> !server.subscribed.isEmpty());
        assertNull(server.subscribed.get(0).getDurable(), "empty durableName must create an ephemeral consumer");
    }

    @Test
    void emptyDurableNameCreatesEphemeralPushConsumerAndNonEmptyAddsSuffix() throws Exception {
        FakePullServer server = new FakePullServer();
        context.getRegistry().bind("conn", server.connection());
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("nats:orders?connection=#conn&jetstreamEnabled=true&jetstreamName=ORDERS"
                     + "&pullSubscription=false&durableName=")
                        .routeId("ephemeral")
                        .to("mock:ephemeral");
                from("nats:orders?connection=#conn&jetstreamEnabled=true&jetstreamName=ORDERS"
                     + "&pullSubscription=false&durableName=mygroup")
                        .routeId("durable")
                        .to("mock:durable");
            }
        });
        context.start();

        await().atMost(10, TimeUnit.SECONDS).until(() -> server.subscribed.size() == 2);
        assertTrue(server.subscribed.stream().anyMatch(c -> c.getDurable() == null),
                "empty durableName must produce null durable");
        assertTrue(server.subscribed.stream().anyMatch(c -> "mygroup-durable".equals(c.getDurable())),
                "non-empty durableName must produce mygroup-durable");
    }

    @Test
    void failedExchangeAcksWhenPushConsumerConfigurationUsesAckPolicyNone() throws Exception {
        FakePullServer server = new FakePullServer();
        ConsumerConfiguration cc = ConsumerConfiguration.builder().ackPolicy(AckPolicy.None).build();
        context.getRegistry().bind("conn", server.connection());
        context.getRegistry().bind("cc", cc);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("nats:orders?connection=#conn&jetstreamEnabled=true&jetstreamName=ORDERS"
                     + "&pullSubscription=false&consumerConfiguration=#cc")
                        .routeId("orders")
                        .process(e -> {
                            throw new IllegalStateException("boom");
                        });
            }
        });
        context.start();
        await().atMost(10, TimeUnit.SECONDS).until(() -> server.pushHandler.get() != null);

        server.pushHandler.get().onMessage(server.jetStreamMessage("order-1".getBytes(StandardCharsets.UTF_8)));

        await().atMost(10, TimeUnit.SECONDS).until(() -> server.acks.get() + server.naks.get() >= 1);
        assertEquals(1, server.acks.get(), "AckPolicy.None in push consumerConfiguration must ack on failure");
        assertEquals(0, server.naks.get(), "AckPolicy.None in push consumerConfiguration must not nak on failure");
    }

    @Test
    void jetstreamEnabledFallsBackToStandardNatsWhenServerHasNoJetStream() throws Exception {
        FakePullServer server = new FakePullServer();
        context.getRegistry().bind("conn", server.connection(false));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("nats:orders?connection=#conn&jetstreamEnabled=true&jetstreamName=ORDERS")
                        .routeId("orders")
                        .to("mock:result");
            }
        });
        context.start();

        await().atMost(10, TimeUnit.SECONDS).until(() -> server.standardSubscribes.get() == 1);
        assertTrue(server.subscribed.isEmpty(), "JetStream subscribe must not be called when JetStream is unavailable");
    }

    private static final class FakePullServer {
        final List<ConsumerConfiguration> subscribed = new CopyOnWriteArrayList<>();
        final AtomicInteger acks = new AtomicInteger();
        final AtomicInteger naks = new AtomicInteger();
        final AtomicInteger standardSubscribes = new AtomicInteger();
        final AtomicReference<byte[]> pending = new AtomicReference<>();
        final AtomicBoolean delivered = new AtomicBoolean();
        final AtomicReference<MessageHandler> pushHandler = new AtomicReference<>();

        void deliverOnce(String body) {
            pending.set(body.getBytes(StandardCharsets.UTF_8));
        }

        Connection connection() {
            return connection(true);
        }

        Connection connection(boolean jetStreamAvailable) {
            StreamInfo streamInfo = new StreamInfo(
                    JsonParser.parseUnchecked(
                            "{\"config\":{\"name\":\"ORDERS\",\"subjects\":[\"orders\"]},\"created\":\""
                                              + DateTimeUtils.toRfc3339(
                                                      DateTimeUtils.gmtNow().minusHours(1))
                                              + "\"}"));
            JetStreamManagement jsm = proxy(JetStreamManagement.class, (name, args) -> switch (name) {
                case "getStreamInfo" -> streamInfo;
                default -> null;
            });
            JetStreamSubscription sub = proxy(JetStreamSubscription.class, (name, args) -> switch (name) {
                case "isActive" -> true;
                case "fetch" -> {
                    byte[] payload = pending.getAndSet(null);
                    if (payload != null && delivered.compareAndSet(false, true)) {
                        yield List.of(jetStreamMessage(payload));
                    }
                    yield List.of();
                }
                default -> null;
            });
            JetStream js = proxy(JetStream.class, (name, args) -> {
                if ("subscribe".equals(name) && args.length == 2 && args[1] instanceof PullSubscribeOptions o) {
                    ConsumerConfiguration cc = o.getConsumerConfiguration();
                    assertNotNull(cc);
                    subscribed.add(cc);
                    return sub;
                }
                if ("subscribe".equals(name) && args.length == 6 && args[5] instanceof PushSubscribeOptions o) {
                    ConsumerConfiguration cc = o.getConsumerConfiguration();
                    assertNotNull(cc);
                    subscribed.add(cc);
                    pushHandler.set((MessageHandler) args[3]);
                    return sub;
                }
                throw new UnsupportedOperationException(name);
            });
            ServerInfo info = new ServerInfo(
                    "INFO {\"server_id\":\"fake\",\"jetstream\":" + jetStreamAvailable + "}");
            return proxy(Connection.class, (name, args) -> switch (name) {
                case "getServerInfo" -> info;
                case "jetStreamManagement" -> jsm;
                case "jetStream" -> js;
                case "createDispatcher" -> createDispatcher();
                case "getStatus" -> Connection.Status.CONNECTED;
                default -> null;
            });
        }

        private Dispatcher createDispatcher() {
            Dispatcher[] holder = new Dispatcher[1];
            holder[0] = proxy(Dispatcher.class, (name, args) -> switch (name) {
                case "isActive" -> true;
                case "subscribe" -> {
                    standardSubscribes.incrementAndGet();
                    yield holder[0];
                }
                default -> holder[0];
            });
            return holder[0];
        }

        private Message jetStreamMessage(byte[] data) {
            NatsJetStreamMetaData meta = new NatsJetStreamMetaData(
                    new NatsMessage("orders", "$JS.ACK.ORDERS.c.1.1.1.0.0", data) {
                        @Override
                        public boolean isJetStream() {
                            return true;
                        }
                    });
            Subscription sub = proxy(Subscription.class, (name, args) -> null);
            return proxy(Message.class, (name, args) -> switch (name) {
                case "getData" -> data;
                case "getSubject" -> "orders";
                case "getSID" -> "1";
                case "getSubscription" -> sub;
                case "isJetStream" -> true;
                case "isStatusMessage" -> false;
                case "metaData" -> meta;
                case "ack" -> {
                    acks.incrementAndGet();
                    yield null;
                }
                case "nak", "nakWithDelay" -> {
                    naks.incrementAndGet();
                    yield null;
                }
                default -> null;
            });
        }

        @FunctionalInterface
        private interface Handler {
            Object handle(String method, Object[] args) throws Exception;
        }

        @SuppressWarnings("unchecked")
        private static <T> T proxy(Class<T> type, Handler handler) {
            return (T) Proxy.newProxyInstance(FakePullServer.class.getClassLoader(), new Class<?>[] { type },
                    (p, m, a) -> {
                        if (m.getDeclaringClass() == Object.class) {
                            return switch (m.getName()) {
                                case "hashCode" -> System.identityHashCode(p);
                                case "equals" -> p == a[0];
                                default -> type.getSimpleName() + "@fake";
                            };
                        }
                        if (m.getName().equals("onMessage") && p instanceof MessageHandler) {
                            return null;
                        }
                        Object r = handler.handle(m.getName(), a == null ? new Object[0] : a);
                        if (r == null && m.getReturnType() == boolean.class) {
                            return false;
                        }
                        return r;
                    });
        }
    }
}
