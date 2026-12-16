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

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractCollection;
import java.util.Iterator;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.converter.stream.ByteArrayInputStreamCache;
import org.apache.camel.converter.stream.FileInputStreamCache;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeAware;
import org.apache.camel.support.ExpressionAdapter;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The recipients of a parallel recipient list read a stream cache body at the same time: each one must read all of it
 * (CAMEL-28410). The latches make the reads overlap: recipient a reads half of the body, then recipient b reads all of
 * it, then recipient a reads the rest.
 */
public class RecipientListParallelAndStreamCachingTest extends ContextTestSupport {

    private static final int SPOOL_THRESHOLD = 1024;

    private final CountDownLatch halfReadByA = new CountDownLatch(1);
    private final CountDownLatch allReadByB = new CountDownLatch(1);

    @Test
    public void testInputStreamCache() throws Exception {
        String body = text(100);

        sendAndExpectTheWholeBodyInBothRecipients(
                new BufferedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII))), body,
                InputStreamCache.class);
    }

    @Test
    public void testFileInputStreamCache() throws Exception {
        String body = text(SPOOL_THRESHOLD * 10);

        sendAndExpectTheWholeBodyInBothRecipients(
                new BufferedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII))), body,
                FileInputStreamCache.class);

        // the copy of recipient b counts once more, and the spool file is deleted when the exchange is done
        await().atMost(10, TimeUnit.SECONDS).until(() -> spoolFiles() == 0);
    }

    @Test
    public void testByteArrayInputStreamCache() throws Exception {
        String body = text(100);

        sendAndExpectTheWholeBodyInBothRecipients(
                new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII)), body, ByteArrayInputStreamCache.class);
    }

    @Test
    public void testOnPrepareThatReadsTheBody() throws Exception {
        // the copy of a ByteArrayInputStreamCache starts where the stream cache is, after the onPrepare of recipient x
        getMockEndpoint("mock:x").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:y").expectedBodiesReceived("Hello World");

        template.sendBody("direct:onPrepare", new ByteArrayInputStream("Hello World".getBytes(StandardCharsets.US_ASCII)));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testOnPrepareThatReadsASpooledBody() throws Exception {
        // the onPrepare reads the spooled copy of recipient y, which is rewound (its spool file closed) afterwards
        String body = text(SPOOL_THRESHOLD * 10);
        getMockEndpoint("mock:x").expectedBodiesReceived(body);
        getMockEndpoint("mock:y").expectedBodiesReceived(body);

        template.sendBody("direct:onPrepare",
                new BufferedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII))));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testRecipientsReadFromTheStreamCacheBody() throws Exception {
        // the recipients are tokenized from the stream cache body, which is rewound to be copied: the third recipient
        // made the tokenizer read the body once more, and again, without end
        String body = "direct:x,direct:y,direct:x";
        getMockEndpoint("mock:x").expectedBodiesReceived(body, body);
        getMockEndpoint("mock:y").expectedBodiesReceived(body);

        template.asyncSendBody("direct:tokenize",
                new BufferedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII))));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testRecipientsFromALazyCollectionOverTheStreamCacheBody() throws Exception {
        String body = "direct:x,direct:y,direct:x";
        getMockEndpoint("mock:x").expectedBodiesReceived(body, body);
        getMockEndpoint("mock:y").expectedBodiesReceived(body);

        template.asyncSendBody("direct:lazyCollection",
                new BufferedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII))));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testRecipientsFromAnIteratorThatReusesItsObject() throws Exception {
        getMockEndpoint("mock:x").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:y").expectedBodiesReceived("Hello World");

        template.sendBody("direct:reusingIterator",
                new BufferedInputStream(new ByteArrayInputStream("Hello World".getBytes(StandardCharsets.US_ASCII))));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testDataTypeIsKept() throws Exception {
        getMockEndpoint("mock:x").expectedHeaderReceived("dataType", "xml:Order");
        getMockEndpoint("mock:y").expectedHeaderReceived("dataType", "xml:Order");

        template.sendBody("direct:dataType", new ByteArrayInputStream("<order/>".getBytes(StandardCharsets.US_ASCII)));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testIgnoredInvalidRecipientGetsNoCopy() throws Exception {
        // the body cannot be copied: only the valid recipient gets it, as the first recipient it needs no copy
        getMockEndpoint("mock:x").expectedBodiesReceived("Hello World");

        template.sendBody("direct:invalid", new UncopyableStreamCache("Hello World".getBytes(StandardCharsets.US_ASCII)));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testFailingCopyFailsTheExchange() throws Exception {
        // the second recipient needs a copy, which fails: ignoreInvalidEndpoints does not ignore that, and no recipient
        // gets the exchange
        getMockEndpoint("mock:x").expectedMessageCount(0);
        getMockEndpoint("mock:y").expectedMessageCount(0);

        Exception e = assertThrows(Exception.class, () -> template.sendBody("direct:uncopyable",
                new UncopyableStreamCache("Hello World".getBytes(StandardCharsets.US_ASCII))));
        assertInstanceOf(IOException.class, e.getCause());
        assertEquals("This stream cache cannot be copied", e.getCause().getMessage());

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testCopyOfARecipientThatIsNeverSentIsReleased() throws Exception {
        // recipient y gets a copy of the spooled body, then recipient z cannot be resolved, so y is never sent: as its copy
        // is registered with the exchange, the spool file is still deleted when the exchange is done
        getMockEndpoint("mock:x").expectedMessageCount(0);
        getMockEndpoint("mock:y").expectedMessageCount(0);

        String body = text(SPOOL_THRESHOLD * 10);
        assertThrows(Exception.class, () -> template.sendBody("direct:neverSent",
                new BufferedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII)))));

        assertMockEndpointsSatisfied();
        await().atMost(10, TimeUnit.SECONDS).until(() -> spoolFiles() == 0);
    }

    private void sendAndExpectTheWholeBodyInBothRecipients(
            InputStream in, String body, Class<? extends StreamCache> streamCacheType)
            throws Exception {
        MockEndpoint a = getMockEndpoint("mock:a");
        a.expectedBodiesReceived(body);
        MockEndpoint b = getMockEndpoint("mock:b");
        b.expectedBodiesReceived(body);

        Exchange out = template.send("direct:start", e -> e.getIn().setBody(in));

        assertMockEndpointsSatisfied();
        assertEquals(streamCacheType.getSimpleName(), out.getProperty("streamCacheType"));
    }

    private static String text(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append((char) ('a' + i % 26));
        }
        return sb.toString();
    }

    private long spoolFiles() throws Exception {
        if (!Files.exists(testDirectory())) {
            return 0;
        }
        try (Stream<Path> files = Files.walk(testDirectory())) {
            return files.filter(Files::isRegularFile).count();
        }
    }

    private static final class UncopyableStreamCache extends ByteArrayInputStream implements StreamCache {

        UncopyableStreamCache(byte[] data) {
            super(data);
        }

        @Override
        public void writeTo(OutputStream os) throws IOException {
            os.write(buf, 0, count);
        }

        @Override
        public StreamCache copy(Exchange exchange) throws IOException {
            throw new IOException("This stream cache cannot be copied");
        }

        @Override
        public boolean inMemory() {
            return true;
        }

        @Override
        public long length() {
            return count;
        }

        @Override
        public long position() {
            return pos;
        }
    }

    private static void waitFor(CountDownLatch latch) throws InterruptedException {
        if (!latch.await(20, TimeUnit.SECONDS)) {
            throw new IllegalStateException("The other recipient did not read the body in time");
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.setStreamCaching(true);
                // a body set in a message then replaces its data type with the type of the body
                context.setUseDataType(true);
                context.getStreamCachingStrategy().setSpoolEnabled(true);
                context.getStreamCachingStrategy().setSpoolDirectory(testDirectory().toFile());
                context.getStreamCachingStrategy().setSpoolThreshold(SPOOL_THRESHOLD);

                from("direct:start")
                        .process(e -> e.setProperty("streamCacheType", e.getIn().getBody().getClass().getSimpleName()))
                        .recipientList(constant("direct:a,direct:b")).parallelProcessing();

                from("direct:onPrepare")
                        .recipientList(constant("direct:x,direct:y")).parallelProcessing()
                        .onPrepare(e -> e.getIn().getBody(InputStream.class).readAllBytes());

                from("direct:tokenize")
                        .recipientList(body().tokenize(",")).parallelProcessing();

                from("direct:lazyCollection")
                        .recipientList(new ExpressionAdapter() {
                            @Override
                            public Object evaluate(Exchange exchange) {
                                // a collection that reads the recipients from the body when it is iterated
                                return new AbstractCollection<String>() {
                                    @Override
                                    public Iterator<String> iterator() {
                                        return new Scanner(
                                                exchange.getIn().getBody(InputStream.class), StandardCharsets.US_ASCII)
                                                .useDelimiter(",");
                                    }

                                    @Override
                                    public int size() {
                                        throw new UnsupportedOperationException();
                                    }
                                };
                            }
                        }).parallelProcessing();

                from("direct:reusingIterator")
                        .recipientList(new ExpressionAdapter() {
                            @Override
                            public Object evaluate(Exchange exchange) {
                                // an iterator that returns the same object every time, with another recipient in it
                                Iterator<String> recipients = List.of("direct:x", "direct:y").iterator();
                                StringBuilder recipient = new StringBuilder();
                                return new Iterator<StringBuilder>() {
                                    @Override
                                    public boolean hasNext() {
                                        return recipients.hasNext();
                                    }

                                    @Override
                                    public StringBuilder next() {
                                        recipient.setLength(0);
                                        return recipient.append(recipients.next());
                                    }
                                };
                            }
                        }).parallelProcessing();

                from("direct:dataType")
                        .process(e -> ((DataTypeAware) e.getIn()).setDataType(new DataType("xml:Order")))
                        .recipientList(constant("direct:x,direct:y")).parallelProcessing();

                from("direct:uncopyable")
                        .recipientList(constant("direct:x,direct:y")).parallelProcessing().ignoreInvalidEndpoints();

                from("direct:neverSent")
                        .recipientList(constant("direct:x,direct:y,unknownxyz:z")).parallelProcessing();

                from("direct:invalid")
                        .recipientList(constant("direct:x,unknownxyz:y")).parallelProcessing().ignoreInvalidEndpoints();

                from("direct:x")
                        .process(e -> e.getMessage().setHeader("dataType",
                                String.valueOf(((DataTypeAware) e.getIn()).getDataType())))
                        .convertBodyTo(String.class)
                        .to("mock:x");

                from("direct:y")
                        .process(e -> e.getMessage().setHeader("dataType",
                                String.valueOf(((DataTypeAware) e.getIn()).getDataType())))
                        .convertBodyTo(String.class)
                        .to("mock:y");

                from("direct:a")
                        .process(e -> {
                            InputStream in = e.getIn().getBody(InputStream.class);
                            int half = in.available() / 2;
                            byte[] first = in.readNBytes(half);
                            halfReadByA.countDown();
                            waitFor(allReadByB);
                            byte[] rest = in.readAllBytes();
                            e.getMessage().setBody(new String(first, StandardCharsets.US_ASCII)
                                                   + new String(rest, StandardCharsets.US_ASCII));
                        })
                        .to("mock:a");

                from("direct:b")
                        .process(e -> {
                            waitFor(halfReadByA);
                            InputStream in = e.getIn().getBody(InputStream.class);
                            byte[] all = in.readAllBytes();
                            allReadByB.countDown();
                            e.getMessage().setBody(new String(all, StandardCharsets.US_ASCII));
                        })
                        .to("mock:b");
            }
        };
    }
}
