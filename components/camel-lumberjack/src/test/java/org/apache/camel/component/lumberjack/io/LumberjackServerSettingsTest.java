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
package org.apache.camel.component.lumberjack.io;

import java.util.concurrent.Executors;

import io.netty.channel.ChannelOption;
import io.netty.channel.MultithreadEventLoopGroup;
import io.netty.util.concurrent.MultithreadEventExecutorGroup;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies that the server creates its thread groups and its server socket with the configured worker count, maximum
 * pool size and backlog, and that each count goes to its own thread group.
 */
public class LumberjackServerSettingsTest {

    @Test
    public void defaults() throws Exception {
        LumberjackServer server = newServer();
        assertEquals(LumberjackServer.DEFAULT_WORKER_COUNT, server.getWorkerCount());
        assertEquals(LumberjackServer.DEFAULT_MAXIMUM_POOL_SIZE, server.getMaximumPoolSize());
        assertEquals(LumberjackServer.DEFAULT_BACKLOG, server.getBacklog());
        assertSettingsApplied(server, 16, 16, 100);
    }

    @Test
    public void configuredWorkerCountMaximumPoolSizeAndBacklog() throws Exception {
        LumberjackServer server = newServer();
        server.setWorkerCount(3);
        server.setMaximumPoolSize(5);
        server.setBacklog(7);
        assertSettingsApplied(server, 3, 5, 7);
    }

    @Test
    public void workerCountDoesNotChangeMaximumPoolSize() throws Exception {
        LumberjackServer server = newServer();
        server.setWorkerCount(2);
        assertSettingsApplied(server, 2, 16, 100);
    }

    @Test
    public void maximumPoolSizeDoesNotChangeWorkerCount() throws Exception {
        LumberjackServer server = newServer();
        server.setMaximumPoolSize(4);
        assertSettingsApplied(server, 16, 4, 100);
    }

    @Test
    public void invalidValuesAreRejected() {
        LumberjackServer server = newServer();
        assertThrows(IllegalArgumentException.class, () -> server.setWorkerCount(0));
        assertThrows(IllegalArgumentException.class, () -> server.setWorkerCount(-1));
        assertThrows(IllegalArgumentException.class, () -> server.setMaximumPoolSize(0));
        assertThrows(IllegalArgumentException.class, () -> server.setMaximumPoolSize(-1));
        assertThrows(IllegalArgumentException.class, () -> server.setBacklog(0));
        assertThrows(IllegalArgumentException.class, () -> server.setBacklog(-5));
    }

    private static LumberjackServer newServer() {
        return new LumberjackServer(
                "127.0.0.1", 0, null, Executors.defaultThreadFactory(), (payload, callback) -> callback.onComplete(true),
                1024, 1024);
    }

    private static void assertSettingsApplied(LumberjackServer server, int workerCount, int maximumPoolSize, int backlog)
            throws Exception {
        server.start();
        try {
            assertEquals(workerCount, ((MultithreadEventLoopGroup) server.getWorkerGroup()).executorCount());
            assertEquals(maximumPoolSize, ((MultithreadEventExecutorGroup) server.getExecutorService()).executorCount());
            assertEquals(backlog, server.getChannel().config().getOption(ChannelOption.SO_BACKLOG));
        } finally {
            server.stop();
        }
    }
}
