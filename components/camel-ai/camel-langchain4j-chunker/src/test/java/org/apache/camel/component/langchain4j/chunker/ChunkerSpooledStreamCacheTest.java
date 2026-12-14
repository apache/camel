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
package org.apache.camel.component.langchain4j.chunker;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.StreamCache;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The parser reads a copy of a stream cache body that shares its content, not a copy in memory: the spool file of a
 * large body, with a position of its own, so what the parser does with its stream (read, close) does not move the body.
 * When the parser fails, the error handler redelivers to the chunker, which reads the content again, and Camel deletes
 * the spool file once the exchange is done.
 */
class ChunkerSpooledStreamCacheTest extends CamelTestSupport {

    private static final String TEXT = ChunkerSplittersTest.FOXES;
    private static final List<String> SEGMENTS
            = List.of("One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");

    @TempDir
    static Path dir;

    @BindToRegistry("probing")
    private final ProbingParser parser = new ProbingParser();

    private volatile long spoolFilesInRoute;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        StreamCachingStrategy strategy = context.getStreamCachingStrategy();
        strategy.setSpoolEnabled(true);
        strategy.setSpoolThreshold(1);
        strategy.setSpoolDirectory(dir.resolve("spool").toFile());
        return context;
    }

    @BeforeEach
    void resetParser() {
        parser.reset();
    }

    @Test
    void aSpooledBodyIsReadFromItsFileAgainOnRedeliveryAndTheFileDeletedAfterwards() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:segments");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(Exchange.REDELIVERY_COUNTER, 1);

        // not a ByteArrayInputStream, which stream caching keeps in memory whatever its size
        template.sendBody("direct:segments",
                new BufferedInputStream(new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8))));

        mock.assertIsSatisfied();
        // the body is the stream cache of a spool file
        assertThat(parser.cache.inMemory()).isFalse();
        assertThat(spoolFilesInRoute).isEqualTo(1);
        // the parser reads the spool file, not a copy of the content in memory
        assertThat(ByteArrayInputStream.class.isAssignableFrom(parser.streamClass)).isFalse();
        assertCopyOfItsOwn();
        assertThat(mock.getReceivedExchanges().get(0).getMessage().getBody(List.class)).isEqualTo(SEGMENTS);
        // the chunker does not close the cache: its exchange does, once done
        await().atMost(20, TimeUnit.SECONDS).until(() -> spoolFiles() == 0);
    }

    @Test
    void anInMemoryStreamCacheIsReadFromACopyOfItsOwnToo() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:segments");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(Exchange.REDELIVERY_COUNTER, 1);

        // the reset of an InputStreamCache is the one of a ByteArrayInputStream: back to its mark
        template.sendBody("direct:segments", new InputStreamCache(TEXT.getBytes(StandardCharsets.UTF_8)));

        mock.assertIsSatisfied();
        assertThat(parser.cache).isInstanceOf(InputStreamCache.class);
        assertCopyOfItsOwn();
        assertThat(mock.getReceivedExchanges().get(0).getMessage().getBody(List.class)).isEqualTo(SEGMENTS);
    }

    private void assertCopyOfItsOwn() {
        assertThat(parser.calls).hasValue(2);
        assertThat(parser.sameAsBody).isFalse();
        assertThat(parser.firstRead).isEqualTo("One ");
        // the parser read and closed its stream, and the body still reads from its start
        assertThat(parser.readFromBody).isEqualTo("One ");
    }

    private static long spoolFiles() throws IOException {
        Path spool = dir.resolve("spool");
        if (!Files.exists(spool)) {
            return 0;
        }
        try (Stream<Path> files = Files.list(spool)) {
            return files.count();
        }
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(defaultErrorHandler().maximumRedeliveries(1).redeliveryDelay(0));

                from("direct:segments")
                        .process(e -> {
                            parser.cache = e.getMessage().getBody(StreamCache.class);
                            spoolFilesInRoute = spoolFiles();
                        })
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#probing").end())
                        .to("mock:segments");
            }
        };
    }

    /**
     * The first time, reads a little of its stream, closes it, reads the body itself and fails; then reads the whole
     * stream as text.
     */
    private static final class ProbingParser implements DocumentParser {
        private final AtomicInteger calls = new AtomicInteger();
        private volatile StreamCache cache;
        private volatile Class<?> streamClass;
        private volatile boolean sameAsBody;
        private volatile String firstRead;
        private volatile String readFromBody;

        void reset() {
            calls.set(0);
            cache = null;
            streamClass = null;
            sameAsBody = true;
            firstRead = null;
            readFromBody = null;
        }

        @Override
        public Document parse(InputStream stream) {
            try {
                if (calls.incrementAndGet() == 1) {
                    streamClass = stream.getClass();
                    sameAsBody = stream == cache;
                    firstRead = read(stream, 4);
                    stream.close();
                    readFromBody = read((InputStream) cache, 4);
                    throw new IllegalStateException("failed once");
                }
                return Document.from(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        private static String read(InputStream stream, int length) throws IOException {
            return new String(stream.readNBytes(length), StandardCharsets.UTF_8);
        }
    }
}
