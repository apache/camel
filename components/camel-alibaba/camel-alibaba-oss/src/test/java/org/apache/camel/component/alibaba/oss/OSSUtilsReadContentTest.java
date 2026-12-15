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
import java.util.HashMap;
import java.util.Map;

import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.transport.AbortableInputStream;
import org.apache.camel.component.alibaba.oss.GetObjectAbortStreamTest.RecordingStream;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The read of the content of an object into a byte array, which the consumer and getObject use with includeBody=true.
 * Each object is a real GetObjectResult of the SDK. When it has a body, that body is an AbortableInputStream over a
 * recording stream.
 */
class OSSUtilsReadContentTest {

    private static final byte[] CONTENT = { 0x41, 0x42, 0x43, 0x44 };

    @Test
    void streamWithTheContentLengthIsReadIntoOneArrayOfThatLength() throws Exception {
        RecordingStream stream = new RecordingStream(CONTENT, null);

        byte[] content = OSSUtils.readContent("a.bin", result(stream, "4"));

        assertThat(content).containsExactly(CONTENT);
        // the array that the stream filled is the result, so the read made no second copy
        assertThat(content).isSameAs(stream.lastArray());
        assertThat(stream.calls()).containsExactly("close");
    }

    @Test
    void streamWithoutAContentLengthIsReadToItsEnd() throws Exception {
        RecordingStream stream = new RecordingStream(CONTENT, null);

        assertThat(OSSUtils.readContent("a.bin", result(stream, null))).containsExactly(CONTENT);
        assertThat(stream.calls()).containsExactly("close");
    }

    @Test
    void streamShorterThanTheContentLengthGivesTheBytesThatCame() throws Exception {
        RecordingStream stream = new RecordingStream(CONTENT, null);

        assertThat(OSSUtils.readContent("a.bin", result(stream, "10"))).containsExactly(CONTENT);
        assertThat(stream.calls()).containsExactly("close");
    }

    @Test
    void streamLongerThanTheContentLengthIsReadToItsEnd() throws Exception {
        RecordingStream stream = new RecordingStream(CONTENT, null);

        assertThat(OSSUtils.readContent("a.bin", result(stream, "2"))).containsExactly(CONTENT);
        assertThat(stream.calls()).containsExactly("close");
    }

    @Test
    void objectWithoutAStreamGivesAnEmptyArray() throws Exception {
        GetObjectResult result = GetObjectResult.newBuilder()
                .headers(Map.of("Content-Length", "0"))
                .build();

        assertThat(OSSUtils.readContent("a.bin", result)).isEmpty();
    }

    @Test
    void objectTooLargeForAByteArrayFailsBeforeTheRead() {
        RecordingStream stream = new RecordingStream(CONTENT, null);

        assertThatThrownBy(() -> OSSUtils.readContent("big.bin", result(stream, "3000000000")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The object big.bin has 3000000000 bytes, which is too much for a byte array."
                            + " Set includeBody=false to get its content as a stream");
        assertThat(stream.bytesRead()).isZero();
        assertThat(stream.calls()).containsExactly("abort", "close");
    }

    @Test
    void failureOfTheCloseIsAddedToTheFailureOfTheRead() {
        IOException readFailure = new IOException("the read fails");
        IOException closeFailure = new IOException("the close fails");
        RecordingStream stream = new RecordingStream(CONTENT, readFailure);
        stream.failClose(closeFailure);

        assertThatThrownBy(() -> OSSUtils.readContent("a.bin", result(stream, "4"))).isSameAs(readFailure);
        assertThat(readFailure.getSuppressed()).containsExactly(closeFailure);
        assertThat(stream.calls()).containsExactly("abort", "close");
    }

    @Test
    void failureThatTheAbortThrowsAgainIsNotAddedToItself() {
        OutOfMemoryError error = new OutOfMemoryError("the object does not fit in memory");
        RecordingStream stream = new RecordingStream(CONTENT, error);
        GetObjectResult result = GetObjectResult.newBuilder()
                .headers(Map.of("Content-Length", "4"))
                .innerBody(AbortableInputStream.create(stream, () -> {
                    stream.abort();
                    throw error;
                }))
                .build();

        // addSuppressed of the failure itself would throw an IllegalArgumentException in place of the failure
        assertThatThrownBy(() -> OSSUtils.readContent("a.bin", result)).isSameAs(error);
        assertThat(error.getSuppressed()).isEmpty();
        assertThat(stream.calls()).containsExactly("abort", "close");
    }

    private static GetObjectResult result(RecordingStream stream, String contentLength) {
        Map<String, String> headers = new HashMap<>();
        if (contentLength != null) {
            headers.put("Content-Length", contentLength);
        }
        return GetObjectResult.newBuilder()
                .headers(headers)
                .innerBody(AbortableInputStream.create(stream, stream::abort))
                .build();
    }
}
