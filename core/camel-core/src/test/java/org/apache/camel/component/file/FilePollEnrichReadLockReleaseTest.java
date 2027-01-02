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

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.strategy.MarkerFileExclusiveReadLockStrategy;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The aggregation strategy returns the original exchange, which does not have the properties of the polled exchange
 * that hold the state of the read lock. The lock must still be released when the original exchange completes, otherwise
 * the file stays locked for everyone else.
 */
public class FilePollEnrichReadLockReleaseTest extends ContextTestSupport {

    // whether the marker file existed when the file was polled, or null when no file was polled
    private volatile Boolean markerFileExisted;

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testMarkerFileIsDeletedOnCommit() throws Exception {
        pollEnrich("readLock=markerFile", false);

        assertFileExists(testFile(".camel/hello.txt"));
        assertFileNotExists(testFile("hello.txt.camelLock"));
    }

    @Test
    public void testMarkerFileIsDeletedOnRollback() throws Exception {
        pollEnrich("readLock=markerFile&moveFailed=error", true);

        assertFileExists(testFile("error/hello.txt"));
        assertFileNotExists(testFile("hello.txt.camelLock"));
    }

    @Test
    public void testMarkerFileIsDeletedOnCommitWithPreMove() throws Exception {
        // the state of the read lock is kept under the path of the file before preMove
        pollEnrich("readLock=markerFile&preMove=work&move=done/${file:onlyname}", false);

        assertFileExists(testFile("done/hello.txt"));
        assertFileNotExists(testFile("hello.txt.camelLock"));
    }

    @Test
    public void testMarkerFileIsDeletedOnRollbackWithPreMove() throws Exception {
        pollEnrich("readLock=markerFile&preMove=work&moveFailed=error/${file:onlyname}", true);

        assertFileExists(testFile("error/hello.txt"));
        assertFileNotExists(testFile("hello.txt.camelLock"));
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "readLock=fileLock is not supported on Windows")
    public void testFileLockIsReleasedOnCommit() throws Exception {
        pollEnrich("readLock=fileLock", false);

        assertNotLocked(testFile(".camel/hello.txt"));
        assertFileNotExists(testFile("hello.txt.camelLock"));
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "readLock=fileLock is not supported on Windows")
    public void testFileLockIsReleasedOnRollback() throws Exception {
        pollEnrich("readLock=fileLock&moveFailed=error", true);

        assertNotLocked(testFile("error/hello.txt"));
        assertFileNotExists(testFile("hello.txt.camelLock"));
    }

    @Test
    public void testCustomReadLockStrategyIsReleased() throws Exception {
        // the readLock option is not set, as it is not used with a custom strategy
        context.getRegistry().bind("myLock", new MarkerFileExclusiveReadLockStrategy());
        pollEnrich("exclusiveReadLockStrategy=#myLock", false);

        assertFileExists(testFile(".camel/hello.txt"));
        assertFileNotExists(testFile("hello.txt.camelLock"));
    }

    @Test
    public void testIdempotentReadLockReleasesTheKeyItAcquired() throws Exception {
        // the original exchange has the name of another file, which has its own key in the repository
        KeyValueIdempotentRepository repo = new KeyValueIdempotentRepository();
        context.getRegistry().bind("repo", repo);
        repo.start();
        repo.add("other.txt");
        pollEnrich("readLock=idempotent&idempotentRepository=#repo&idempotentKey=${file:name}&moveFailed=error", true);

        assertFileExists(testFile("error/hello.txt"));
        assertFalse(repo.contains("hello.txt"), "the key of the polled file must be removed");
        assertTrue(repo.contains("other.txt"), "the key of the other file must be kept");
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "readLock=fileLock is not supported on Windows")
    public void testFileLockIsReleasedWhenTheExchangeIsUsedAgain() throws Exception {
        // the exchange still has the released lock of the first file, which has the same path as the second one
        addRoute("readLock=fileLock&delete=true", false);
        Exchange exchange = context.getEndpoint("direct:enrich").createExchange();
        for (int i = 0; i < 2; i++) {
            markerFileExisted = null;
            template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");
            template.send("direct:enrich", exchange);

            assertNull(exchange.getException());
            assertPolledAndLocked(true);
            // the lock is released before the file is deleted, so the file is still there when the release fails
            assertFileNotExists(testFile("hello.txt"));
            assertFileNotExists(testFile("hello.txt.camelLock"));
        }
    }

    private void pollEnrich(String options, boolean fail) throws Exception {
        addRoute(options, fail);
        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");

        Exchange out = template.request("direct:enrich", e -> {
            e.getMessage().setBody("original");
            e.getMessage().setHeader(Exchange.FILE_NAME, "other.txt");
        });

        assertPolledAndLocked(!options.contains("readLock=idempotent"));
        assertEquals("original", out.getMessage().getBody());
        if (fail) {
            assertEquals("Forced", out.getException().getMessage());
        } else {
            assertNull(out.getException());
        }
    }

    private void addRoute(String options, boolean fail) throws Exception {
        String uri = fileUri("?initialDelay=0&delay=10&" + options);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:enrich").pollEnrich(uri, 20000, (oldExchange, newExchange) -> {
                    if (newExchange != null) {
                        markerFileExisted = Files.exists(testFile("hello.txt.camelLock"));
                    }
                    return oldExchange;
                }).process(e -> {
                    if (fail) {
                        throw new IllegalArgumentException("Forced");
                    }
                });
            }
        });
        context.start();
    }

    private void assertPolledAndLocked(boolean markerFile) {
        // the file must have been polled and locked, otherwise there is no lock to release
        assertNotNull(markerFileExisted, "the file must be polled");
        assertEquals(markerFile, markerFileExisted, "the marker file must exist only when the read lock uses one");
    }

    private static void assertNotLocked(Path file) throws Exception {
        // fails with an OverlappingFileLockException when the lock is still held in this JVM
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            assertNotNull(lock);
        }
    }
}
