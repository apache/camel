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

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.VertxBuilder;
import io.vertx.core.VertxOptions;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component("vertx")
public class VertxComponent extends DefaultComponent {

    private static final Logger LOG = LoggerFactory.getLogger(VertxComponent.class);

    private volatile boolean createdVertx;

    @Metadata(label = "advanced",
              description = "A custom Vert.x VertxBuilder that the component creates its Vert.x instance with, such as a"
                            + " builder with a cluster manager, metrics or tracing. The vertxOptions option is not applied"
                            + " to it. Setting host or port makes the component build a clustered instance with it, but"
                            + " their values are not passed to the builder. Not used when the vertx option is set.")
    private VertxBuilder vertxFactory;
    @Metadata(autowired = true,
              description = "The Vert.x instance whose event bus the component uses, such as the instance the application"
                            + " already has. The component does not close it when it stops. When not set, the component"
                            + " creates its own Vert.x instance, which it closes when it stops; the host, port, timeout,"
                            + " vertxOptions and vertxFactory options only apply to an instance that the component"
                            + " creates.")
    private Vertx vertx;
    @Metadata(description = "The host that the event bus binds to for the messages between the cluster nodes, when the"
                            + " component creates a clustered Vert.x instance. Setting it makes the component create a"
                            + " clustered instance, which needs a Vert.x cluster manager (such as vertx-hazelcast) on the"
                            + " classpath. When not set, the event bus binds to the host of the cluster manager. Not used"
                            + " when the vertx or vertxOptions option is set.")
    private String host;
    @Metadata(description = "The port that the event bus listens on for the messages between the cluster nodes, when the"
                            + " component creates a clustered Vert.x instance. A port above 0 makes the component create a"
                            + " clustered instance, which needs a Vert.x cluster manager (such as vertx-hazelcast) on the"
                            + " classpath. When not set (0), a clustered event bus uses a random port. Not used when the"
                            + " vertx or vertxOptions option is set.")
    private int port;
    @Metadata(defaultValue = "60",
              description = "The time in seconds to wait for a clustered Vert.x instance, which the component creates, to"
                            + " be ready. The component fails to start when the instance is not ready in time. Must be a"
                            + " positive number. Not used for a non-clustered instance.")
    private int timeout = 60;
    @Metadata(description = "The VertxOptions that the component creates its Vert.x instance with. When set, the host and"
                            + " port options are not used, and the component creates a non-clustered instance. Not used"
                            + " when the vertx or vertxFactory option is set.")
    private VertxOptions vertxOptions;

    public VertxComponent() {
    }

    public VertxComponent(CamelContext context) {
        super(context);
    }

    public VertxBuilder getVertxFactory() {
        return vertxFactory;
    }

    /**
     * A custom Vert.x VertxBuilder that the component creates its Vert.x instance with, such as a builder with a
     * cluster manager, metrics or tracing. The vertxOptions option is not applied to it. Setting host or port makes the
     * component build a clustered instance with it, but their values are not passed to the builder. Not used when the
     * vertx option is set.
     */
    public void setVertxFactory(VertxBuilder vertxFactory) {
        this.vertxFactory = vertxFactory;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host that the event bus binds to for the messages between the cluster nodes, when the component creates a
     * clustered Vert.x instance. Setting it makes the component create a clustered instance, which needs a Vert.x
     * cluster manager (such as vertx-hazelcast) on the classpath. When not set, the event bus binds to the host of the
     * cluster manager. Not used when the vertx or vertxOptions option is set.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * The port that the event bus listens on for the messages between the cluster nodes, when the component creates a
     * clustered Vert.x instance. A port above 0 makes the component create a clustered instance, which needs a Vert.x
     * cluster manager (such as vertx-hazelcast) on the classpath. When not set (0), a clustered event bus uses a random
     * port. Not used when the vertx or vertxOptions option is set.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public VertxOptions getVertxOptions() {
        return vertxOptions;
    }

    /**
     * The VertxOptions that the component creates its Vert.x instance with. When set, the host and port options are not
     * used, and the component creates a non-clustered instance. Not used when the vertx or vertxFactory option is set.
     */
    public void setVertxOptions(VertxOptions vertxOptions) {
        this.vertxOptions = vertxOptions;
    }

    public Vertx getVertx() {
        return vertx;
    }

    /**
     * The Vert.x instance whose event bus the component uses, such as the instance the application already has. The
     * component does not close it when it stops. When not set, the component creates its own Vert.x instance, which it
     * closes when it stops; the host, port, timeout, vertxOptions and vertxFactory options only apply to an instance
     * that the component creates.
     */
    public void setVertx(Vertx vertx) {
        this.vertx = vertx;
    }

    public int getTimeout() {
        return timeout;
    }

    /**
     * The time in seconds to wait for a clustered Vert.x instance, which the component creates, to be ready. The
     * component fails to start when the instance is not ready in time. Must be a positive number. Not used for a
     * non-clustered instance.
     */
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        VertxEndpoint endpoint = new VertxEndpoint(uri, this, remaining);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (vertx == null) {

            boolean clustered = false;

            // the derived options and builder are kept in local variables, so the options of the user are left as
            // they were configured, and a restart of the component builds its Vert.x from them again
            VertxOptions options = vertxOptions;
            if (options == null) {
                options = new VertxOptions();
                if (ObjectHelper.isNotEmpty(host)) {
                    options.getEventBusOptions().setHost(host);
                    clustered = true;
                }
                if (port > 0) {
                    options.getEventBusOptions().setPort(port);
                    clustered = true;
                }
            }

            VertxBuilder builder = vertxFactory;
            if (builder == null) {
                builder = Vertx.builder().with(options);
            }

            // we are creating vertx so we should handle its lifecycle
            createdVertx = true;

            final CountDownLatch latch = new CountDownLatch(1);
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            // the callback writes here rather than to the field, so a build that completes after the timeout
            // cannot leave a half-published Vert.x behind
            final AtomicReference<Vertx> created = new AtomicReference<>();
            Future<Vertx> clusteredVertx = null;

            // lets using a host / port if a host name is specified
            if (clustered) {
                if (timeout <= 0) {
                    throw new IllegalArgumentException(
                            "The timeout option must be a positive number of seconds, was: " + timeout);
                }

                LOG.info("Creating Clustered Vertx {}:{}", options.getEventBusOptions().getHost(),
                        options.getEventBusOptions().getPort());
                // use the async api as we want to wait for the eventbus to be ready before we are in started state
                clusteredVertx = builder.buildClustered();
                clusteredVertx.onComplete(event -> {
                    if (event.cause() != null) {
                        failure.set(event.cause());
                    } else if (event.succeeded()) {
                        created.set(event.result());
                    }

                    latch.countDown();
                });
            } else {
                LOG.info("Creating Non-Clustered Vertx");
                created.set(builder.build());
                latch.countDown();
            }

            if (latch.getCount() > 0) {
                LOG.info("Waiting for EventBus to be ready using {} sec as timeout", timeout);
                if (!latch.await(timeout, TimeUnit.SECONDS)) {
                    // the build is still running: a node that joins the cluster after we gave up would keep its
                    // event-loop threads alive with nobody left to close it. onSuccess also fires at once if the
                    // future completed between the await and this registration, so no window is left open
                    clusteredVertx.onSuccess(v -> {
                        LOG.warn("Closing the Vert.x that became ready after the timeout of {} seconds,"
                                 + " as the component start has already failed",
                                timeout);
                        v.close();
                    });
                    throw new IllegalStateException(
                            "The Vert.x EventBus was not ready within the timeout of " + timeout + " seconds");
                }
            }

            // the component must not reach the started state with a half-built Vert.x: every endpoint created
            // afterwards would dereference it
            if (failure.get() != null) {
                throw new IllegalStateException(
                        "Error creating Clustered Vertx " + host + ":" + port, failure.get());
            }
            if (created.get() == null) {
                throw new IllegalStateException("The Vert.x instance was not created");
            }

            vertx = created.get();
            LOG.info("EventBus is ready: {}", vertx);
        } else {
            LOG.debug("Using Vertx instance set on the component level.");
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        if (createdVertx) {
            // the component created this Vert.x, so it forgets it again: the next start creates a new one
            // instead of reusing the closed instance
            Vertx created = vertx;
            vertx = null;
            createdVertx = false;
            if (created != null) {
                LOG.info("Stopping Vertx {}", created);
                created.close();
            }
        }
    }
}
