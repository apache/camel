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
package org.apache.camel.component.milo;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.Produce;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.milo.client.MiloClientConnection;
import org.apache.camel.component.milo.client.MiloClientEndpoint;
import org.apache.camel.component.milo.client.MonitorFilterConfiguration;
import org.apache.camel.component.milo.client.internal.SubscriptionManager;
import org.apache.camel.component.milo.server.MiloServerComponent;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.AvailablePortFinder;
import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.sdk.client.subscriptions.OpcUaSubscription;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.types.builtin.DataValue;
import org.eclipse.milo.opcua.stack.core.types.builtin.ExpandedNodeId;
import org.eclipse.milo.opcua.stack.core.types.builtin.NodeId;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.builtin.Variant;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.UInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A consumer reports its nodes with {@code Bad_NoCommunication} when communication with the server is lost, and
 * delivers their current values again once it is restored. The client reaches the server through a TCP relay of the
 * test, which drops the connection: the client then activates its session again, and the server resends the values.
 */
public class CommunicationLossTest extends AbstractMiloServerTest {

    private static final String DIRECT_START_1 = "direct:start1";

    private static final String MILO_SERVER_ITEM_1 = "milo-server:myitem1";

    private static final String DIRECT_START_2 = "direct:start2";

    private static final String MILO_SERVER_ITEM_2 = "milo-server:myitem2";

    private static final String MILO_CLIENT_BASE = "milo-client:opc.tcp://foo:bar@localhost:@@relay@@"
                                                   + "?allowedSecurityPolicies=None&overrideHost=true&overridePort=true"
                                                   + "&samplingInterval=50&requestedPublishingInterval=100";

    private static final String MILO_CLIENT_ITEM_1
            = MILO_CLIENT_BASE + "&node=" + NodeIds.nodeValue(MiloServerComponent.DEFAULT_NAMESPACE_URI, "myitem1");

    private static final String MILO_CLIENT_ITEM_2
            = MILO_CLIENT_BASE + "&node=" + NodeIds.nodeValue(MiloServerComponent.DEFAULT_NAMESPACE_URI, "myitem2");

    private static final String MOCK_ITEM_1 = "mock:item1";

    private static final String MOCK_LATE = "mock:late";

    private static final String MOCK_RECONNECT_TIMEOUT = "mock:reconnectTimeout";

    private static final String MOCK_UNKNOWN = "mock:unknown";

    private static final String MILO_CLIENT_UNKNOWN
            = MILO_CLIENT_BASE + "&node=" + NodeIds.nodeValue(MiloServerComponent.DEFAULT_NAMESPACE_URI, "unknownItem");

    @EndpointInject(MOCK_ITEM_1)
    protected MockEndpoint item1Endpoint;

    @EndpointInject(MOCK_LATE)
    protected MockEndpoint lateEndpoint;

    @EndpointInject(MOCK_RECONNECT_TIMEOUT)
    protected MockEndpoint reconnectTimeoutEndpoint;

    @EndpointInject(MOCK_UNKNOWN)
    protected MockEndpoint unknownEndpoint;

    @Produce(DIRECT_START_1)
    protected ProducerTemplate producer1;

    @Produce(DIRECT_START_2)
    protected ProducerTemplate producer2;

    @RegisterExtension
    AvailablePortFinder.Port relayPort = AvailablePortFinder.find();

    @RegisterExtension
    AvailablePortFinder.Port lateRelayPort = AvailablePortFinder.find();

    @RegisterExtension
    AvailablePortFinder.Port reconnectTimeoutRelayPort = AvailablePortFinder.find();

    @RegisterExtension
    AvailablePortFinder.Port disposedRelayPort = AvailablePortFinder.find();

    @RegisterExtension
    AvailablePortFinder.Port reportRelayPort = AvailablePortFinder.find();

    private final TcpRelay relay = new TcpRelay();

    private final TcpRelay lateRelay = new TcpRelay();

    private final TcpRelay reconnectTimeoutRelay = new TcpRelay();

    private final TcpRelay disposedRelay = new TcpRelay();

    private final TcpRelay reportRelay = new TcpRelay();

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from(DIRECT_START_1).to(MILO_SERVER_ITEM_1);
                from(DIRECT_START_2).to(MILO_SERVER_ITEM_2);

                // the consumers deliver the current values while they start, so the tests start these routes
                from(throughRelay(MILO_CLIENT_ITEM_1)).routeId("item1").autoStartup(false).to(MOCK_ITEM_1);

                // a node the server refuses, on the same connection
                from(throughRelay(MILO_CLIENT_UNKNOWN)).routeId("unknown").autoStartup(false).to(MOCK_UNKNOWN);

                // its own relay, so its own connection, which the test starts while the relay is down
                from(resolve(MILO_CLIENT_ITEM_1).replace("@@relay@@", Integer.toString(lateRelayPort.getPort())))
                        .routeId("late").autoStartup(false).to(MOCK_LATE);

                // the same, with a delay between two connection attempts shorter than the default
                from(resolve(MILO_CLIENT_ITEM_1).replace("@@relay@@", Integer.toString(reconnectTimeoutRelayPort.getPort()))
                     + "&reconnectTimeout=1000")
                        .routeId("reconnectTimeout").autoStartup(false).to(MOCK_RECONNECT_TIMEOUT);
            }
        };
    }

    /**
     * The URI of a consumer that reaches the server through the relay. These consumers share one connection, which
     * creates the refused node again every second.
     */
    private String throughRelay(final String uri) {
        return resolve(uri).replace("@@relay@@", Integer.toString(relayPort.getPort())) + "&reconnectTimeout=1000";
    }

    @Override
    protected void doPostSetup() throws Exception {
        relay.start(relayPort.getPort(), getServerPort());
    }

    @Override
    protected void cleanupResources() throws Exception {
        // after the context, so that its clients disconnect through the relays
        relay.stop();
        lateRelay.stop();
        reconnectTimeoutRelay.stop();
        disposedRelay.stop();
        reportRelay.stop();
    }

    @Test
    void lostSessionReportsTheNodeAndResendsItsValue() throws Exception {
        producer1.sendBody("Foo");

        item1Endpoint.expectedMessageCount(1);
        testBody(item1Endpoint.message(0), assertGoodValue("Foo"));
        context.getRouteController().startRoute("item1");
        item1Endpoint.assertIsSatisfied();

        // the refused node gets its refusal once, and keeps it through the losses below
        unknownEndpoint.expectedMessageCount(1);
        testBody(unknownEndpoint.message(0),
                value -> assertEquals(StatusCodes.Bad_NodeIdUnknown, value.getStatusCode().getValue()));
        context.getRouteController().startRoute("unknown");
        unknownEndpoint.assertIsSatisfied();
        unknownEndpoint.reset();
        unknownEndpoint.expectedMessageCount(0);
        unknownEndpoint.setSleepForEmptyTest(500);

        final MiloClientEndpoint endpoint = context.getEndpoint(throughRelay(MILO_CLIENT_ITEM_1), MiloClientEndpoint.class);
        final MiloClientConnection connection = endpoint.createConnection();
        try {
            final OpcUaClient client = connection.getOpcUaClient();
            final NodeId sessionId = client.getSession().getSessionId();

            // the connection drops: the node is reported, then the reactivated session resends its unchanged value.
            // The test server answers the Publish requests it still queues for the dropped channel first, one per
            // keep-alive interval, so the resent value reaches the client through its republish of the missed
            // notification, 10 to 20 seconds later
            item1Endpoint.reset();
            item1Endpoint.expectedMessageCount(2);
            item1Endpoint.setResultWaitTime(30_000);
            item1Endpoint.setAssertPeriod(2_000);
            testBody(item1Endpoint.message(0), assertNoCommunication());
            testBody(item1Endpoint.message(1), assertGoodValue("Foo"));
            relay.dropConnections();
            item1Endpoint.assertIsSatisfied();

            // through the same client and session: the connection was not rebuilt, the session not replaced
            assertSame(client, connection.getOpcUaClient());
            assertEquals(sessionId, client.getSession().getSessionId());

            // changes arrive as before: the OPC UA subscription republish after the first connection drop may deliver
            // stale "Foo" notifications after the reset, so we wait for a "Bar" value instead of asserting on
            // message(0) which could race against those late republish deliveries
            item1Endpoint.reset();
            producer1.sendBody("Bar");
            await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
                List<Exchange> exchanges = item1Endpoint.getReceivedExchanges();
                // Find the last good-status exchange and verify its value is "Bar".
                // Using the last good exchange (not anyMatch) ensures that a stale "Foo" republished
                // after the reset cannot satisfy the assertion even if it arrives after "Bar".
                Optional<Exchange> lastGood = exchanges.stream()
                        .filter(e -> {
                            DataValue v = e.getMessage().getBody(DataValue.class);
                            return v != null && v.getStatusCode().isGood();
                        })
                        .reduce((first, second) -> second);
                assertTrue(lastGood.isPresent(), "Expected a good-status value notification after reset, but none arrived");
                DataValue lastGoodValue = lastGood.get().getMessage().getBody(DataValue.class);
                assertEquals("Bar", lastGoodValue.getValue().getValue(),
                        "Expected last good value to be 'Bar' after reset");
            });

            // a second loss reports the node once more
            item1Endpoint.reset();
            item1Endpoint.expectedMessageCount(2);
            item1Endpoint.setResultWaitTime(30_000);
            item1Endpoint.setAssertPeriod(2_000);
            testBody(item1Endpoint.message(0), assertNoCommunication());
            testBody(item1Endpoint.message(1), assertGoodValue("Bar"));
            relay.dropConnections();
            item1Endpoint.assertIsSatisfied();

            assertSame(client, connection.getOpcUaClient());
            assertEquals(sessionId, client.getSession().getSessionId());
            unknownEndpoint.assertIsSatisfied();
        } finally {
            endpoint.releaseConnection(connection);
        }
    }

    @Test
    void refusedNodeIsCreatedOnceTheSessionIsActiveAgain() throws Exception {
        producer1.sendBody("Foo");

        item1Endpoint.expectedMessageCount(1);
        testBody(item1Endpoint.message(0), assertGoodValue("Foo"));
        context.getRouteController().startRoute("item1");
        item1Endpoint.assertIsSatisfied();

        unknownEndpoint.expectedMessageCount(1);
        testBody(unknownEndpoint.message(0),
                value -> assertEquals(StatusCodes.Bad_NodeIdUnknown, value.getStatusCode().getValue()));
        context.getRouteController().startRoute("unknown");
        unknownEndpoint.assertIsSatisfied();

        final MiloClientEndpoint endpoint = context.getEndpoint(throughRelay(MILO_CLIENT_ITEM_1), MiloClientEndpoint.class);
        final MiloClientConnection connection = endpoint.createConnection();
        try {
            final OpcUaClient client = connection.getOpcUaClient();
            final NodeId sessionId = client.getSession().getSessionId();

            // the refused node is not reported, and delivers its value once it is created after the session is back
            unknownEndpoint.reset();
            unknownEndpoint.expectedMessageCount(1);
            unknownEndpoint.setResultWaitTime(60_000);
            unknownEndpoint.setAssertPeriod(2_000);
            testBody(unknownEndpoint.message(0), assertGoodValue("Baz"));
            item1Endpoint.reset();
            item1Endpoint.expectedMessageCount(2);
            item1Endpoint.setResultWaitTime(60_000);
            item1Endpoint.setAssertPeriod(2_000);
            testBody(item1Endpoint.message(0), assertNoCommunication());
            testBody(item1Endpoint.message(1), assertGoodValue("Foo"));

            // the server stays unreachable for longer than the retry interval of the refused node
            relay.stop();
            await().atMost(10, TimeUnit.SECONDS).until(() -> item1Endpoint.getReceivedCounter() >= 1);
            await().during(3, TimeUnit.SECONDS).atMost(5, TimeUnit.SECONDS)
                    .until(() -> unknownEndpoint.getReceivedCounter() == 0);
            // an attempt while the session is lost is skipped: it does not hold the connection until the session is back
            assertSame(client, CompletableFuture.supplyAsync(connection::getOpcUaClient).get(2, TimeUnit.SECONDS));
            template.sendBody("milo-server:unknownItem", "Baz");
            relay.start(relayPort.getPort(), getServerPort());

            unknownEndpoint.assertIsSatisfied();
            item1Endpoint.assertIsSatisfied();

            // the attempts while the session was lost did not rebuild the connection
            assertSame(client, connection.getOpcUaClient());
            assertEquals(sessionId, client.getSession().getSessionId());
        } finally {
            endpoint.releaseConnection(connection);
        }
    }

    @Test
    void consumerStartedWithoutTheServerReportsTheNodeThenReceivesItsValue() throws Exception {
        producer1.sendBody("Foo");

        // the relay is down: the consumer cannot connect and reports its node while it starts
        lateEndpoint.expectedMessageCount(1);
        lateEndpoint.setAssertPeriod(5_000);
        testBody(lateEndpoint.message(0), assertNoCommunication());
        context.getRouteController().startRoute("late");
        lateEndpoint.assertIsSatisfied();

        // the server becomes reachable: the next connection attempt delivers the current value
        lateEndpoint.reset();
        lateEndpoint.expectedMessageCount(1);
        lateEndpoint.setResultWaitTime(60_000);
        lateEndpoint.setAssertPeriod(2_000);
        testBody(lateEndpoint.message(0), assertGoodValue("Foo"));
        lateRelay.start(lateRelayPort.getPort(), getServerPort());
        lateEndpoint.assertIsSatisfied();
    }

    @Test
    void consumerStartedWithoutTheServerConnectsAfterTheConfiguredReconnectTimeout() throws Exception {
        producer1.sendBody("Foo");

        // the relay is down: the consumer reports its node once, while it keeps trying to connect every second
        reconnectTimeoutEndpoint.expectedMessageCount(1);
        reconnectTimeoutEndpoint.setAssertPeriod(3_000);
        testBody(reconnectTimeoutEndpoint.message(0), assertNoCommunication());
        context.getRouteController().startRoute("reconnectTimeout");
        reconnectTimeoutEndpoint.assertIsSatisfied();

        // the server becomes reachable: the next attempt, at most a second later, delivers the current value, long
        // before the default delay of 10 seconds after the first attempt would have passed
        reconnectTimeoutEndpoint.reset();
        reconnectTimeoutEndpoint.expectedMessageCount(1);
        reconnectTimeoutEndpoint.setResultWaitTime(5_000);
        testBody(reconnectTimeoutEndpoint.message(0), assertGoodValue("Foo"));
        reconnectTimeoutRelay.start(reconnectTimeoutRelayPort.getPort(), getServerPort());
        reconnectTimeoutEndpoint.assertIsSatisfied();
    }

    /**
     * A consumer whose monitored items cannot be created because the link to the server went silent tears the
     * connection down and builds it up again without waiting for the session of the failed connection to close: the
     * server does not answer the CloseSession request on that link either, which would hold the consumer until the
     * request times out.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void failedConnectionIsRebuiltWithoutWaitingForItsSessionToClose() throws Exception {
        producer1.sendBody("Foo");

        // a connection of its own through the relay, whose requests time out after a second
        final MiloClientEndpoint endpoint = context.getEndpoint(
                throughRelay(MILO_CLIENT_ITEM_1) + "&requestTimeout=1000", MiloClientEndpoint.class);
        final ScheduledExecutorService reconnectExecutor = Executors.newSingleThreadScheduledExecutor();
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        final SubscriptionManager manager
                = new SubscriptionManager(endpoint.getConfiguration(), reconnectExecutor, executor, 1000);
        try {
            final ExpandedNodeId item = ExpandedNodeId.parse(endpoint.getNode());
            final List<DataValue> values = new CopyOnWriteArrayList<>();
            manager.registerItems(Map.of(item, values::add), 50.0, null, new MonitorFilterConfiguration());
            await().atMost(10, TimeUnit.SECONDS).until(() -> !values.isEmpty());
            assertGoodValue("Foo").accept(values.get(0));
            final OpcUaClient client = manager.getOpcUaClient();
            assertNotNull(client);

            // the link drops silently: the CreateMonitoredItems call of the next consumer times out, which tears the
            // connection down
            relay.silence();
            final List<DataValue> otherValues = new CopyOnWriteArrayList<>();
            final Thread registering = new Thread(
                    () -> manager.registerItems(Map.of(item, otherValues::add), 50.0, null, new MonitorFilterConfiguration()),
                    "register-item");
            registering.start();
            boolean disconnecting = false;
            while (registering.isAlive()) {
                disconnecting |= waitsInDisconnect(registering);
                registering.join(1);
            }
            assertFalse(disconnecting, "The consumer waited for the failed connection to disconnect");

            // the connection is built up again through a new connection of the relay, and both consumers receive the
            // current value from it
            final OpcUaClient replacement = await().atMost(30, TimeUnit.SECONDS)
                    .until(manager::getOpcUaClient, current -> current != null && current != client);
            assertNotSame(client, replacement);
            await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
                assertFalse(otherValues.isEmpty());
                assertGoodValue("Foo").accept(values.get(values.size() - 1));
                assertGoodValue("Foo").accept(otherValues.get(otherValues.size() - 1));
            });
        } finally {
            manager.dispose();
            reconnectExecutor.shutdownNow();
            executor.shutdownNow();
        }
    }

    /**
     * A value that a connection still had queued for delivery when it was replaced does not end the loss report of the
     * connection that replaced it: the node keeps the status of the current connection, whose communication is lost.
     * Another node holds the delivery queue of the first connection (a slow route), so the value of the node waits
     * behind it until the second connection has delivered its values and lost its session.
     */
    @Test
    @Timeout(value = 90, unit = TimeUnit.SECONDS)
    void valueOfAReplacedConnectionDoesNotEndTheLossReportOfItsReplacement() throws Exception {
        producer1.sendBody("Foo");
        producer2.sendBody("Slow");

        // a connection of its own through the relay, whose requests time out after a second
        final MiloClientEndpoint endpoint = context.getEndpoint(
                throughRelay(MILO_CLIENT_ITEM_1) + "&requestTimeout=1000", MiloClientEndpoint.class);
        final MiloClientEndpoint slowEndpoint = context.getEndpoint(
                throughRelay(MILO_CLIENT_ITEM_2) + "&requestTimeout=1000", MiloClientEndpoint.class);
        final ScheduledExecutorService reconnectExecutor = Executors.newSingleThreadScheduledExecutor();
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        final SubscriptionManager manager
                = new SubscriptionManager(endpoint.getConfiguration(), reconnectExecutor, executor, 1000);
        final CountDownLatch slowRouteBusy = new CountDownLatch(1);
        final CountDownLatch slowRouteDone = new CountDownLatch(1);
        Thread registering = null;
        try {
            final ExpandedNodeId item = ExpandedNodeId.parse(endpoint.getNode());
            final ExpandedNodeId slowItem = ExpandedNodeId.parse(slowEndpoint.getNode());
            final List<DataValue> values = new CopyOnWriteArrayList<>();
            manager.registerItems(Map.of(item, values::add), 50.0, null, new MonitorFilterConfiguration());
            final List<UInteger> slowHandles = manager.registerItems(Map.of(slowItem, value -> {
                if ("Busy".equals(value.getValue().getValue())) {
                    slowRouteBusy.countDown();
                    try {
                        slowRouteDone.await(60, TimeUnit.SECONDS);
                    } catch (final InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }), 50.0, null, new MonitorFilterConfiguration());
            await().atMost(10, TimeUnit.SECONDS).until(() -> !values.isEmpty());
            final OpcUaClient client = manager.getOpcUaClient();
            final OpcUaSubscription subscription = client.getSubscriptions().get(0);

            // the slow route holds the delivery queue of the first connection, and the new value of the node is queued
            // behind it
            producer2.sendBody("Busy");
            assertTrue(slowRouteBusy.await(10, TimeUnit.SECONDS), "The slow route did not receive its value");
            producer1.sendBody("Bar");
            await().atMost(10, TimeUnit.SECONDS).until(() -> subscription.getDeliveryQueue().getQueueSize() >= 1);
            // the slow consumer stops, so the second connection does not wait for its route
            manager.unregisterItems(slowHandles);

            // the link drops silently: the CreateMonitoredItems call of the next consumer times out, which tears the
            // first connection down (its loss report is queued behind the value) and builds the second one
            relay.silence();
            final int before = values.size();
            registering = new Thread(
                    () -> manager.registerItems(Map.of(slowItem, value -> {
                    }), 50.0, null, new MonitorFilterConfiguration()),
                    "register-item");
            registering.start();
            await().atMost(30, TimeUnit.SECONDS)
                    .until(manager::getOpcUaClient, current -> current != null && current != client);
            await().atMost(10, TimeUnit.SECONDS).until(() -> values.size() > before);
            assertGoodValue("Bar").accept(values.get(values.size() - 1));

            // the second connection loses its session and gets no new one: the node reports the loss
            relay.stop();
            await().atMost(30, TimeUnit.SECONDS).until(() -> isNoCommunication(values.get(values.size() - 1)));

            // the slow route completes, and the first connection delivers what it still had queued
            slowRouteDone.countDown();
            await().atMost(10, TimeUnit.SECONDS).until(() -> subscription.getDeliveryQueue().getQueueSize() == 0
                    && subscription.getDeliveryQueue().getPending() == 0);

            assertTrue(isNoCommunication(values.get(values.size() - 1)),
                    "The node ends with a value of the replaced connection while communication is lost: " + values);
        } finally {
            slowRouteDone.countDown();
            manager.dispose();
            reconnectExecutor.shutdownNow();
            executor.shutdownNow();
            if (registering != null) {
                registering.join(10000);
            }
        }
    }

    private static boolean isNoCommunication(final DataValue value) {
        return value.getStatusCode().getValue() == StatusCodes.Bad_NoCommunication;
    }

    /**
     * The report of a consumer that starts while the server cannot be reached runs its route, which can wait for a
     * request of the same connection, here a write once the connection is up, as a redelivery does. The outcome of the
     * request does not wait for the thread that delivers the report, also when the pool that completes the requests has
     * a single thread, as on a machine with one processor.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void consumerThatWaitsForAWriteOnItsLossReportCompletesWithOneThread() throws Exception {
        producer1.sendBody("Foo");

        final MiloClientEndpoint endpoint = context.getEndpoint(
                resolve(MILO_CLIENT_ITEM_1).replace("@@relay@@", Integer.toString(reportRelayPort.getPort())),
                MiloClientEndpoint.class);
        final ScheduledExecutorService reconnectExecutor = Executors.newSingleThreadScheduledExecutor();
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        // the relay is down: the manager cannot connect
        final SubscriptionManager manager
                = new SubscriptionManager(endpoint.getConfiguration(), reconnectExecutor, executor, 200);
        final CountDownLatch connected = new CountDownLatch(1);
        final CompletableFuture<Object> write = new CompletableFuture<>();
        try {
            final ExpandedNodeId item = ExpandedNodeId.parse(endpoint.getNode());
            manager.registerItems(Map.of(item, value -> {
                if (value.getStatusCode().getValue() != StatusCodes.Bad_NoCommunication || write.isDone()) {
                    return;
                }
                try {
                    if (!connected.await(30, TimeUnit.SECONDS)) {
                        throw new TimeoutException("The connection did not come up");
                    }
                    write.complete(manager.write(item, new DataValue(new Variant("Bar"))).get(10, TimeUnit.SECONDS));
                } catch (final Exception e) {
                    write.completeExceptionally(e);
                }
            }), 50.0, null, new MonitorFilterConfiguration());

            reportRelay.start(reportRelayPort.getPort(), getServerPort());
            await().atMost(30, TimeUnit.SECONDS).until(() -> manager.getOpcUaClient() != null);
            connected.countDown();

            final Object status = assertDoesNotThrow(() -> write.get(30, TimeUnit.SECONDS),
                    "The write of the consumer did not complete: its outcome waits for the thread that delivers the report");
            assertEquals(StatusCode.GOOD, status);
        } finally {
            connected.countDown();
            manager.dispose();
            reconnectExecutor.shutdownNow();
            executor.shutdownNow();
        }
    }

    /**
     * A connection that the manager completes after it has been disposed is closed: the manager no longer holds it, so
     * nothing else would close its session.
     */
    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void connectionCompletedAfterDisposeIsClosed() throws Exception {
        final MiloClientEndpoint endpoint = context.getEndpoint(
                resolve(MILO_CLIENT_ITEM_1).replace("@@relay@@", Integer.toString(disposedRelayPort.getPort())),
                MiloClientEndpoint.class);
        final AtomicReference<Thread> reconnectThread = new AtomicReference<>();
        final ScheduledExecutorService reconnectExecutor = Executors.newSingleThreadScheduledExecutor(task -> {
            final Thread thread = new Thread(task, "reconnect");
            reconnectThread.set(thread);
            return thread;
        });
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        // the reconnect thread waits until the relay listens
        final CountDownLatch listening = new CountDownLatch(1);
        reconnectExecutor.submit(() -> {
            listening.await();
            return null;
        });
        // the relay is down: the first attempt fails and the manager connects again on the reconnect thread
        final SubscriptionManager manager
                = new SubscriptionManager(endpoint.getConfiguration(), reconnectExecutor, executor, 100);
        try {
            disposedRelay.listen(disposedRelayPort.getPort());
            listening.countDown();

            // the manager is disposed while it connects through the relay, which accepts the connection only then
            await().atMost(10, TimeUnit.SECONDS).until(() -> connects(reconnectThread.get()));
            manager.dispose();
            disposedRelay.relay(getServerPort());
            reconnectExecutor.submit(() -> {
            }).get(30, TimeUnit.SECONDS);
            assertTrue(disposedRelay.accepted() >= 2, "The manager did not connect after it was disposed");

            await().atMost(10, TimeUnit.SECONDS).until(() -> !disposedRelay.isRelaying());
        } finally {
            manager.dispose();
            reconnectExecutor.shutdownNow();
            executor.shutdownNow();
        }
    }

    private static boolean connects(final Thread thread) {
        return Arrays.stream(thread.getStackTrace())
                .anyMatch(frame -> frame.getClassName().equals(SubscriptionManager.class.getName())
                        && frame.getMethodName().equals("performConnect"));
    }

    private static boolean waitsInDisconnect(final Thread thread) {
        return Arrays.stream(thread.getStackTrace())
                .anyMatch(frame -> frame.getClassName().equals(OpcUaClient.class.getName())
                        && frame.getMethodName().equals("disconnect"));
    }
}
