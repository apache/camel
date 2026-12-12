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
package org.apache.camel.component.file;

import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * readLock=fileLock writes a marker file (.camelLock) by default, which a crash during the route leaves behind. On
 * startup the consumer deletes such an orphan marker file, as readLock=markerFile does, unless
 * readLockDeleteOrphanLockFiles=false.
 */
@DisabledOnOs(OS.WINDOWS)
public class FileLockReadLockDeleteOldLockFilesTest extends ContextTestSupport {

    private static final String LOCK = "hello.txt" + FileComponent.DEFAULT_LOCK_FILE_POSTFIX;

    @Test
    public void testDeleteOrphanLockFileOnStartup() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Hello World");

        template.sendBodyAndHeader(fileUri("delete"), "Hello World", Exchange.FILE_NAME, "hello.txt");
        template.sendBodyAndHeader(fileUri("delete"), "locked", Exchange.FILE_NAME, LOCK);

        context.getRouteController().startRoute("delete");

        // the orphan marker file is deleted on startup, so the read lock is acquired and hello.txt is consumed
        assertMockEndpointsSatisfied();
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            assertFalse(Files.exists(testFile("delete/hello.txt")));
            assertFalse(Files.exists(testFile("delete/" + LOCK)));
        });
    }

    @Test
    public void testKeepOrphanLockFile() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Bye World");

        template.sendBodyAndHeader(fileUri("keep"), "Hello World", Exchange.FILE_NAME, "hello.txt");
        template.sendBodyAndHeader(fileUri("keep"), "locked", Exchange.FILE_NAME, LOCK);
        template.sendBodyAndHeader(fileUri("keep"), "Bye World", Exchange.FILE_NAME, "world.txt");

        context.getRouteController().startRoute("keep");

        // sortBy puts hello.txt before world.txt, so the poll that consumes world.txt has tried hello.txt first
        assertMockEndpointsSatisfied();
        assertTrue(Files.exists(testFile("keep/hello.txt")));
        assertTrue(Files.exists(testFile("keep/" + LOCK)));
    }

    @Test
    public void testNoMarkerFileKeepsLockFile() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Hello World");

        template.sendBodyAndHeader(fileUri("nomarker"), "Hello World", Exchange.FILE_NAME, "hello.txt");
        template.sendBodyAndHeader(fileUri("nomarker"), "locked", Exchange.FILE_NAME, LOCK);

        context.getRouteController().startRoute("nomarker");

        // without the marker file the read lock neither checks nor deletes the .camelLock file, and hello.txt is
        // consumed (moved to .camel) all the same
        assertMockEndpointsSatisfied();
        await().atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> assertFalse(Files.exists(testFile("nomarker/hello.txt"))));
        assertTrue(Files.exists(testFile("nomarker/" + LOCK)));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from(fileUri("delete?initialDelay=0&delay=10&readLock=fileLock"))
                        .routeId("delete").autoStartup(false)
                        .convertBodyTo(String.class).to("mock:result");

                from(fileUri("keep?initialDelay=0&delay=10&readLock=fileLock&readLockDeleteOrphanLockFiles=false"
                             + "&sortBy=file:name"))
                        .routeId("keep").autoStartup(false)
                        .convertBodyTo(String.class).to("mock:result");

                from(fileUri("nomarker?initialDelay=0&delay=10&readLock=fileLock&readLockMarkerFile=false"))
                        .routeId("nomarker").autoStartup(false)
                        .convertBodyTo(String.class).to("mock:result");
            }
        };
    }
}
