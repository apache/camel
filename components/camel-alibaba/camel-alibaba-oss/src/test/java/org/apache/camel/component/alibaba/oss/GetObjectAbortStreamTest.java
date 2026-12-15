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
import java.util.concurrent.CopyOnWriteArrayList;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.transport.AbortableInputStream;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * getObject with includeBody=false gives the stream of the object as the body, and does not read it. When the exchange
 * is done, the component aborts the stream, and then closes it, also when the exchange fails. With the default
 * includeBody=true the producer reads the stream to its end and closes it, without an abort. When that read fails part
 * way, with an exception or with an Error, the producer aborts the stream and then closes it, so that the close does
 * not download the rest of the object. The exchange fails with the exception of the read, also when the abort fails.
 * Camel wraps an Error of the read in a CamelExecutionException.
 * <p>
 * The fake client gives a real GetObjectResult of the SDK, with the Content-Length header of the object. Its body is an
 * AbortableInputStream, the stream type of the transport, over a recording stream. So the producer runs the real
 * GetObjectResult.abort(). The recording stream records the calls of abort() and close() in their order, and how far a
 * reader read it.
 */
class GetObjectAbortStreamTest extends CamelTestSupport {

    private static final byte[] CONTENT = { 0x41, 0x42, 0x43 };
    private static final String GET_OBJECT
            = "alibaba-oss:bucket?operation=getObject&objectName=a.bin&ossClient=#ossClient";

    // the failure of the read, after the first byte, or null
    private volatile Throwable readFailure;
    // whether abort() fails after the recording stream records it
    private volatile boolean abortFails;
    // the streams that the fake client gave, one for each get
    private final List<RecordingStream> streams = new CopyOnWriteArrayList<>();
    // the calls of the stream when the step after getObject ran
    private final List<String> callsInRoute = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("ossClient", ossClient());
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // stream caching would read the stream of the body
                from("direct:stream").streamCache(false)
                        .to(GET_OBJECT + "&includeBody=false")
                        .process(e -> callsInRoute.addAll(onlyStream().calls()))
                        .to("mock:result");

                from("direct:streamThenFail").streamCache(false)
                        .to(GET_OBJECT + "&includeBody=false")
                        .process(e -> {
                            throw new IllegalStateException("the next step fails");
                        });

                from("direct:bytes")
                        .to(GET_OBJECT)
                        .to("mock:result");
            }
        };
    }

    @Test
    void unreadStreamIsAbortedAndThenClosedWhenTheExchangeIsDone() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        Exchange exchange = template.send("direct:stream", e -> {
        });

        assertThat(exchange.getException()).as("the exception of the exchange").isNull();
        mock.assertIsSatisfied();
        assertThat(mock.getExchanges().get(0).getIn().getBody()).as("the body is the stream of the SDK")
                .isInstanceOf(AbortableInputStream.class);
        assertThat(callsInRoute)
                .as("the component had not aborted or closed the stream when the step after getObject ran")
                .isEmpty();
        RecordingStream stream = onlyStream();
        assertThat(stream.bytesRead()).as("nobody read a byte of the stream").isZero();
        assertThat(stream.calls()).as("the component aborted the stream and then closed it")
                .containsExactly("abort", "close");
    }

    @Test
    void unreadStreamIsAbortedAndThenClosedWhenTheNextStepFails() {
        Exchange exchange = template.send("direct:streamThenFail", e -> {
        });

        assertThat(exchange.getException()).as("the failure of the next step").hasMessage("the next step fails");
        RecordingStream stream = onlyStream();
        assertThat(stream.calls()).as("the component aborted the stream and then closed it")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("nobody read a byte of the stream").isZero();
    }

    @Test
    void streamIsReadAndClosedWithoutAbortByDefault() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        Exchange exchange = template.send("direct:bytes", e -> {
        });

        assertThat(exchange.getException()).as("the exception of the exchange").isNull();
        mock.assertIsSatisfied();
        assertThat(mock.getExchanges().get(0).getIn().getBody()).as("the body").isEqualTo(CONTENT);
        RecordingStream stream = onlyStream();
        assertThat(stream.calls()).as("the producer closed the stream and did not abort it").containsExactly("close");
        assertThat(stream.bytesRead()).as("the producer read the stream to its end").isEqualTo(CONTENT.length);
    }

    @Test
    void failedReadFailsTheExchangeWithItsIOExceptionAfterAnAbort() {
        IOException failure = new IOException("the read fails");
        readFailure = failure;

        Exchange exchange = template.send("direct:bytes", e -> {
        });

        assertThat(exchange.getException()).as("the exchange fails with the IOException of the read, without a wrapper")
                .isSameAs(failure);
        RecordingStream stream = onlyStream();
        assertThat(stream.calls()).as("the producer aborted the stream and then closed it")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("the producer read no further byte after the failure").isEqualTo(1);
    }

    @Test
    void readThatFailsWithAnErrorFailsTheExchangeWithThatErrorAfterAnAbort() {
        OutOfMemoryError error = new OutOfMemoryError("the object does not fit in memory");
        readFailure = error;

        Exchange exchange = template.send("direct:bytes", e -> {
        });

        // the exchange keeps an Error as the cause of a CamelExecutionException
        assertThat(exchange.getException()).as("the exchange fails with a CamelExecutionException around the Error")
                .isInstanceOf(CamelExecutionException.class);
        assertThat(exchange.getException().getCause()).as("the Error of the read").isSameAs(error);
        RecordingStream stream = onlyStream();
        assertThat(stream.calls()).as("the producer aborted the stream and then closed it")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("the producer read no further byte after the failure").isEqualTo(1);
    }

    @Test
    void failureOfTheReadIsKeptWhenTheAbortFails() {
        IOException failure = new IOException("the read fails");
        readFailure = failure;
        abortFails = true;

        Exchange exchange = template.send("direct:bytes", e -> {
        });

        assertThat(exchange.getException()).as("the exchange fails with the IOException of the read, not of the abort")
                .isSameAs(failure);
        assertThat(failure.getSuppressed()).as("the failure of the abort, which the read adds to its own failure")
                .extracting(Throwable::getMessage).containsExactly("the abort fails");
        RecordingStream stream = onlyStream();
        assertThat(stream.calls()).as("the producer aborted the stream and then closed it, although the abort failed")
                .containsExactly("abort", "close");
        assertThat(stream.bytesRead()).as("the producer read no further byte after the failure").isEqualTo(1);
    }

    /**
     * The stream of the only get of the object.
     */
    private RecordingStream onlyStream() {
        assertThat(streams).as("the gets of the object").hasSize(1);
        return streams.get(0);
    }

    private OSSClient ossClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.getObject(Mockito.any(GetObjectRequest.class))).thenAnswer(i -> {
            RecordingStream stream = new RecordingStream(CONTENT, readFailure);
            streams.add(stream);
            InputStream body;
            if (abortFails) {
                body = AbortableInputStream.create(stream, () -> {
                    stream.abort();
                    throw new IllegalStateException("the abort fails");
                });
            } else {
                body = AbortableInputStream.create(stream, stream::abort);
            }
            return GetObjectResult.newBuilder()
                    .headers(Map.of("Content-Length", String.valueOf(CONTENT.length)))
                    .innerBody(body)
                    .build();
        });
        return client;
    }

    /**
     * The content of an object. It records the calls of close() and abort() in their order, how far a reader read it,
     * and the last array that a reader read into. An AbortableInputStream over it passes its abort() to this stream. A
     * read failure, when there is one, fails the read after the first byte. A close failure, when there is one, fails
     * close() after the stream records the call.
     */
    static final class RecordingStream extends InputStream {

        private final byte[] content;
        private final Throwable readFailure;
        private final List<String> calls = new CopyOnWriteArrayList<>();
        private int pos;
        private byte[] lastArray;
        private IOException closeFailure;

        RecordingStream(byte[] content, Throwable readFailure) {
            this.content = content;
            this.readFailure = readFailure;
        }

        void failClose(IOException failure) {
            closeFailure = failure;
        }

        List<String> calls() {
            return calls;
        }

        int bytesRead() {
            return pos;
        }

        byte[] lastArray() {
            return lastArray;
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
            lastArray = b;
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
        public void close() throws IOException {
            calls.add("close");
            if (closeFailure != null) {
                throw closeFailure;
            }
        }
    }
}
