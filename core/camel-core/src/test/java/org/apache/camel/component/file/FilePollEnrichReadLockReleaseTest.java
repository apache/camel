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

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * CAMEL-28989: when pollEnrich returns the original exchange, file read locks must still be released on commit and
 * rollback (including with preMove and sequential pollEnrich calls).
 */
public class FilePollEnrichReadLockReleaseTest extends ContextTestSupport {

    @Test
    public void testMarkerFileReleasedOnCommit() {
        template.sendBodyAndHeader(fileUri("marker-commit"), "polled", Exchange.FILE_NAME, "hello.txt");

        String out = template.requestBody("direct:markerCommit", "original", String.class);
        assertEquals("original", out);

        assertFileNotExists(testFile("marker-commit/hello.txt.camelLock"));
        assertFileExists(testFile("marker-commit/.camel/hello.txt"));
    }

    @Test
    public void testMarkerFileReleasedOnRollback() {
        template.sendBodyAndHeader(fileUri("marker-rollback"), "polled", Exchange.FILE_NAME, "hello.txt");

        assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:markerRollback", "original", String.class));

        assertFileNotExists(testFile("marker-rollback/hello.txt.camelLock"));
        assertFileExists(testFile("marker-rollback/hello.txt"));
    }

    @Test
    public void testFileLockReleasedOnCommit() throws Exception {
        template.sendBodyAndHeader(fileUri("filelock-commit"), "polled", Exchange.FILE_NAME, "hello.txt");

        String out = template.requestBody("direct:fileLockCommit", "original", String.class);
        assertEquals("original", out);

        assertFileNotExists(testFile("filelock-commit/hello.txt.camelLock"));
        assertFileExists(testFile("filelock-commit/.camel/hello.txt"));
        assertFileUnlocked(testFile("filelock-commit/.camel/hello.txt").toFile());
    }

    @Test
    public void testFileLockReleasedOnRollback() throws Exception {
        template.sendBodyAndHeader(fileUri("filelock-rollback"), "polled", Exchange.FILE_NAME, "hello.txt");

        assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:fileLockRollback", "original", String.class));

        assertFileNotExists(testFile("filelock-rollback/hello.txt.camelLock"));
        assertFileExists(testFile("filelock-rollback/hello.txt"));
        assertFileUnlocked(testFile("filelock-rollback/hello.txt").toFile());
    }

    @Test
    public void testMarkerFileWithPreMoveReleasedOnCommit() {
        template.sendBodyAndHeader(fileUri("premove-commit"), "polled", Exchange.FILE_NAME, "hello.txt");

        String out = template.requestBody("direct:preMoveCommit", "original", String.class);
        assertEquals("original", out);

        assertFileNotExists(testFile("premove-commit/hello.txt.camelLock"));
        assertFileExists(testFile("premove-commit/inprogress/.camel/hello.txt"));
    }

    @Test
    public void testSequentialPollEnrichBothReleaseMarkerFiles() {
        template.sendBodyAndHeader(fileUri("seq-a"), "polled-a", Exchange.FILE_NAME, "a.txt");
        template.sendBodyAndHeader(fileUri("seq-b"), "polled-b", Exchange.FILE_NAME, "b.txt");

        String out = template.requestBody("direct:sequential", "original", String.class);
        assertEquals("original", out);

        assertFileNotExists(testFile("seq-a/a.txt.camelLock"));
        assertFileNotExists(testFile("seq-b/b.txt.camelLock"));
        assertFileExists(testFile("seq-a/.camel/a.txt"));
        assertFileExists(testFile("seq-b/.camel/b.txt"));
    }

    private static void assertFileUnlocked(File file) throws Exception {
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw");
             FileChannel channel = raf.getChannel();
             FileLock lock = channel.tryLock()) {
            assertNotNull(lock, "Expected file lock to be released for " + file);
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:markerCommit")
                        .pollEnrich(fileUri("marker-commit?readLock=markerFile"), 5000,
                                (oldExchange, newExchange) -> oldExchange);

                from("direct:markerRollback")
                        .pollEnrich(fileUri("marker-rollback?readLock=markerFile"), 5000,
                                (oldExchange, newExchange) -> oldExchange)
                        .throwException(new IllegalStateException("boom"));

                from("direct:fileLockCommit")
                        .pollEnrich(fileUri("filelock-commit?readLock=fileLock"), 5000,
                                (oldExchange, newExchange) -> oldExchange);

                from("direct:fileLockRollback")
                        .pollEnrich(fileUri("filelock-rollback?readLock=fileLock"), 5000,
                                (oldExchange, newExchange) -> oldExchange)
                        .throwException(new IllegalStateException("boom"));

                from("direct:preMoveCommit")
                        .pollEnrich(fileUri("premove-commit?readLock=markerFile&preMove=inprogress"), 5000,
                                (oldExchange, newExchange) -> oldExchange);

                from("direct:sequential")
                        .pollEnrich(fileUri("seq-a?readLock=markerFile"), 5000,
                                (oldExchange, newExchange) -> oldExchange)
                        .pollEnrich(fileUri("seq-b?readLock=markerFile"), 5000,
                                (oldExchange, newExchange) -> oldExchange);
            }
        };
    }
}
