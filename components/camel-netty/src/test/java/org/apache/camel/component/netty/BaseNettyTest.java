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
package org.apache.camel.component.netty;

import java.util.Collection;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import io.netty.buffer.ByteBufAllocator;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.nio.NioIoHandler;
import io.netty.util.ResourceLeakDetector;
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
 *
 */
public abstract class BaseNettyTest extends CamelTestSupport {

    private static final Logger LOG = LoggerFactory.getLogger(BaseNettyTest.class);

    // Event loops shared by all the tests of the JVM. A TCP server stops the event loops it creates with the 2 s quiet
    // period of Netty and waits up to shutdownTimeout (100 ms) for each of them, so every server stop would wait
    // 200 ms, and every producer and server (TCP, UDP and clientMode) would create its own event loops. The servers and
    // the producers do not stop event loops they are given; the component stops a configured worker group, so the
    // shared groups ignore shutdownGracefully and their daemon threads end with the JVM.
    private static final EventLoopGroup SHARED_BOSS_GROUP = new SharedEventLoopGroup(1, "NettyTestSharedBoss");
    private static final EventLoopGroup SHARED_WORKER_GROUP = new SharedEventLoopGroup(0, "NettyTestSharedWorker");

    @RegisterExtension
    protected AvailablePortFinder.Port port = AvailablePortFinder.find();

    @BeforeAll
    public static void startLeakDetection() {
        System.setProperty("io.netty.leakDetection.maxRecords", "100");
        System.setProperty("io.netty.leakDetection.acquireAndReleaseOnly", "true");
        System.setProperty("io.netty.leakDetection.targetRecords", "100");
        LogCaptureAppender.captureLeakReports();
        LogCaptureAppender.reset();
    }

    @AfterAll
    public static void verifyNoLeaks() throws InterruptedException {
        // Force GC to bring up leaks. A leak is reported once the buffer is collected, by an allocation that the
        // detector tracks: below PARANOID it tracks 1 in 128 or none (the build sets DISABLED, PARANOID with -Pleaks),
        // so a full GC after every test class would cost more than it finds.
        if (ResourceLeakDetector.getLevel() == ResourceLeakDetector.Level.PARANOID) {
            LogCaptureAppender.collectLeakedBuffers();
        }
        // Kick leak detection logging
        ByteBufAllocator.DEFAULT.buffer(1).release();
        Collection<LogEvent> events = LogCaptureAppender.getEvents(ResourceLeakDetector.class);
        if (!events.isEmpty()) {
            String message = "Leaks detected while running tests: " + events;
            // Just write the message into log to help debug
            for (LogEvent event : events) {
                LOG.info(event.getMessage().toString());
            }
            throw new AssertionError(message);
        }
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getPropertiesComponent().setLocation("ref:prop");
        if (isUseSharedEventLoopGroups()) {
            NettyConfiguration configuration = context.getComponent("netty", NettyComponent.class).getConfiguration();
            configuration.setBossGroup(SHARED_BOSS_GROUP);
            configuration.setWorkerGroup(SHARED_WORKER_GROUP);
        }
        return context;
    }

    /**
     * Whether the netty component uses event loops shared by all the tests, so that stopping a server does not wait for
     * its event loops. Return false when the test needs the event loops of the endpoint options, such as workerCount or
     * nativeTransport (which a configured group ignores), tests how an endpoint stops its own event loops, or registers
     * a netty component of its own (createCamelContext has already created the default one).
     */
    protected boolean isUseSharedEventLoopGroups() {
        return true;
    }

    @BindToRegistry("prop")
    public Properties loadProperties() {

        Properties prop = new Properties();
        prop.setProperty("port", Integer.toString(getPort()));

        return prop;
    }

    protected int getPort() {
        return port.getPort();
    }

    protected String byteArrayToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    protected byte[] fromHexString(String hexstr) {
        byte data[] = new byte[hexstr.length() / 2];
        int i = 0;
        for (int n = hexstr.length(); i < n; i += 2) {
            data[i / 2] = (Integer.decode("0x" + hexstr.charAt(i) + hexstr.charAt(i + 1))).byteValue();
        }
        return data;
    }

    private static final class SharedEventLoopGroup extends MultiThreadIoEventLoopGroup {

        SharedEventLoopGroup(int threads, String name) {
            super(threads, new DefaultThreadFactory(name, true), NioIoHandler.newFactory());
        }

        @Override
        public Future<?> shutdownGracefully(long quietPeriod, long timeout, TimeUnit unit) {
            // shared by the tests: never shut down. The no-arg shutdownGracefully() delegates to this method. The
            // returned future never completes, so do not wait on it
            return terminationFuture();
        }
    }

}
