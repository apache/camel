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
package org.apache.camel.dataformat.tarfile;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * CAMEL-28687: a streaming split of a tar file with spooling enabled spools the large entries to files while it runs,
 * keeps the small ones in memory, and leaves no spool file once the exchange of the tar file completes.
 */
class TarSplitterSpoolRouteTest extends CamelTestSupport {

    private static final int SPOOL_THRESHOLD = 1024;
    private static final String SMALL = "small entry";
    private static final String LARGE = "large entry ".repeat(200);

    @TempDir
    static Path dir;

    private final AtomicLong maxSpoolFilesInSplit = new AtomicLong();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        StreamCachingStrategy strategy = context.getStreamCachingStrategy();
        strategy.setSpoolEnabled(true);
        strategy.setSpoolThreshold(SPOOL_THRESHOLD);
        strategy.setSpoolDirectory(dir.resolve("spool").toFile());
        return context;
    }

    @Test
    void theSpoolFilesOfASplitAreDeletedWhenTheTarFileIsDone() throws Exception {
        MockEndpoint entries = getMockEndpoint("mock:entries");
        entries.expectedBodiesReceived(LARGE, SMALL, LARGE);

        writeTar(dir.resolve("in").resolve("entries.tar"), LARGE, SMALL, LARGE);

        entries.assertIsSatisfied();
        // the large entries spooled while the split ran
        assertEquals(2, maxSpoolFilesInSplit.get());
        // and their files are gone once the exchange of the tar file completes
        await().atMost(20, TimeUnit.SECONDS).until(() -> spoolFiles() == 0);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("file:" + dir.resolve("in") + "?initialDelay=0&delay=100")
                        .split(new TarSplitter()).streaming()
                        .process(exchange -> maxSpoolFilesInSplit.accumulateAndGet(spoolFiles(), Math::max))
                        .convertBodyTo(String.class)
                        .to("mock:entries");
            }
        };
    }

    private static long spoolFiles() throws IOException {
        Path spool = dir.resolve("spool");
        if (!Files.exists(spool)) {
            return 0;
        }
        try (Stream<Path> files = Files.walk(spool)) {
            return files.filter(Files::isRegularFile).count();
        }
    }

    private static void writeTar(Path tarFile, String... contents) throws IOException {
        Files.createDirectories(tarFile.getParent());
        // write under a hidden name first, which the file consumer skips, so it does not pick up a partial tar file
        Path partial = tarFile.resolveSibling("." + tarFile.getFileName());
        try (OutputStream out = Files.newOutputStream(partial);
             TarArchiveOutputStream tar = new TarArchiveOutputStream(out)) {
            for (int i = 0; i < contents.length; i++) {
                byte[] data = contents[i].getBytes(StandardCharsets.UTF_8);
                TarArchiveEntry entry = new TarArchiveEntry("entry" + i + ".txt");
                entry.setSize(data.length);
                tar.putArchiveEntry(entry);
                tar.write(data);
                tar.closeArchiveEntry();
            }
        }
        Files.move(partial, tarFile);
    }
}
