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
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * A body that stream caching spools to disk: the parser consumes the spooled stream and fails, the error handler
 * redelivers to the chunker, which reads the content again from the same cache, and Camel deletes the spool file once
 * the exchange is done.
 */
class ChunkerSpooledStreamCacheTest extends CamelTestSupport {

    private static final String TEXT = ChunkerSplittersTest.FOXES;

    @TempDir
    static Path dir;

    @BindToRegistry("consumingOnce")
    private final ConsumingOnceParser parser = new ConsumingOnceParser();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        StreamCachingStrategy strategy = context.getStreamCachingStrategy();
        strategy.setSpoolEnabled(true);
        strategy.setSpoolThreshold(1);
        strategy.setSpoolDirectory(dir.resolve("spool").toFile());
        return context;
    }

    @Test
    void aSpooledBodyIsReadAgainOnRedeliveryAndItsFileDeletedAfterwards() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:segments");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(Exchange.REDELIVERY_COUNTER, 1);

        // not a ByteArrayInputStream, which stream caching keeps in memory whatever its size
        template.sendBody("direct:spooled",
                new BufferedInputStream(new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8))));

        mock.assertIsSatisfied();
        assertThat(parser.calls).hasValue(2);
        assertThat(mock.getReceivedExchanges().get(0).getMessage().getBody(List.class))
                .containsExactly("One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");
        // the chunker does not close the cache: its exchange does, once done
        await().atMost(20, TimeUnit.SECONDS).until(() -> spoolFiles() == 0);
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

                from("direct:spooled")
                        .process(e -> {
                            // the body is the stream cache of a spool file
                            StreamCache cache = e.getMessage().getBody(StreamCache.class);
                            assertThat(cache).isNotNull();
                            assertThat(cache.inMemory()).isFalse();
                            assertThat(spoolFiles()).isEqualTo(1);
                        })
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#consumingOnce").end())
                        .to("mock:segments");
            }
        };
    }

    /** Reads the whole stream and fails the first time, then reads the whole stream as text. */
    private static final class ConsumingOnceParser implements DocumentParser {
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public Document parse(InputStream stream) {
            try {
                String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                if (calls.incrementAndGet() == 1) {
                    throw new IllegalStateException("failed once");
                }
                return Document.from(text);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
