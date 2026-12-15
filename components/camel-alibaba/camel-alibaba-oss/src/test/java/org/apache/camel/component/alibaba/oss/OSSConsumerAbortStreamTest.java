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
package org.apache.camel.component.alibaba.oss;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.DeleteObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import com.aliyun.sdk.service.oss2.transport.AbortableInputStream;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * With includeBody=false the consumer aborts the stream of an object, and then closes it. It does so when the exchange
 * completes or fails, and when the creation of the exchange fails with a RuntimeException. The close also runs when the
 * abort fails. When the creation fails too, the exception handler gets the error of the creation, not of the abort.
 * With the default includeBody=true the consumer reads the stream to its end and closes it, without an abort. When that
 * read fails part way, with an exception or with an Error, the consumer aborts the stream and then closes it, so that
 * the close does not download the rest of the object. The error of the read is kept, also when the abort fails.
 * <p>
 * The fake client gives a real GetObjectResult of the SDK, or a spy of it. Its body is an AbortableInputStream, the
 * stream type of the transport, over a recording stream. So the consumer runs the real GetObjectResult.abort(). The
 * recording stream records the calls of abort() and close() in their order, and how far a reader read it. For a small
 * object, the SDK reads the object into memory and gives a stream that is no Abortable. So the fake gives the recording
 * stream itself as the body of an object in notAbortable. GetObjectResult.abort() does nothing to such a stream. The
 * consumer closes it, and the exchange completes.
 */
class OSSConsumerAbortStreamTest extends CamelTestSupport {

    // the content of the objects of the fake bucket, by key
    private final Map<String, byte[]> objects = new ConcurrentSkipListMap<>();
    // the objects whose body is not an AbortableInputStream, as the SDK gives for a small object
    private final Set<String> notAbortable = ConcurrentHashMap.newKeySet();
    // the objects whose abort() fails after the recording stream records it
    private final Set<String> failingAborts = ConcurrentHashMap.newKeySet();
    // the objects whose result fails when the consumer reads its ETag
    private final Set<String> failingResults = ConcurrentHashMap.newKeySet();
    // the failure of the read of an object, after its first byte, by key
    private final Map<String, Throwable> failingReads = new ConcurrentHashMap<>();
    // the streams the fake client gave for the gets of each object
    private final Map<String, List<RecordingStream>> streams = new ConcurrentHashMap<>();
    // the messages of the exceptions that the exception handler of the consumer got
    private final List<String> handled = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("ossClient", ossClient());
        context.getRegistry().bind("recordErrors", new ExceptionHandler() {
            @Override
            public void handleException(Throwable exception) {
                handled.add(String.valueOf(exception.getMessage()));
            }

            @Override
            public void handleException(String message, Throwable exception) {
                handled.add(String.valueOf(exception.getMessage()));
            }

            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                handled.add(String.valueOf(exception.getMessage()));
            }
        });
        return context;
    }

    @Test
    void unreadStreamIsAbortedAndThenClosedWhenTheExchangeIsDone() throws Exception {
        objects.put("a.bin", new byte[] { 0x41, 0x42, 0x43 });
        List<String> callsInRoute = new CopyOnWriteArrayList<>();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&deleteAfterRead=true"
                     + "&includeBody=false")
                        .streamCache(false)
                        .process(e -> callsInRoute.addAll(streams.get("a.bin").get(0).calls()))
                        .to("mock:result");
            }
        });

        mock.assertIsSatisfied();
        RecordingStream stream = closedStream("a.bin");
        assertThat(stream.calls()).as("the consumer aborted the stream and then closed it")
                .containsExactly("abort", "close");
        assertThat(callsInRoute)
                .as("the consumer had not aborted or closed the stream when the processor of the route ran")
                .isEmpty();
        assertThat(stream.bytesRead()).as("nobody read a byte of the stream").isZero();
        assertThat(mock.getExchanges().get(0).getIn().getBody()).as("the body is the stream of the SDK")
                .isInstanceOf(AbortableInputStream.class);
    }

    @Test
    void unreadStreamIsAbortedAndThenClosedWhenTheExchangeFails() throws Exception {
        objects.put("a.bin", new byte[] { 0x41 });
        AtomicBoolean failed = new AtomicBoolean();

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&deleteAfterRead=true"
                     + "&includeBody=false")
                        .streamCache(false)
                        .process(e -> {
                            if (failed.compareAndSet(false, true)) {
                                throw new IllegalStateException("the route fails");
                            }
                        });
            }
        });

        // the first get of the object is the one of the exchange that failed
        RecordingStream stream = closedStream("a.bin");
        assertThat(failed).isTrue();
        assertThat(stream.calls()).as("the consumer aborted the stream and then closed it")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("nobody read a byte of the stream").isZero();
    }

    @Test
    void streamIsAbortedAndThenClosedWhenTheExchangeCannotBeCreated() throws Exception {
        objects.put("a.bin", new byte[] { 0x41 });
        failingResults.add("a.bin");

        // one poll only, so that the consumer gets the object once
        addStreamRoute("&repeatCount=1&exceptionHandler=#recordErrors");

        RecordingStream stream = closedStream("a.bin");
        await().atMost(20, TimeUnit.SECONDS).untilAsserted(
                () -> assertThat(handled).as("the poll failed, as the consumer could not create the exchange")
                        .containsExactly("the ETag cannot be read"));
        assertThat(stream.calls()).as("the consumer aborted the stream and then closed it")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("nobody read a byte of the stream").isZero();
    }

    @Test
    void streamIsClosedWhenTheAbortFails() throws Exception {
        objects.put("a.bin", new byte[] { 0x41 });
        failingAborts.add("a.bin");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        addStreamRoute("");

        mock.assertIsSatisfied();
        RecordingStream stream = closedStream("a.bin");
        assertThat(stream.calls()).as("the consumer aborted the stream and then closed it, although the abort failed")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("nobody read a byte of the stream").isZero();
    }

    @Test
    void creationErrorIsKeptWhenTheAbortFails() throws Exception {
        objects.put("a.bin", new byte[] { 0x41 });
        failingResults.add("a.bin");
        failingAborts.add("a.bin");

        // one poll only, so that the consumer gets the object once
        addStreamRoute("&repeatCount=1&exceptionHandler=#recordErrors");

        RecordingStream stream = closedStream("a.bin");
        await().atMost(20, TimeUnit.SECONDS).untilAsserted(
                () -> assertThat(handled).as("the poll failed with the error of the creation, not of the abort")
                        .containsExactly("the ETag cannot be read"));
        assertThat(stream.calls()).as("the consumer aborted the stream and then closed it, although the abort failed")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("nobody read a byte of the stream").isZero();
    }

    @Test
    void streamIsReadAndClosedWithoutAbortByDefault() throws Exception {
        objects.put("a.bin", new byte[] { 0x41, 0x42, 0x43 });
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&deleteAfterRead=true")
                        .to("mock:result");
            }
        });

        mock.assertIsSatisfied();
        assertThat(mock.getExchanges().get(0).getIn().getBody()).isEqualTo(new byte[] { 0x41, 0x42, 0x43 });
        RecordingStream stream = closedStream("a.bin");
        assertThat(stream.calls()).as("the consumer closed the stream and did not abort it").containsExactly("close");
        assertThat(stream.bytesRead()).as("the consumer read the stream to its end").isEqualTo(3);
    }

    @Test
    void streamIsAbortedAndThenClosedWhenTheReadFails() throws Exception {
        objects.put("a.bin", new byte[] { 0x41, 0x42, 0x43 });
        failingReads.put("a.bin", new IOException("the read fails"));

        // one poll only, so that the consumer gets the object once
        addBodyRoute("&repeatCount=1&exceptionHandler=#recordErrors");

        RecordingStream stream = closedStream("a.bin");
        // IOUtils.toByteArray of the SDK wraps the IOException of the read in a RuntimeException
        await().atMost(20, TimeUnit.SECONDS).untilAsserted(
                () -> assertThat(handled).as("the poll failed with the error of the read")
                        .containsExactly("java.io.IOException: the read fails"));
        assertThat(stream.calls()).as("the consumer aborted the stream and then closed it")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("the consumer did not read the rest of the stream").isEqualTo(1);
    }

    @Test
    void streamIsAbortedAndThenClosedWhenTheReadFailsWithAnError() throws Exception {
        objects.put("a.bin", new byte[] { 0x41, 0x42, 0x43 });
        OutOfMemoryError error = new OutOfMemoryError("the object does not fit in memory");
        failingReads.put("a.bin", error);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&deleteAfterRead=true")
                        .routeId("oss")
                        .to("mock:result");
            }
        });

        RecordingStream stream = closedStream("a.bin");
        assertThat(stream.calls()).as("the consumer aborted the stream and then closed it")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("the consumer did not read the rest of the stream").isEqualTo(1);
        // the Error is not swallowed: it stops the consumer as its fatal error
        OSSConsumer consumer = (OSSConsumer) context.getRoute("oss").getConsumer();
        await().atMost(20, TimeUnit.SECONDS).untilAsserted(
                () -> assertThat(consumer.getFatalError()).as("the fatal error of the consumer").isSameAs(error));
    }

    @Test
    void readErrorIsKeptWhenTheAbortFails() throws Exception {
        objects.put("a.bin", new byte[] { 0x41, 0x42, 0x43 });
        failingReads.put("a.bin", new IOException("the read fails"));
        failingAborts.add("a.bin");

        // one poll only, so that the consumer gets the object once
        addBodyRoute("&repeatCount=1&exceptionHandler=#recordErrors");

        RecordingStream stream = closedStream("a.bin");
        await().atMost(20, TimeUnit.SECONDS).untilAsserted(
                () -> assertThat(handled).as("the poll failed with the error of the read, not of the abort")
                        .containsExactly("java.io.IOException: the read fails"));
        assertThat(stream.calls()).as("the consumer aborted the stream and then closed it, although the abort failed")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("the consumer did not read the rest of the stream").isEqualTo(1);
    }

    @Test
    void streamThatIsNotAbortableIsClosedWhenTheExchangeIsDone() throws Exception {
        objects.put("a.bin", new byte[] { 0x41 });
        notAbortable.add("a.bin");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        addStreamRoute("");

        mock.assertIsSatisfied();
        RecordingStream stream = closedStream("a.bin");
        assertThat(stream.calls()).as("the consumer closed the stream").containsExactly("close");
        // the consumer deletes the object when the exchange completes, and not when it fails
        await().atMost(10, TimeUnit.SECONDS).until(objects::isEmpty);
    }

    private void addBodyRoute(String options) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&deleteAfterRead=true" + options)
                        .to("mock:result");
            }
        });
    }

    private void addStreamRoute(String options) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&deleteAfterRead=true"
                     + "&includeBody=false" + options)
                        .streamCache(false)
                        .to("mock:result");
            }
        });
    }

    /**
     * Waits until the consumer closes the stream of the first get of the object, and returns that stream.
     */
    private RecordingStream closedStream(String key) {
        await("the consumer closes the stream of the first get of " + key).atMost(20, TimeUnit.SECONDS).until(() -> {
            List<RecordingStream> list = streams.get(key);
            return list != null && !list.isEmpty() && list.get(0).calls().contains("close");
        });
        return streams.get(key).get(0);
    }

    private OSSClient ossClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenAnswer(i -> {
            List<ObjectSummary> contents = objects.keySet().stream().map(key -> {
                ObjectSummary summary = Mockito.mock(ObjectSummary.class);
                Mockito.when(summary.key()).thenReturn(key);
                return summary;
            }).toList();
            ListObjectsV2Result result = Mockito.mock(ListObjectsV2Result.class);
            Mockito.when(result.contents()).thenReturn(contents);
            return result;
        });
        Mockito.when(client.getObject(Mockito.any(GetObjectRequest.class))).thenAnswer(i -> {
            String key = i.<GetObjectRequest> getArgument(0).key();
            RecordingStream stream = new RecordingStream(objects.get(key), failingReads.get(key));
            streams.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>()).add(stream);
            InputStream body = stream;
            if (failingAborts.contains(key)) {
                body = AbortableInputStream.create(stream, () -> {
                    stream.abort();
                    throw new IllegalStateException("the abort fails");
                });
            } else if (!notAbortable.contains(key)) {
                body = AbortableInputStream.create(stream, stream::abort);
            }
            GetObjectResult result = GetObjectResult.newBuilder().innerBody(body).build();
            if (failingResults.contains(key)) {
                result = Mockito.spy(result);
                Mockito.doThrow(new IllegalStateException("the ETag cannot be read")).when(result).eTag();
            }
            return result;
        });
        Mockito.when(client.deleteObject(Mockito.any(DeleteObjectRequest.class))).thenAnswer(i -> {
            objects.remove(i.<DeleteObjectRequest> getArgument(0).key());
            return null;
        });
        return client;
    }

    /**
     * The content of an object. It records the calls of close() and abort() in their order, and how far a reader read
     * it. An AbortableInputStream over it passes its abort() to this stream. A read failure, when there is one, fails
     * the read after the first byte.
     */
    static final class RecordingStream extends InputStream {

        private final byte[] content;
        private final Throwable readFailure;
        private final List<String> calls = new CopyOnWriteArrayList<>();
        private int pos;

        RecordingStream(byte[] content, Throwable readFailure) {
            this.content = content;
            this.readFailure = readFailure;
        }

        List<String> calls() {
            return calls;
        }

        int bytesRead() {
            return pos;
        }

        void abort() {
            calls.add("abort");
        }

        @Override
        public int read() throws IOException {
            failRead();
            return pos < content.length ? content[pos++] & 0xff : -1;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            failRead();
            if (len == 0) {
                return 0;
            }
            if (pos >= content.length) {
                return -1;
            }
            // a failing read gives the first byte only, so that the failure is part way through the object
            int count = Math.min(len, content.length - pos);
            if (readFailure != null) {
                count = Math.min(count, 1 - pos);
            }
            System.arraycopy(content, pos, b, off, count);
            pos += count;
            return count;
        }

        private void failRead() throws IOException {
            if (readFailure == null || pos < 1) {
                return;
            }
            if (readFailure instanceof IOException e) {
                throw e;
            }
            if (readFailure instanceof Error e) {
                throw e;
            }
            throw (RuntimeException) readFailure;
        }

        @Override
        public void close() {
            calls.add("close");
        }
    }
}
