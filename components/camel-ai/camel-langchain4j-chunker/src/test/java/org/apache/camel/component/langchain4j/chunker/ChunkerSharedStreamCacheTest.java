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
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The recipients of a parallel recipient list share the stream cache of the body, and each resets it when it starts.
 * The chunker reads a copy of the cache with a position of its own, so a recipient that starts or finishes while the
 * parser of another one reads does not change what that parser reads.
 */
class ChunkerSharedStreamCacheTest extends CamelTestSupport {

    private static final String TEXT = ChunkerSplittersTest.FOXES;
    private static final List<String> SEGMENTS
            = List.of("One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");

    @TempDir
    static Path dir;

    @BindToRegistry("pausing")
    private final PausingParser parser = new PausingParser();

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
    void parallelRecipientsChunkTheWholeSpooledBody() throws Exception {
        // not a ByteArrayInputStream, which stream caching keeps in memory whatever its size
        assertBothRecipientsGetAllSegments(
                new BufferedInputStream(new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void parallelRecipientsChunkTheWholeInMemoryBody() throws Exception {
        assertBothRecipientsGetAllSegments(new InputStreamCache(TEXT.getBytes(StandardCharsets.UTF_8)));
    }

    private void assertBothRecipientsGetAllSegments(Object body) throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:segments");
        mock.expectedMessageCount(2);

        template.sendBody("direct:start", body);

        mock.assertIsSatisfied();
        assertThat(parser.calls).hasValue(2);
        assertThat(mock.getReceivedExchanges()).extracting(e -> e.getMessage().getBody(List.class))
                .containsExactly(SEGMENTS, SEGMENTS);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").recipientList(constant("direct:a,direct:b")).parallelProcessing();

                from("direct:a")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#pausing").end())
                        .process(e -> parser.recipientDone.countDown())
                        .to("mock:segments");

                from("direct:b")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#pausing").end())
                        .process(e -> parser.recipientDone.countDown())
                        .to("mock:segments");
            }
        };
    }

    /**
     * The first parser to start reads a little, then waits until the other recipient has chunked the body, then reads
     * the rest; the other one waits until the first has read a little, then reads the whole stream.
     */
    private static final class PausingParser implements DocumentParser {
        private final AtomicInteger calls = new AtomicInteger();
        private volatile CountDownLatch firstRead = new CountDownLatch(1);
        private volatile CountDownLatch recipientDone = new CountDownLatch(1);

        void reset() {
            calls.set(0);
            firstRead = new CountDownLatch(1);
            recipientDone = new CountDownLatch(1);
        }

        @Override
        public Document parse(InputStream stream) {
            try {
                if (calls.incrementAndGet() == 1) {
                    String start = new String(stream.readNBytes(4), StandardCharsets.UTF_8);
                    firstRead.countDown();
                    await(recipientDone, "the other recipient did not chunk the body");
                    return Document.from(start + new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                }
                await(firstRead, "the first recipient did not read the body");
                return Document.from(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        private static void await(CountDownLatch latch, String failure) {
            try {
                if (!latch.await(20, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(failure);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }
}
