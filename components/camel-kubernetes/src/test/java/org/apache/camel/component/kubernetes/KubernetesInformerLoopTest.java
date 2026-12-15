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
package org.apache.camel.component.kubernetes;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.ConfigMapBuilder;
import io.fabric8.kubernetes.client.NamespacedKubernetesClient;
import io.fabric8.kubernetes.client.server.mock.KubernetesMockServer;
import org.apache.camel.support.service.ServiceSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The updates that {@link KubernetesInformerLoop} calls back for. The informer calls the handler in the order of the
 * events, so the first update it calls back for tells whether an earlier event was taken as an update.
 */
class KubernetesInformerLoopTest {

    private static final Logger LOG = LoggerFactory.getLogger(KubernetesInformerLoopTest.class);

    private WatchControlDispatcher dispatcher;
    private KubernetesMockServer server;
    private NamespacedKubernetesClient client;
    private final ServiceSupport service = new ServiceSupport() {
    };
    private final BlockingQueue<String> updates = new LinkedBlockingQueue<>();
    private KubernetesInformerLoop<ConfigMap> loop;
    private Thread thread;

    @BeforeEach
    void setUp() {
        dispatcher = new WatchControlDispatcher("/api/v1/namespaces/test/configmaps");
        server = WatchControlDispatcher.createServer(dispatcher);
        client = server.createClient();
        create("my-a");
        create("my-b");
        create("other");
    }

    @AfterEach
    void tearDown() throws Exception {
        service.stop();
        // After loop.stop() and thread.join(), the informer has stopped, but fabric8 cancels its
        // HTTP streaming request asynchronously on a ForkJoin pool thread. Wait for every opened
        // watch to close before closing the client: this verifies that loop.stop() actually closed
        // its watches, not client.close(). Even after the WebSocket protocol closes, the underlying
        // Vert.x HTTP connection may still be draining; if httpServer.close() times out in that
        // narrow window, suppress the teardown exception since the test already asserted.
        try {
            if (thread != null) {
                // Stop the loop (stops the informer, releases the wait latch) and join the thread.
                loop.stop();
                thread.join(20000);
                assertFalse(thread.isAlive(), "Loop thread still alive after 20s — possible deadlock in stop()");
            }
            if (dispatcher.openWatchCount() > 0) {
                await().atMost(Duration.ofSeconds(10))
                        .until(() -> dispatcher.activeWatchCount() == 0);
            }
        } finally {
            client.close();
            try {
                server.destroy();
            } catch (IllegalStateException e) {
                // Vert.x httpServer.close() timed out: the TCP layer was still draining.
                // The test body has already asserted correctly.
                LOG.warn("Mock server teardown timed out (expected async TCP drain race): {}", e.getMessage());
            }
        }
    }

    @Test
    void testOnlyAnUpdateOfAMatchingResourceIsAnUpdate() throws Exception {
        start();
        dispatcher.awaitOpenWatches(1);

        update("other");
        create("my-c");
        client.configMaps().withName("my-a").delete();
        update("my-b");

        assertEquals("my-b", updates.poll(20, TimeUnit.SECONDS));
    }

    /**
     * The names to watch can grow while the informer runs: a task that reloads the CamelContext also watches the
     * secrets or config maps that a properties function looked up, which it can do after the informer listed them. The
     * first update of such a resource is an update, not a new resource.
     */
    @Test
    void testFirstUpdateOfAResourceThatMatchesAfterItWasListedIsAnUpdate() throws Exception {
        Set<String> names = ConcurrentHashMap.newKeySet();
        start(name -> name.startsWith("my-") || names.contains(name), updates::add);
        dispatcher.awaitOpenWatches(1);
        // The mock server sends the existing resources again when the watch opens, which the API server does not do
        // for a watch from the resource version of the list. Once this update is reported, the informer has handled
        // them, as it calls back in the order of the events.
        update("my-a");
        assertEquals("my-a", updates.poll(20, TimeUnit.SECONDS));

        names.add("other");
        update("other");

        assertEquals("other", updates.poll(20, TimeUnit.SECONDS));
    }

    @Test
    void testResourcesListedAgainAfterGoneAreUpdatesOnlyWhenChanged() throws Exception {
        dispatcher.holdFirstWatch();
        start();
        dispatcher.awaitOpenWatches(1);

        // not sent to the held watch
        update("my-b");
        dispatcher.closeHeldWatchWithGone();
        dispatcher.awaitOpenWatches(2);
        update("my-a");

        // my-a was listed again unchanged before it was updated
        assertEquals("my-b", updates.poll(20, TimeUnit.SECONDS));
        assertEquals("my-a", updates.poll(20, TimeUnit.SECONDS));
    }

    /**
     * After a watch error other than 410 Gone, the informer lists and watches the resources again by itself, and
     * reports an update made in between.
     */
    @Test
    void testUpdateMadeBeforeAWatchErrorOtherThanGoneIsReported() throws Exception {
        dispatcher.holdFirstWatch();
        start();
        dispatcher.awaitOpenWatches(1);

        // not sent to the held watch
        update("my-b");
        dispatcher.sendInvalidObjectOnHeldWatch();
        dispatcher.awaitOpenWatches(2);
        update("my-a");

        assertEquals("my-b", updates.poll(20, TimeUnit.SECONDS));
        assertEquals("my-a", updates.poll(20, TimeUnit.SECONDS));
    }

    /**
     * A watch error other than 410 Gone while the handler is busy, for example with a reload, and an update is queued
     * behind it: the informer is not stopped, so the queued update is not dropped, and the busy handler is not
     * interrupted. A stopped informer would drop the queued update, and a new one would not report it, as the store
     * already holds its resource version.
     */
    @Test
    void testUpdateQueuedWhileTheHandlerIsBusyIsReportedAfterAWatchError() throws Exception {
        CountDownLatch inHandler = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        start(name -> {
            if ("my-a".equals(name)) {
                inHandler.countDown();
                try {
                    release.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    interrupted.set(true);
                    Thread.currentThread().interrupt();
                }
            }
            updates.add(name);
        });
        dispatcher.awaitOpenWatches(1);

        update("my-a");
        assertTrue(inHandler.await(20, TimeUnit.SECONDS), "my-a was not reported");
        // received by the informer, and queued behind the busy handler
        update("my-b");
        dispatcher.sendInvalidObjectOnLastOpenWatch();
        // the Kubernetes client closes the watch while the handler is still busy
        dispatcher.awaitClosedWatches(1);
        release.countDown();
        // the informer lists and watches again (on the executor of its handler, so once the handler is done)
        dispatcher.awaitOpenWatches(2);

        assertEquals("my-a", updates.poll(20, TimeUnit.SECONDS));
        assertEquals("my-b", updates.poll(20, TimeUnit.SECONDS), "the queued update of my-b was dropped");
        assertFalse(interrupted.get(), "the busy handler was interrupted");
    }

    @Test
    void testStopEndsTheLoop() throws Exception {
        start();
        dispatcher.awaitOpenWatches(1);
        update("my-a");
        assertEquals("my-a", updates.poll(20, TimeUnit.SECONDS));

        service.stop();
        loop.stop();

        thread.join(20000);
        assertFalse(thread.isAlive(), "the loop still runs after the service was stopped");
    }

    /**
     * The service starts a new loop when it is started again, so a loop that is stopped ends even when the service runs
     * again.
     */
    @Test
    void testStopEndsTheLoopWhileTheServiceRuns() throws Exception {
        start();
        dispatcher.awaitOpenWatches(1);
        update("my-a");
        assertEquals("my-a", updates.poll(20, TimeUnit.SECONDS));

        loop.stop();

        thread.join(10000);
        assertFalse(thread.isAlive(), "the stopped loop still runs");
    }

    /**
     * A stop while the informer lists the resources, before it watches them, ends the loop without watching.
     */
    @Test
    void testStopWhileTheInformerStartsEndsTheLoop() throws Exception {
        dispatcher.delayNextList(3);
        start();
        dispatcher.awaitListRequest();

        service.stop();
        loop.stop();

        thread.join(20000);
        assertFalse(thread.isAlive(), "the loop still runs after the service was stopped");
        // past the delay of the list, after which a watch would start
        await().during(Duration.ofSeconds(4)).atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertEquals(0, dispatcher.watchRequests(), "the stopped loop watched the resources"));
    }

    private void start() {
        start(updates::add);
    }

    private void start(Consumer<String> onUpdate) {
        start(name -> name.startsWith("my-"), onUpdate);
    }

    private void start(Predicate<String> nameFilter, Consumer<String> onUpdate) {
        service.start();
        loop = new KubernetesInformerLoop<>(
                service, "ConfigMaps", ConfigMap.class, client.configMaps(), client.getKubernetesSerialization(),
                nameFilter, c -> onUpdate.accept(c.getMetadata().getName()));
        thread = new Thread(loop::run, "informer-loop");
        thread.start();
    }

    private void create(String name) {
        client.configMaps().resource(new ConfigMapBuilder().withNewMetadata().withName(name).endMetadata()
                .addToData("greeting", "one").build()).create();
    }

    private void update(String name) {
        client.configMaps().withName(name).edit(c -> new ConfigMapBuilder(c).addToData("greeting", "two").build());
    }
}
