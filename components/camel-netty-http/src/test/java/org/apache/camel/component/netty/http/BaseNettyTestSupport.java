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
package org.apache.camel.component.netty.http;

import java.util.Collection;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import io.netty.buffer.ByteBufAllocator;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.nio.NioIoHandler;
import io.netty.util.concurrent.DefaultThreadFactory;
import io.netty.util.concurrent.Future;
import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.logging.log4j.core.LogEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Base test class for Netty.
 */
public class BaseNettyTestSupport extends CamelTestSupport {
    protected static final Logger LOG = LoggerFactory.getLogger(BaseNettyTestSupport.class);

    // Event loops shared by all the tests of the JVM. A server stops the event loops it creates with the 2 s quiet
    // period of Netty and waits up to shutdownTimeout (100 ms) for each of them, so every server stop would wait
    // 200 ms. The server and the producer do not stop event loops they are given; the component stops a configured
    // worker group, so these ignore shutdownGracefully and their daemon threads end with the JVM.
    // A stopped netty-http server only closes its listening channel: the connections it accepted were closed by the
    // shutdown of its own worker group. With the shared event loops they stay open, so a client must not reuse a
    // connection after the server is stopped or suspended.
    private static final EventLoopGroup SHARED_BOSS_GROUP = new SharedEventLoopGroup(1, "NettyTestSharedBoss");
    private static final EventLoopGroup SHARED_WORKER_GROUP = new SharedEventLoopGroup(0, "NettyTestSharedWorker");

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    @BeforeAll
    public static void startLeakDetection() {
        System.setProperty("io.netty.leakDetection.maxRecords", "100");
        System.setProperty("io.netty.leakDetection.acquireAndReleaseOnly", "true");
        System.setProperty("io.netty.leakDetection.targetRecords", "100");
        LogCaptureAppender.reset();
    }

    @AfterAll
    public static void verifyNoLeaks() {
        //Force GC to bring up leaks
        System.gc();
        //Kick leak detection logging
        ByteBufAllocator.DEFAULT.buffer(1).release();
        Collection<LogEvent> events = LogCaptureAppender.getEvents();
        if (!events.isEmpty()) {
            String message = "Leaks detected while running tests: " + events;
            // Just write the message into log to help debug
            for (LogEvent event : events) {
                LOG.info(event.getMessage().getFormattedMessage());
            }
            LogCaptureAppender.reset();
            throw new AssertionError(message);
        }
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getPropertiesComponent().setLocation("ref:prop");
        if (isUseSharedEventLoopGroups()) {
            useSharedEventLoopGroups(context);
        }
        return context;
    }

    /**
     * Makes the netty-http component of the context use the event loops shared by all the tests.
     */
    static void useSharedEventLoopGroups(CamelContext context) {
        NettyHttpConfiguration configuration = context.getComponent("netty-http", NettyHttpComponent.class)
                .getConfiguration();
        configuration.setBossGroup(SHARED_BOSS_GROUP);
        configuration.setWorkerGroup(SHARED_WORKER_GROUP);
    }

    /**
     * Whether the netty-http component uses event loops shared by all the tests, so that stopping a server does not
     * wait for its event loops. Return false when the test needs the event loops of the endpoint options, such as
     * workerCount.
     */
    protected boolean isUseSharedEventLoopGroups() {
        return true;
    }

    @BindToRegistry("prop")
    public Properties loadProp() {

        Properties prop = new Properties();
        prop.setProperty("port", Integer.toString(getPort()));

        return prop;
    }

    protected int getPort() {
        return port.getPort();
    }

    private static final class SharedEventLoopGroup extends MultiThreadIoEventLoopGroup {

        SharedEventLoopGroup(int threads, String name) {
            super(threads, new DefaultThreadFactory(name, true), NioIoHandler.newFactory());
        }

        @Override
        public Future<?> shutdownGracefully(long quietPeriod, long timeout, TimeUnit unit) {
            // shared by the tests: never shut down
            return terminationFuture();
        }
    }

}
