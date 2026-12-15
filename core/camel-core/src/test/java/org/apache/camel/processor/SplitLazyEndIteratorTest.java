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
package org.apache.camel.processor;

import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.AsyncCallback;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.AsyncProcessorSupport;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * A split over an iterator that only knows its end lazily, such as the parts of a multipart request read from one
 * stream: a part can only be read once the previous part is consumed, so hasNext() cannot read ahead. It answers true,
 * and next() returns null when it finds that there is no more part (then hasNext() answers false).
 * <p>
 * In streaming mode the split reads the next part only once the previous part is done, also when the part completes
 * asynchronously, and the null ends the split. As the end is not known when the last part is sent, no part has
 * {@code CamelSplitComplete=true} and no part has {@code CamelSplitSize}.
 */
class SplitLazyEndIteratorTest extends ContextTestSupport {

    private final List<Seen> seen = new CopyOnWriteArrayList<>();
    private final List<String> aggregated = new CopyOnWriteArrayList<>();
    private final BlockingQueue<Runnable> toComplete = new LinkedBlockingQueue<>();

    @Test
    void testStreaming() throws Exception {
        Parts parts = new Parts("A", "B", "C");

        Exchange out = send("direct:streaming", parts, false);

        assertNull(out.getException());
        assertEquals("ABC", out.getMessage().getBody(String.class));
        assertEquals(List.of("A", "B", "C"), aggregated, "the aggregation strategy should see all the parts");
        // the parts are read one at a time, each after the previous part is consumed, and the last read finds the end
        assertEquals(List.of(0, 1, 2, 3), parts.consumedAtRead);
        assertEquals(List.of(new Seen("A", 0, false, null), new Seen("B", 1, false, null), new Seen("C", 2, false, null)),
                seen);
    }

    @Test
    void testStreamingWithoutAggregationStrategy() throws Exception {
        Parts parts = new Parts("A", "B", "C");

        Exchange out = send("direct:streamingNoStrategy", parts, false);

        assertNull(out.getException());
        assertEquals(List.of(0, 1, 2, 3), parts.consumedAtRead);
        assertEquals(List.of(new Seen("A", 0, false, null), new Seen("B", 1, false, null), new Seen("C", 2, false, null)),
                seen);
        assertOriginalMessage(out, parts);
    }

    @Test
    void testStreamingTransacted() throws Exception {
        Parts parts = new Parts("A", "B", "C");

        Exchange out = send("direct:streamingNoStrategy", parts, true);

        assertNull(out.getException());
        assertEquals(List.of(0, 1, 2, 3), parts.consumedAtRead);
        assertEquals(List.of(new Seen("A", 0, false, null), new Seen("B", 1, false, null), new Seen("C", 2, false, null)),
                seen);
        assertOriginalMessage(out, parts);
    }

    @Test
    void testStreamingAsyncPart() throws Exception {
        assertPartsCompletedOneAtATime("direct:streamingAsync");
    }

    @Test
    void testStreamingSynchronousAsyncPart() throws Exception {
        assertPartsCompletedOneAtATime("direct:streamingSynchronousAsync");
    }

    @Test
    void testStreamingNullPartIsSkipped() throws Exception {
        // a null part while hasNext() still answers true does not end the split
        Parts parts = new Parts("A", null, "B");

        Exchange out = send("direct:streaming", parts, false);

        assertNull(out.getException());
        assertEquals("AB", out.getMessage().getBody(String.class));
        assertEquals(List.of(0, 1, 1, 2), parts.consumedAtRead);
        assertEquals(List.of(new Seen("A", 0, false, null), new Seen("B", 1, false, null)), seen);
    }

    @Test
    void testStreamingTransactedNullPartIsSkipped() throws Exception {
        Parts parts = new Parts("A", null, "B");

        Exchange out = send("direct:streamingNoStrategy", parts, true);

        assertNull(out.getException());
        assertEquals(List.of(0, 1, 1, 2), parts.consumedAtRead);
        assertEquals(List.of(new Seen("A", 0, false, null), new Seen("B", 1, false, null)), seen);
        assertOriginalMessage(out, parts);
    }

    @Test
    void testNotStreaming() throws Exception {
        Parts parts = new Parts("A", "B", "C");

        Exchange out = send("direct:notStreaming", parts, false);

        assertNull(out.getException());
        assertEquals("ABC", out.getMessage().getBody(String.class));
        assertEquals(List.of("A", "B", "C"), aggregated);
        // all the parts are read up front, before the first part is routed, and the null at the end is dropped, so the
        // size is known and the last part is complete
        assertEquals(List.of(0, 0, 0, 0), parts.consumedAtRead);
        assertEquals(List.of(new Seen("A", 0, false, 3), new Seen("B", 1, false, 3), new Seen("C", 2, true, 3)), seen);
    }

    /**
     * The parts complete asynchronously, when the test completes them one at a time: no part is read while the previous
     * part is in progress.
     */
    private void assertPartsCompletedOneAtATime(String uri) throws Exception {
        Parts parts = new Parts("A", "B", "C");

        Future<String> out = template.asyncRequestBody(uri, parts, String.class);

        for (int i = 0; i < 3; i++) {
            Runnable complete = await().atMost(20, TimeUnit.SECONDS).until(toComplete::poll, Objects::nonNull);
            assertEquals(i + 1, parts.consumedAtRead.size(), "no part should be read while part " + i + " is in progress");
            complete.run();
        }

        assertEquals("ABC", out.get(20, TimeUnit.SECONDS));
        assertEquals(List.of("A", "B", "C"), aggregated);
        assertEquals(List.of(0, 1, 2, 3), parts.consumedAtRead);
        assertEquals(List.of(new Seen("A", 0, false, null), new Seen("B", 1, false, null), new Seen("C", 2, false, null)),
                seen);
    }

    private Exchange send(String uri, Parts parts, boolean transacted) throws Exception {
        Exchange exchange = createExchangeWithBody(parts);
        exchange.getExchangeExtension().setTransacted(transacted);
        return template.asyncSend(uri, exchange).get(20, TimeUnit.SECONDS);
    }

    private static void assertOriginalMessage(Exchange out, Parts parts) {
        assertSame(parts, out.getMessage().getBody());
        assertNull(out.getProperty(Exchange.SPLIT_INDEX));
        assertNull(out.getProperty(Exchange.SPLIT_COMPLETE));
        assertNull(out.getProperty(Exchange.SPLIT_SIZE));
    }

    /**
     * Consumes the part of the split message, and records the split properties.
     */
    private void consume(Exchange exchange) {
        Part part = exchange.getMessage().getBody(Part.class);
        seen.add(new Seen(
                part.content, exchange.getProperty(Exchange.SPLIT_INDEX, Integer.class),
                exchange.getProperty(Exchange.SPLIT_COMPLETE, Boolean.class),
                exchange.getProperty(Exchange.SPLIT_SIZE, Integer.class)));
        part.consume();
        exchange.getMessage().setBody(part.content);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                AggregationStrategy concat = (oldExchange, newExchange) -> {
                    aggregated.add(newExchange.getMessage().getBody(String.class));
                    if (oldExchange == null) {
                        return newExchange;
                    }
                    oldExchange.getMessage().setBody(
                            oldExchange.getMessage().getBody(String.class) + newExchange.getMessage().getBody(String.class));
                    return oldExchange;
                };

                // completes the part when the test runs the task it queued
                AsyncProcessorSupport completeLater = new AsyncProcessorSupport() {
                    @Override
                    public boolean process(Exchange exchange, AsyncCallback callback) {
                        toComplete.add(() -> {
                            consume(exchange);
                            callback.done(false);
                        });
                        return false;
                    }
                };

                from("direct:streaming")
                        .split(body(), concat).streaming()
                            .process(e -> consume(e))
                        .end();

                from("direct:streamingNoStrategy")
                        .split(body()).streaming()
                            .process(e -> consume(e))
                        .end();

                from("direct:streamingAsync")
                        .split(body(), concat).streaming()
                            .process(completeLater)
                        .end();

                from("direct:streamingSynchronousAsync")
                        .split(body(), concat).streaming().synchronous()
                            .process(completeLater)
                        .end();

                from("direct:notStreaming")
                        .split(body(), concat)
                            .process(e -> consume(e))
                        .end();
            }
        };
    }

    private record Seen(String body, Integer index, Boolean complete, Integer size) {
    }

    private static final class Part {
        private final String content;
        private final Parts parts;

        Part(String content, Parts parts) {
            this.content = content;
            this.parts = parts;
        }

        void consume() {
            parts.consumed.incrementAndGet();
        }
    }

    /**
     * The parts, read on demand. A null content is returned as a null part.
     */
    private static final class Parts implements Iterator<Part> {
        private final Iterator<String> contents;
        private final AtomicInteger consumed = new AtomicInteger();
        // the number of parts consumed when each part is read
        private final List<Integer> consumedAtRead = new CopyOnWriteArrayList<>();
        private volatile boolean end;

        Parts(String... contents) {
            this.contents = Arrays.asList(contents).iterator();
        }

        @Override
        public boolean hasNext() {
            // does not read ahead: the end is only known once next() finds it
            return !end;
        }

        @Override
        public Part next() {
            consumedAtRead.add(consumed.get());
            if (!contents.hasNext()) {
                end = true;
                return null;
            }
            String content = contents.next();
            return content != null ? new Part(content, this) : null;
        }
    }
}
