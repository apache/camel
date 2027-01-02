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
package org.apache.camel.component.file.remote.integration;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A file that the route does not read to the end is completed as any other file, although the server reports the
 * download that Camel then closes early as aborted. The file is large, as otherwise the server has sent all of it
 * before the stream is closed.
 */
class FtpStreamDownloadNotReadToTheEndIT extends FtpServerTestSupport {

    private static final long LARGE = 50 * 1024 * 1024L;

    @Test
    void unreadFileIsMoved() throws Exception {
        storeFiles("move");

        context.getRouteController().startRoute("move");

        awaitMoved("move", "done");
    }

    @Test
    void unreadFileIsDeleted() throws Exception {
        storeFiles("delete");

        context.getRouteController().startRoute("delete");

        await().atMost(30, TimeUnit.SECONDS).until(() -> !Files.exists(service.ftpFile("delete/a.bin"))
                && !Files.exists(service.ftpFile("delete/b.bin")));
    }

    @Test
    void partlyReadFileIsMoved() throws Exception {
        storeFiles("partly");

        context.getRouteController().startRoute("partly");

        awaitMoved("partly", "done");
    }

    @Test
    void unreadFileOfFailedRouteIsMovedToMoveFailed() throws Exception {
        storeFiles("failed");

        context.getRouteController().startRoute("failed");

        awaitMoved("failed", "error");
    }

    @Test
    void unreadFileIsMovedAndItsDoneFileDeleted() throws Exception {
        storeFiles("donefile");
        Files.createFile(service.ftpFile("donefile/a.bin.done"));
        Files.createFile(service.ftpFile("donefile/b.bin.done"));

        context.getRouteController().startRoute("donefile");

        awaitMoved("donefile", "done");
        assertFalse(Files.exists(service.ftpFile("donefile/a.bin.done")));
        assertFalse(Files.exists(service.ftpFile("donefile/b.bin.done")));
    }

    /**
     * Two files, as the second one is downloaded with the connection on which the first download was closed early.
     */
    private void storeFiles(String directory) throws IOException {
        Path dir = Files.createDirectories(service.ftpFile(directory));
        for (String name : new String[] { "a.bin", "b.bin" }) {
            try (RandomAccessFile file = new RandomAccessFile(dir.resolve(name).toFile(), "rw")) {
                file.setLength(LARGE);
            }
        }
    }

    private void awaitMoved(String directory, String to) {
        for (String name : new String[] { "a.bin", "b.bin" }) {
            Path moved = service.ftpFile(directory + "/" + to + "/" + name);
            await().atMost(30, TimeUnit.SECONDS).until(() -> Files.exists(moved));
            assertFalse(Files.exists(service.ftpFile(directory + "/" + name)),
                    "The file should not be left to be polled again");
        }
    }

    private static String ftp(String directory, String options) {
        // a file that is left in place is not polled again during the test
        return "ftp://admin@localhost:{{ftp.server.port}}/" + directory
               + "?password=admin&stepwise=false&streamDownload=true&sortBy=file:name&initialDelay=0&delay=60000&" + options;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // without stream caching, as that reads the whole file before the first step
                from(ftp("move", "move=done")).routeId("move").autoStartup(false).noStreamCaching()
                        .log("got ${file:name}");
                from(ftp("delete", "delete=true")).routeId("delete").autoStartup(false).noStreamCaching()
                        .log("got ${file:name}");
                from(ftp("partly", "move=done")).routeId("partly").autoStartup(false).noStreamCaching()
                        .process(e -> assertTrue(e.getIn().getBody(InputStream.class).read() >= 0));
                from(ftp("donefile", "move=done&doneFileName=${file:name}.done")).routeId("donefile").autoStartup(false)
                        .noStreamCaching()
                        .log("got ${file:name}");
                from(ftp("failed", "move=done&moveFailed=error")).routeId("failed").autoStartup(false).noStreamCaching()
                        .throwException(new IllegalStateException("Forced"));
            }
        };
    }
}
