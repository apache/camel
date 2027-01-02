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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.remote.FtpConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The download stream and the local work file of a file are released when the file is completed, also when the message
 * that completes it does not have the headers of the downloaded file, or has those of another file.
 */
class FtpPollEnrichReleaseRetrievedFileIT extends FtpServerTestSupport {

    @TempDir
    Path workDirectory;

    // the download streams, in the order the files were polled
    private final List<InputStream> streams = new CopyOnWriteArrayList<>();
    // whether the local work file was there when the file was polled
    private final List<Boolean> workFiles = new CopyOnWriteArrayList<>();
    private final CountDownLatch blocked = new CountDownLatch(1);
    private final CountDownLatch proceed = new CountDownLatch(1);

    @Test
    void streamWhenTheOriginalIsReturned() throws Exception {
        // the second poll uses the same connection, so it also fails when the reply to the first download is not read
        for (String name : List.of("a.txt", "b.txt")) {
            store("original", name);

            Exchange out = template.request("direct:original", e -> e.getIn().setBody("Order"));

            assertNull(out.getException());
            assertEquals("Order", out.getMessage().getBody(String.class));
            assertNull(out.getMessage().getHeader(FtpConstants.REMOTE_FILE_INPUT_STREAM));
            assertMoved("original", "done", name);
        }
        assertStreamsClosed(2);
    }

    @Test
    void streamWhenTheFileIsReceivedInAVariable() throws Exception {
        store("variable", "a.txt");

        Exchange out = template.request("direct:variable", e -> e.getIn().setBody("Order"));

        assertNull(out.getException());
        assertEquals("Order", out.getMessage().getBody(String.class));
        assertMoved("variable", "done", "a.txt");
        assertStreamsClosed(1);
    }

    @Test
    void streamWhenTheRouteFails() throws Exception {
        store("failed", "a.txt");

        Exchange out = template.request("direct:failed", e -> e.getIn().setBody("Order"));

        assertEquals("Forced", out.getException().getMessage());
        assertMoved("failed", "error", "a.txt");
        assertStreamsClosed(1);
    }

    @Test
    void localWorkFileWhenTheOriginalIsReturned() throws Exception {
        store("work", "a.txt");

        Exchange out = template.request("direct:work", e -> e.getIn().setBody("Order"));

        assertNull(out.getException());
        assertNull(out.getMessage().getHeader(FtpConstants.FILE_LOCAL_WORK_PATH));
        assertEquals(List.of(true), workFiles);
        assertFalse(Files.exists(workDirectory.resolve("a.txt")), "The local work file should be deleted");
        assertMoved("work", "done", "a.txt");
    }

    @Test
    void streamWhenTheConsumerIsAlreadyStopped() throws Exception {
        store("stopped-consumer", "a.txt");

        // without a cache the consumer is stopped, and its connection closed, before the file is completed
        Exchange out = template.request("direct:stopped-consumer", e -> e.getIn().setBody("Order"));

        assertNull(out.getException());
        assertMoved("stopped-consumer", "done", "a.txt");
        assertStreamsClosed(1);
    }

    @Test
    void headersOfTheResultAreKept() throws Exception {
        store("kept", "a.txt");

        Exchange out = template.request("direct:kept", e -> e.getIn().setBody("Order"));

        assertEquals(workDirectory.resolve("a.txt").toString(), out.getMessage().getHeader(FtpConstants.FILE_LOCAL_WORK_PATH));
        assertFalse(Files.exists(workDirectory.resolve("a.txt")), "The local work file should be deleted");
    }

    @Test
    void localWorkFileThatTheRouteHasMovedIsNotDeleted() throws Exception {
        store("target", "a.txt");

        // the file producer renames the local work file to its target, which is the same path here
        Exchange out = template.request("direct:target", e -> e.getIn().setBody("Order"));

        assertNull(out.getException());
        assertEquals("Hello", Files.readString(workDirectory.resolve("a.txt")), "The written file should be kept");
        assertMoved("target", "done", "a.txt");
    }

    @Test
    void localWorkFileWhenTheRouteIsStopped() throws Exception {
        store("cut-off", "a.txt");
        context.getRouteController().startRoute("cut-off");
        assertTrue(blocked.await(20, TimeUnit.SECONDS), "The file should be in flight");

        // the exchange is still in flight at the timeout, so it is cut off
        try {
            context.getRouteController().stopRoute("cut-off", 100, TimeUnit.MILLISECONDS);
        } finally {
            proceed.countDown();
        }

        await().atMost(20, TimeUnit.SECONDS).until(() -> !Files.exists(workDirectory.resolve("a.txt")));
        assertEquals(List.of(true), workFiles);
        assertTrue(Files.exists(service.ftpFile("cut-off/a.txt")), "The file should stay in place");
    }

    @Test
    void streamOfTheSecondFileIsNotUsedForTheFirst() throws Exception {
        store("plain", "a.txt");
        store("plain-enrich", "b.txt");

        context.getRouteController().startRoute("plain");

        // the first file has no stream, and must not wait for the end of a download on its own connection
        awaitMoved("plain", "a.txt");
        awaitMoved("plain-enrich", "b.txt");
    }

    @Test
    void streamsOfTwoFilesWhenTheSecondIsReturned() throws Exception {
        twoFiles("second");
    }

    @Test
    void streamsOfTwoFilesWhenTheFirstIsReturned() throws Exception {
        twoFiles("first");
    }

    private void twoFiles(String route) throws Exception {
        store(route, "a.txt");
        store(route + "-enrich", "b.txt");

        context.getRouteController().startRoute(route);

        awaitMoved(route, "a.txt");
        awaitMoved(route + "-enrich", "b.txt");
        assertStreamsClosed(2);
    }

    @Test
    void streamWhenTheRouteRemovesTheHeaders() throws Exception {
        store("removed", "a.txt");

        context.getRouteController().startRoute("removed");

        awaitMoved("removed", "a.txt");
        assertStreamsClosed(1);
    }

    @Test
    void localWorkFileWhenTheRouteRemovesTheHeaders() throws Exception {
        store("removed-work", "a.txt");

        context.getRouteController().startRoute("removed-work");

        awaitMoved("removed-work", "a.txt");
        assertEquals(List.of(true), workFiles);
        // the local work file is deleted after the move
        await().atMost(20, TimeUnit.SECONDS).until(() -> !Files.exists(workDirectory.resolve("a.txt")));
    }

    private void store(String directory, String name) {
        template.sendBodyAndHeader("file:{{ftp.root.dir}}/" + directory, "Hello", Exchange.FILE_NAME, name);
    }

    private void assertMoved(String directory, String to, String name) {
        assertTrue(Files.exists(service.ftpFile(directory + "/" + to + "/" + name)), "The file should be moved to " + to);
        assertFalse(Files.exists(service.ftpFile(directory + "/" + name)), "The file should not be left to be polled again");
    }

    private void awaitMoved(String directory, String name) {
        await().atMost(20, TimeUnit.SECONDS).until(() -> Files.exists(service.ftpFile(directory + "/done/" + name)));
    }

    private void assertStreamsClosed(int count) {
        assertEquals(count, streams.size());
        for (InputStream stream : streams) {
            assertThrows(IOException.class, stream::read, "The download stream should be closed");
        }
    }

    /**
     * Blocks until the route is stopped, and swallows the interrupt of the forced stop, as a step can.
     */
    private void block(Exchange exchange) {
        blocked.countDown();
        while (proceed.getCount() > 0) {
            try {
                proceed.await();
            } catch (InterruptedException e) {
                // keep blocking
            }
        }
    }

    private void record(Exchange exchange) {
        InputStream stream = exchange.getIn().getHeader(FtpConstants.REMOTE_FILE_INPUT_STREAM, InputStream.class);
        if (stream != null) {
            streams.add(stream);
        }
        String work = exchange.getIn().getHeader(FtpConstants.FILE_LOCAL_WORK_PATH, String.class);
        if (work != null) {
            workFiles.add(Files.exists(Path.of(work)));
        }
    }

    private static String ftp(String directory, String options) {
        return "ftp://admin@localhost:{{ftp.server.port}}/" + directory
               + "?password=admin&stepwise=false&move=done&initialDelay=0&" + options;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                String stream = "streamDownload=true";
                String work = "localWorkDirectory=" + workDirectory;

                AggregationStrategy original = (oldExchange, newExchange) -> {
                    record(newExchange);
                    return oldExchange;
                };
                AggregationStrategy polled = (oldExchange, newExchange) -> {
                    record(newExchange);
                    return newExchange;
                };

                from("direct:original").pollEnrich(ftp("original", stream), 10000, original);
                from("direct:variable")
                        .pollEnrich().constant(ftp("variable", stream)).timeout(10000).variableReceive("file")
                        .aggregationStrategy(polled);
                from("direct:failed").pollEnrich(ftp("failed", stream + "&moveFailed=error"), 10000, original)
                        .throwException(new IllegalStateException("Forced"));
                from("direct:work").pollEnrich(ftp("work", work), 10000, original);

                from("direct:stopped-consumer")
                        .pollEnrich().constant(ftp("stopped-consumer", stream)).timeout(10000).cacheSize(-1)
                        .aggregationStrategy(original);
                from("direct:kept").pollEnrich(ftp("kept", work), 10000, polled);
                from("direct:target").pollEnrich(ftp("target", work), 10000, polled)
                        .to("file:" + workDirectory);
                from(ftp("cut-off", work)).routeId("cut-off").autoStartup(false)
                        .process(e -> record(e))
                        .removeHeaders("*")
                        .process(e -> block(e))
                        .to("log:cut-off");
                from(ftp("plain", "delay=500")).routeId("plain").autoStartup(false)
                        .pollEnrich(ftp("plain-enrich", stream), 10000, polled);

                // without stream caching in these routes, as it closes the stream itself when it reads it
                from(ftp("second", stream)).routeId("second").autoStartup(false).noStreamCaching()
                        .process(e -> record(e))
                        .pollEnrich(ftp("second-enrich", stream), 10000, polled);
                from(ftp("first", stream)).routeId("first").autoStartup(false).noStreamCaching()
                        .process(e -> record(e))
                        .pollEnrich(ftp("first-enrich", stream), 10000, original);

                from(ftp("removed", stream)).routeId("removed").autoStartup(false).noStreamCaching()
                        .process(e -> record(e))
                        .removeHeaders("*");
                from(ftp("removed-work", work)).routeId("removed-work").autoStartup(false)
                        .process(e -> record(e))
                        .removeHeaders("*");
            }
        };
    }
}
