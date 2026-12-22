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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.UnitOfWorkHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * CAMEL-28687: the iterator must not keep the stream cache of every entry until the split ends. The body of an entry
 * shares the buffer of its in-memory cache, so holding the cache in the iterator would keep the decompressed bytes of
 * all the entries of a large archive in memory. The iterator keeps only the caches that spooled to a file, to close
 * their open file stream; the spool files themselves are deleted by the stream cache when the exchange completes.
 * <p>
 * The tests count the caches the iterator keeps, as a check that the bytes can be collected would depend on the garbage
 * collector.
 */
class TarIteratorStreamCacheTest extends CamelTestSupport {

    // entries below the threshold stay in memory, entries above it spool to a file
    private static final int SPOOL_THRESHOLD = 1024;
    private static final String SMALL = "small entry";
    private static final String LARGE = "large entry ".repeat(200);

    @TempDir
    static Path dir;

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
    void anInMemoryEntryIsNotKeptByTheIterator() throws Exception {
        Exchange exchange = new DefaultExchange(context);
        List<Message> parts = new ArrayList<>();
        try (TarIterator iterator = new TarIterator(exchange, new ByteArrayInputStream(archive(SMALL, SMALL, SMALL)))) {
            while (iterator.hasNext()) {
                parts.add(iterator.next());
                // the iterator must hold no reference to the in-memory caches, so their bytes live only as long as
                // their body
                assertEquals(0, iterator.getCachedOutputStreamsToCloseCount());
            }
        }
        assertEquals(3, parts.size());
        // each body still holds its own bytes after the next entries were read (CAMEL-26004), and after the iterator
        // is closed, as an in-memory body does not depend on the iterator
        for (Message part : parts) {
            assertEquals(SMALL, content(part));
        }
    }

    @Test
    void onlySpooledEntriesAreKeptByTheIterator() throws Exception {
        Exchange exchange = new DefaultExchange(context);
        try (TarIterator iterator = new TarIterator(exchange, new ByteArrayInputStream(archive(LARGE, SMALL, LARGE)))) {
            List<Message> parts = new ArrayList<>();
            while (iterator.hasNext()) {
                parts.add(iterator.next());
            }
            // only the two large entries spooled, so only their caches hold an open file stream to close
            assertEquals(2, iterator.getCachedOutputStreamsToCloseCount());
            assertEquals(2, spoolFiles());
            assertEquals(List.of(LARGE, SMALL, LARGE), parts.stream().map(this::content).toList());
        }

        // the spool files are deleted by the stream cache itself, when the exchange completes
        UnitOfWorkHelper.doneSynchronizations(exchange, exchange.getExchangeExtension().handoverCompletions());
        assertEquals(0, spoolFiles());
    }

    @Test
    void theSpoolFileOfAnEntryThatFailsIsDeletedWhenTheExchangeCompletes() throws Exception {
        Exchange exchange = new DefaultExchange(context);
        try (TarIterator iterator = new TarIterator(exchange, new ByteArrayInputStream(archive(LARGE)))) {
            // the entry spools past the threshold, then fails at the maximum size: the iterator never keeps its cache
            iterator.setMaxDecompressedSize(LARGE.length() - 1);
            assertThrows(RuntimeCamelException.class, iterator::hasNext);
            assertEquals(0, iterator.getCachedOutputStreamsToCloseCount());
            assertEquals(1, spoolFiles());
        }

        // the stream cache still deletes the spool file of the failed entry when the exchange completes
        UnitOfWorkHelper.doneSynchronizations(exchange, exchange.getExchangeExtension().handoverCompletions());
        assertEquals(0, spoolFiles());
    }

    // a part has no exchange of its own, so its body is converted with the type converter of the context
    private String content(Message part) {
        return context.getTypeConverter().convertTo(String.class, part.getBody());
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

    private static byte[] archive(String... contents) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(bytes)) {
            for (int i = 0; i < contents.length; i++) {
                byte[] data = contents[i].getBytes(StandardCharsets.UTF_8);
                TarArchiveEntry entry = new TarArchiveEntry("entry" + i + ".txt");
                entry.setSize(data.length);
                tar.putArchiveEntry(entry);
                tar.write(data);
                tar.closeArchiveEntry();
            }
        }
        return bytes.toByteArray();
    }
}
