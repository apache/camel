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
package org.apache.camel.component.aws2.s3;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOError;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.channels.ClosedByInterruptException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.SdkHttpResponse;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadResponse;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadResponse;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.model.UploadPartResponse;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * With multiPartUpload=true, a stream whose length is not known is uploaded part by part as it is read, instead of
 * being copied first to find its length.
 */
class AWS2S3ProducerMultipartUnknownLengthTest {

    // larger than the first buffer, and not a multiple of it, so the first part is read into a growing buffer
    private static final int PART_SIZE = 100_000;
    private static final Map<String, String> METADATA = Map.of("origin", "camel");

    @Mock
    private AWS2S3Endpoint endpoint;

    @Mock
    private AWS2S3Configuration configuration;

    @Mock
    private S3Client s3Client;

    private AWS2S3Producer producer;
    private DefaultCamelContext camelContext;

    private final List<UploadedPart> uploadedParts = new ArrayList<>();
    private Long putContentLength;
    private byte[] putContent;
    // the state of the body stream when the put starts
    private ProbeStream probe;
    private long putProbeBytesRead = -1;
    private boolean putProbeClosed;

    private record UploadedPart(int partNumber, long contentLength, byte[] content, byte[] contentReadAgain, long bytesRead) {
    }

    private AutoCloseable mocks;

    @BeforeEach
    void setUp() {
        mocks = MockitoAnnotations.openMocks(this);
        camelContext = new DefaultCamelContext();
        when(endpoint.getConfiguration()).thenReturn(configuration);
        when(endpoint.getCamelContext()).thenReturn(camelContext);
        when(endpoint.getS3Client()).thenReturn(s3Client);
        when(configuration.getBucketName()).thenReturn("test-bucket");
        when(configuration.isMultiPartUpload()).thenReturn(true);
        when(configuration.getPartSize()).thenReturn((long) PART_SIZE);
        when(s3Client.createMultipartUpload(any(CreateMultipartUploadRequest.class)))
                .thenReturn(CreateMultipartUploadResponse.builder().uploadId("upload-1").build());
        when(s3Client.completeMultipartUpload(any(CompleteMultipartUploadRequest.class)))
                .thenReturn((CompleteMultipartUploadResponse) CompleteMultipartUploadResponse.builder().eTag("etag")
                        .versionId("version-1")
                        .sdkHttpResponse(SdkHttpResponse.builder().statusCode(200).build())
                        .build());
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(invocation -> {
            PutObjectRequest request = invocation.getArgument(0);
            RequestBody body = invocation.getArgument(1);
            putContentLength = request.contentLength();
            if (probe != null) {
                putProbeBytesRead = probe.bytesRead;
                putProbeClosed = probe.closed;
            }
            try (InputStream is = body.contentStreamProvider().newStream()) {
                putContent = is.readAllBytes();
            }
            return PutObjectResponse.builder().eTag("put-etag")
                    .sdkHttpResponse(SdkHttpResponse.builder().statusCode(200).build())
                    .build();
        });
        producer = new AWS2S3Producer(endpoint);
    }

    @AfterEach
    void tearDown() throws Exception {
        camelContext.close();
        mocks.close();
    }

    /**
     * Records each part when it is uploaded: the client reads the part during the call, so the buffer of the producer
     * may hold the next part once the call returned.
     */
    private void recordParts(ProbeStream stream) {
        when(s3Client.uploadPart(any(UploadPartRequest.class), any(RequestBody.class))).thenAnswer(invocation -> {
            UploadPartRequest request = invocation.getArgument(0);
            RequestBody body = invocation.getArgument(1);
            byte[] content;
            try (InputStream is = body.contentStreamProvider().newStream()) {
                content = is.readAllBytes();
            }
            // a retry of the SDK reads the part again
            byte[] contentReadAgain;
            try (InputStream is = body.contentStreamProvider().newStream()) {
                contentReadAgain = is.readAllBytes();
            }
            uploadedParts.add(new UploadedPart(
                    request.partNumber(), body.optionalContentLength().orElse(-1L), content, contentReadAgain,
                    stream != null ? stream.bytesRead : -1));
            return UploadPartResponse.builder().eTag("etag-" + request.partNumber()).build();
        });
    }

    private static byte[] payload(int size) {
        byte[] payload = new byte[size];
        new Random(size).nextBytes(payload);
        return payload;
    }

    private Exchange exchange(ProbeStream body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setHeader(AWS2S3Constants.KEY, "my-key");
        exchange.getIn().setHeader(AWS2S3Constants.METADATA, METADATA);
        exchange.getIn().setHeader(AWS2S3Constants.CONTENT_TYPE, "application/pdf");
        exchange.getIn().setBody(body);
        probe = body;
        return exchange;
    }

    @Test
    void streamLargerThanAPartIsUploadedAsItIsRead() throws Exception {
        byte[] payload = payload(3 * PART_SIZE + 4321);
        ProbeStream stream = new ProbeStream(payload);
        recordParts(stream);
        Exchange exchange = exchange(stream);

        producer.process(exchange);

        assertEquals(4, uploadedParts.size());
        // the first part is uploaded once it is read, before the rest of the stream
        assertEquals(PART_SIZE, uploadedParts.get(0).bytesRead());
        ByteArrayOutputStream uploaded = new ByteArrayOutputStream();
        for (int i = 0; i < uploadedParts.size(); i++) {
            UploadedPart part = uploadedParts.get(i);
            assertEquals(i + 1, part.partNumber());
            assertEquals(part.content().length, part.contentLength());
            uploaded.write(part.content());
        }
        assertEquals(PART_SIZE, uploadedParts.get(2).contentLength());
        assertEquals(4321, uploadedParts.get(3).contentLength());
        assertArrayEquals(payload, uploaded.toByteArray());
        assertTrue(stream.closed);

        ArgumentCaptor<CreateMultipartUploadRequest> create = ArgumentCaptor.forClass(CreateMultipartUploadRequest.class);
        verify(s3Client).createMultipartUpload(create.capture());
        assertEquals("test-bucket", create.getValue().bucket());
        assertEquals("my-key", create.getValue().key());
        assertEquals(METADATA, create.getValue().metadata());
        assertEquals("application/pdf", create.getValue().contentType());

        ArgumentCaptor<CompleteMultipartUploadRequest> complete
                = ArgumentCaptor.forClass(CompleteMultipartUploadRequest.class);
        verify(s3Client).completeMultipartUpload(complete.capture());
        assertEquals("upload-1", complete.getValue().uploadId());
        assertEquals(List.of(1, 2, 3, 4),
                complete.getValue().multipartUpload().parts().stream().map(CompletedPart::partNumber).toList());
        assertEquals(List.of("etag-1", "etag-2", "etag-3", "etag-4"),
                complete.getValue().multipartUpload().parts().stream().map(CompletedPart::eTag).toList());
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
        verify(s3Client, never()).abortMultipartUpload(any(AbortMultipartUploadRequest.class));

        assertEquals("etag", exchange.getMessage().getHeader(AWS2S3Constants.E_TAG));
        assertEquals("version-1", exchange.getMessage().getHeader(AWS2S3Constants.VERSION_ID));
        assertEquals("my-key", exchange.getMessage().getHeader(AWS2S3Constants.PRODUCED_KEY));
        assertEquals("test-bucket", exchange.getMessage().getHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME));
        assertEquals(200, exchange.getMessage().getHeader(AWS2S3Constants.HTTP_RESPONSE_CODE));
    }

    @Test
    void partCanBeReadAgainForARetry() throws Exception {
        byte[] payload = payload(2 * PART_SIZE + 10);
        ProbeStream stream = new ProbeStream(payload);
        recordParts(stream);

        producer.process(exchange(stream));

        assertEquals(3, uploadedParts.size());
        for (int i = 0; i < uploadedParts.size(); i++) {
            UploadedPart part = uploadedParts.get(i);
            byte[] expected = Arrays.copyOfRange(payload, i * PART_SIZE, Math.min(payload.length, (i + 1) * PART_SIZE));
            assertArrayEquals(expected, part.content(), "part " + part.partNumber());
            assertArrayEquals(expected, part.contentReadAgain(), "part " + part.partNumber() + " read again");
        }
    }

    @Test
    void streamEndingAtTheEndOfAPartHasNoEmptyPart() throws Exception {
        byte[] payload = payload(2 * PART_SIZE);
        ProbeStream stream = new ProbeStream(payload);
        recordParts(stream);

        producer.process(exchange(stream));

        assertEquals(2, uploadedParts.size());
        assertEquals(PART_SIZE, uploadedParts.get(0).contentLength());
        assertEquals(PART_SIZE, uploadedParts.get(1).contentLength());
        verify(s3Client).completeMultipartUpload(any(CompleteMultipartUploadRequest.class));
    }

    @Test
    void streamOfExactlyOnePartIsUploadedInOnePart() throws Exception {
        // as a body of known length equal to partSize
        byte[] payload = payload(PART_SIZE);
        ProbeStream stream = new ProbeStream(payload);
        recordParts(stream);

        producer.process(exchange(stream));

        assertEquals(1, uploadedParts.size());
        assertArrayEquals(payload, uploadedParts.get(0).content());
        verify(s3Client).completeMultipartUpload(any(CompleteMultipartUploadRequest.class));
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void streamSmallerThanAPartIsUploadedWithASinglePut() throws Exception {
        byte[] payload = payload(PART_SIZE - 1);
        ProbeStream stream = new ProbeStream(payload);
        Exchange exchange = exchange(stream);

        producer.process(exchange);

        assertEquals(PART_SIZE - 1, putContentLength);
        assertArrayEquals(payload, putContent);
        assertTrue(stream.closed);
        assertEquals("put-etag", exchange.getMessage().getHeader(AWS2S3Constants.E_TAG));
        verify(s3Client, never()).createMultipartUpload(any(CreateMultipartUploadRequest.class));
        verify(s3Client, never()).uploadPart(any(UploadPartRequest.class), any(RequestBody.class));
    }

    @Test
    void emptyStreamIsUploadedWithASinglePut() throws Exception {
        producer.process(exchange(new ProbeStream(new byte[0])));

        assertArrayEquals(new byte[0], putContent);
        verify(s3Client, never()).createMultipartUpload(any(CreateMultipartUploadRequest.class));
    }

    @Test
    void failedPartAbortsTheUpload() throws Exception {
        ProbeStream stream = new ProbeStream(payload(3 * PART_SIZE));
        SdkClientException failure = SdkClientException.create("part 2 failed");
        when(s3Client.uploadPart(any(UploadPartRequest.class), any(RequestBody.class)))
                .thenReturn(UploadPartResponse.builder().eTag("etag-1").build())
                .thenThrow(failure);

        Exception thrown = assertThrows(Exception.class, () -> producer.process(exchange(stream)));

        assertSame(failure, thrown);
        verify(s3Client, times(2)).uploadPart(any(UploadPartRequest.class), any(RequestBody.class));
        ArgumentCaptor<AbortMultipartUploadRequest> abort = ArgumentCaptor.forClass(AbortMultipartUploadRequest.class);
        verify(s3Client).abortMultipartUpload(abort.capture());
        assertEquals("upload-1", abort.getValue().uploadId());
        assertEquals("my-key", abort.getValue().key());
        assertEquals("test-bucket", abort.getValue().bucket());
        verify(s3Client, never()).completeMultipartUpload(any(CompleteMultipartUploadRequest.class));
        assertTrue(stream.closed);
    }

    @Test
    void failedAbortIsSuppressedOnThePartFailure() throws Exception {
        ProbeStream stream = new ProbeStream(payload(2 * PART_SIZE + 1));
        S3Exception failure = (S3Exception) S3Exception.builder().message("part failed").statusCode(500).build();
        SdkClientException abortFailure = SdkClientException.create("abort failed");
        when(s3Client.uploadPart(any(UploadPartRequest.class), any(RequestBody.class))).thenThrow(failure);
        when(s3Client.abortMultipartUpload(any(AbortMultipartUploadRequest.class))).thenThrow(abortFailure);

        Exception thrown = assertThrows(Exception.class, () -> producer.process(exchange(stream)));

        assertSame(failure, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(abortFailure, thrown.getSuppressed()[0]);
        assertTrue(stream.closed);
    }

    @Test
    void failedReadAbortsTheUpload() throws Exception {
        IOException failure = new IOException("connection reset");
        ProbeStream stream = new ProbeStream(payload(3 * PART_SIZE));
        stream.failAfter = PART_SIZE + 10;
        stream.failure = failure;
        recordParts(stream);

        Exception thrown = assertThrows(Exception.class, () -> producer.process(exchange(stream)));

        assertSame(failure, thrown);
        assertEquals(1, uploadedParts.size());
        verify(s3Client).abortMultipartUpload(any(AbortMultipartUploadRequest.class));
        verify(s3Client, never()).completeMultipartUpload(any(CompleteMultipartUploadRequest.class));
        assertTrue(stream.closed);
    }

    @Test
    void streamOfTheMaximumNumberOfPartsIsUploaded() throws Exception {
        // S3 accepts at most 10,000 parts: a part size of one byte reaches the limit with little data
        when(configuration.getPartSize()).thenReturn(1L);
        when(s3Client.uploadPart(any(UploadPartRequest.class), any(RequestBody.class)))
                .thenReturn(UploadPartResponse.builder().eTag("part").build());

        producer.process(exchange(new ProbeStream(payload(10_000))));

        ArgumentCaptor<CompleteMultipartUploadRequest> complete
                = ArgumentCaptor.forClass(CompleteMultipartUploadRequest.class);
        verify(s3Client).completeMultipartUpload(complete.capture());
        assertEquals(10_000, complete.getValue().multipartUpload().parts().size());
        verify(s3Client, never()).abortMultipartUpload(any(AbortMultipartUploadRequest.class));
    }

    @Test
    void streamOfMoreThanTheMaximumNumberOfPartsFails() throws Exception {
        when(configuration.getPartSize()).thenReturn(2L);
        when(s3Client.uploadPart(any(UploadPartRequest.class), any(RequestBody.class)))
                .thenReturn(UploadPartResponse.builder().eTag("part").build());
        // one byte more than 10,000 parts is enough to fail, without waiting for a whole part more
        ProbeStream stream = new ProbeStream(payload(30_000));
        stream.failAfter = 20_001;
        stream.failure = new IOException("no more data yet");

        Exception thrown = assertThrows(IllegalArgumentException.class, () -> producer.process(exchange(stream)));

        assertTrue(thrown.getMessage().contains("10000 parts"), thrown.getMessage());
        assertTrue(thrown.getMessage().contains("Increase partSize"), thrown.getMessage());
        assertEquals(20_001, stream.bytesRead);
        verify(s3Client, times(10_000)).uploadPart(any(UploadPartRequest.class), any(RequestBody.class));
        verify(s3Client).abortMultipartUpload(any(AbortMultipartUploadRequest.class));
        verify(s3Client, never()).completeMultipartUpload(any(CompleteMultipartUploadRequest.class));
        assertTrue(stream.closed);
    }

    @Test
    void partSizeThatIsNotPositiveFails() {
        when(configuration.getPartSize()).thenReturn(0L);
        ProbeStream stream = new ProbeStream(payload(10));

        Exception thrown = assertThrows(IllegalArgumentException.class, () -> producer.process(exchange(stream)));

        assertTrue(thrown.getMessage().contains("partSize"), thrown.getMessage());
        assertEquals(0, stream.bytesRead);
        assertTrue(stream.closed);
        verify(s3Client, never()).createMultipartUpload(any(CreateMultipartUploadRequest.class));
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void partSizeLargerThanAnArrayCopiesTheStreamFirst() throws Exception {
        // a part of this size cannot be read into a byte array: the stream is copied to find its length, as before
        when(configuration.getPartSize()).thenReturn((long) Integer.MAX_VALUE);
        byte[] payload = payload(1000);

        producer.process(exchange(new ProbeStream(payload)));

        // the stream was copied, and closed by the copy, before the put
        assertTrue(putProbeClosed);
        assertEquals(1000, putContentLength);
        assertArrayEquals(payload, putContent);
        verify(s3Client, never()).createMultipartUpload(any(CreateMultipartUploadRequest.class));
    }

    @Test
    void streamWithAContentLengthHeaderIsSentWithThatLength() throws Exception {
        // the length is known from the header: the stream is sent as is, as before
        byte[] payload = payload(PART_SIZE / 2);
        ProbeStream stream = new ProbeStream(payload);
        Exchange exchange = exchange(stream);
        exchange.getIn().setHeader(AWS2S3Constants.CONTENT_LENGTH, (long) payload.length);

        producer.process(exchange);

        // the stream is read by the client during the put, not before
        assertEquals(0, putProbeBytesRead);
        assertEquals(payload.length, putContentLength);
        assertArrayEquals(payload, putContent);
        verify(s3Client, never()).createMultipartUpload(any(CreateMultipartUploadRequest.class));
    }

    @Test
    void keyNameExpressionIsEvaluatedBeforeTheStreamIsRead() throws Exception {
        KeyBean keyBean = new KeyBean();
        camelContext.getRegistry().bind("keyBean", keyBean);
        when(configuration.getKeyName()).thenReturn("uploads/${bean:keyBean?method=key}");
        byte[] payload = payload(2 * PART_SIZE + 10);
        ProbeStream stream = new ProbeStream(payload);
        keyBean.probe = stream;
        // the expression reads the body, which is the stream to upload
        keyBean.bytesToRead = 3;
        recordParts(stream);
        Exchange exchange = exchange(stream);
        exchange.getIn().removeHeader(AWS2S3Constants.KEY);

        producer.process(exchange);

        // the expression is evaluated once, before the upload reads the stream
        assertEquals(1, keyBean.calls);
        assertEquals(0, keyBean.bytesReadAtCall);
        ArgumentCaptor<CreateMultipartUploadRequest> create = ArgumentCaptor.forClass(CreateMultipartUploadRequest.class);
        verify(s3Client).createMultipartUpload(create.capture());
        assertEquals("uploads/key-1", create.getValue().key());
        assertEquals("uploads/key-1", exchange.getMessage().getHeader(AWS2S3Constants.PRODUCED_KEY));
        // the bytes that the expression read are uploaded too
        ByteArrayOutputStream uploaded = new ByteArrayOutputStream();
        for (UploadedPart part : uploadedParts) {
            uploaded.write(part.content());
        }
        assertEquals(3, uploadedParts.size());
        assertArrayEquals(payload, uploaded.toByteArray());
        assertSame(stream, exchange.getIn().getBody());
    }

    @Test
    void keyNameExpressionOfTheBodyDoesNotLoseTheBody() throws Exception {
        when(configuration.getKeyName()).thenReturn("uploads/${body}");
        byte[] payload = "HelloWorld".getBytes(StandardCharsets.UTF_8);
        Exchange exchange = exchange(new ProbeStream(payload));
        exchange.getIn().removeHeader(AWS2S3Constants.KEY);

        producer.process(exchange);

        ArgumentCaptor<PutObjectRequest> put = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(put.capture(), any(RequestBody.class));
        assertEquals("uploads/HelloWorld", put.getValue().key());
        assertArrayEquals(payload, putContent);
    }

    @Test
    void keyNameExpressionSeesABodyThatIsNotTheStream(@TempDir Path tempDir) throws Exception {
        // a URL body is converted to a stream of unknown length: the expression sees the URL, not the stream
        byte[] payload = payload(2 * PART_SIZE + 10);
        URL url = Files.write(tempDir.resolve("source.bin"), payload).toUri().toURL();
        when(configuration.getKeyName()).thenReturn("uploads/${body.file}");
        recordParts(null);
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody(url);

        producer.process(exchange);

        ArgumentCaptor<CreateMultipartUploadRequest> create = ArgumentCaptor.forClass(CreateMultipartUploadRequest.class);
        verify(s3Client).createMultipartUpload(create.capture());
        assertEquals("uploads/" + url.getFile(), create.getValue().key());
        ByteArrayOutputStream uploaded = new ByteArrayOutputStream();
        for (UploadedPart part : uploadedParts) {
            uploaded.write(part.content());
        }
        assertEquals(3, uploadedParts.size());
        assertArrayEquals(payload, uploaded.toByteArray());
        assertSame(url, exchange.getIn().getBody());
    }

    @Test
    void keyNameExpressionIsEvaluatedOnceForASinglePut() throws Exception {
        KeyBean keyBean = new KeyBean();
        camelContext.getRegistry().bind("keyBean", keyBean);
        when(configuration.getKeyName()).thenReturn("uploads/${bean:keyBean?method=key}");
        ProbeStream stream = new ProbeStream(payload(10));
        keyBean.probe = stream;
        Exchange exchange = exchange(stream);
        exchange.getIn().removeHeader(AWS2S3Constants.KEY);

        producer.process(exchange);

        assertEquals(1, keyBean.calls);
        assertEquals(0, keyBean.bytesReadAtCall);
        ArgumentCaptor<PutObjectRequest> put = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(put.capture(), any(RequestBody.class));
        assertEquals("uploads/key-1", put.getValue().key());
    }

    @Test
    void uploadIsAbortedWhenTheThreadIsInterrupted() throws Exception {
        ProbeStream stream = new ProbeStream(payload(3 * PART_SIZE));
        stream.failAfter = PART_SIZE + 10;
        stream.failure = new ClosedByInterruptException();
        stream.interruptOnFailure = true;
        recordParts(stream);
        // the client does not send a request on an interrupted thread
        boolean[] interruptedAtAbort = new boolean[1];
        when(s3Client.abortMultipartUpload(any(AbortMultipartUploadRequest.class))).thenAnswer(invocation -> {
            interruptedAtAbort[0] = Thread.currentThread().isInterrupted();
            return AbortMultipartUploadResponse.builder().build();
        });

        try {
            Exception thrown = assertThrows(Exception.class, () -> producer.process(exchange(stream)));

            assertSame(stream.failure, thrown);
            verify(s3Client).abortMultipartUpload(any(AbortMultipartUploadRequest.class));
            assertFalse(interruptedAtAbort[0]);
            // the interrupt is restored after the abort
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void errorOfAReadAbortsTheUpload() throws Exception {
        ProbeStream stream = new ProbeStream(payload(3 * PART_SIZE));
        stream.failAfter = PART_SIZE;
        stream.error = new IOError(new IOException("disk failure"));
        recordParts(stream);

        Throwable thrown = assertThrows(IOError.class, () -> producer.process(exchange(stream)));

        assertSame(stream.error, thrown);
        assertEquals(1, uploadedParts.size());
        verify(s3Client).abortMultipartUpload(any(AbortMultipartUploadRequest.class));
        verify(s3Client, never()).completeMultipartUpload(any(CompleteMultipartUploadRequest.class));
        assertTrue(stream.closed);
    }

    @Test
    void failedCloseAfterTheObjectIsStoredDoesNotFailTheUpload() throws Exception {
        ProbeStream stream = new ProbeStream(payload(2 * PART_SIZE + 1));
        stream.closeFailure = new IllegalStateException("close failed");
        recordParts(stream);
        Exchange exchange = exchange(stream);

        producer.process(exchange);

        assertTrue(stream.closed);
        verify(s3Client).completeMultipartUpload(any(CompleteMultipartUploadRequest.class));
        assertEquals("etag", exchange.getMessage().getHeader(AWS2S3Constants.E_TAG));
    }

    @Test
    void sameErrorOfThePartAndTheAbortIsReported() throws Exception {
        ProbeStream stream = new ProbeStream(payload(2 * PART_SIZE));
        SdkClientException failure = SdkClientException.create("service unavailable");
        when(s3Client.uploadPart(any(UploadPartRequest.class), any(RequestBody.class))).thenThrow(failure);
        when(s3Client.abortMultipartUpload(any(AbortMultipartUploadRequest.class))).thenThrow(failure);

        Exception thrown = assertThrows(Exception.class, () -> producer.process(exchange(stream)));

        assertSame(failure, thrown);
        assertEquals(0, thrown.getSuppressed().length);
    }

    @Test
    void failedCloseIsSuppressedOnThePartFailure() throws Exception {
        ProbeStream stream = new ProbeStream(payload(2 * PART_SIZE));
        stream.closeFailure = new IllegalStateException("close failed");
        SdkClientException failure = SdkClientException.create("part failed");
        when(s3Client.uploadPart(any(UploadPartRequest.class), any(RequestBody.class))).thenThrow(failure);

        Exception thrown = assertThrows(Exception.class, () -> producer.process(exchange(stream)));

        assertSame(failure, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(stream.closeFailure, thrown.getSuppressed()[0]);
    }

    /**
     * Gives the key of the object, and records when it is called.
     */
    public static final class KeyBean {
        private ProbeStream probe;
        private int bytesToRead;
        private int calls;
        private long bytesReadAtCall = -1;

        public String key(Exchange exchange) throws IOException {
            calls++;
            bytesReadAtCall = probe.bytesRead;
            if (bytesToRead > 0) {
                exchange.getIn().getBody(InputStream.class).readNBytes(bytesToRead);
            }
            return "key-" + calls;
        }
    }

    /**
     * A stream that can be read once, whose length is not known, as a network stream. It counts the bytes read from it.
     */
    private static final class ProbeStream extends FilterInputStream {
        private long bytesRead;
        private boolean closed;
        private long failAfter = Long.MAX_VALUE;
        private IOException failure;
        private boolean interruptOnFailure;
        private Error error;
        private RuntimeException closeFailure;

        ProbeStream(byte[] content) {
            super(new ByteArrayInputStream(content));
        }

        @Override
        public int read() throws IOException {
            checkFailure();
            int b = super.read();
            if (b >= 0) {
                bytesRead++;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            checkFailure();
            int n = super.read(b, off, (int) Math.min(len, Math.max(1, failAfter - bytesRead)));
            if (n > 0) {
                bytesRead += n;
            }
            return n;
        }

        private void checkFailure() throws IOException {
            if (bytesRead >= failAfter) {
                if (interruptOnFailure) {
                    Thread.currentThread().interrupt();
                }
                if (error != null) {
                    throw error;
                }
                throw failure;
            }
        }

        @Override
        public boolean markSupported() {
            return false;
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
            if (closeFailure != null) {
                throw closeFailure;
            }
        }
    }
}
