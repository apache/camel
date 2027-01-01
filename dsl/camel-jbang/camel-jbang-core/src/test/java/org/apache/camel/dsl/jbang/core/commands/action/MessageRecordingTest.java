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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.dsl.jbang.core.common.CliException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-29035: the recording of the messages of a route, while its integration runs.
 */
class MessageRecordingTest {

    @TempDir
    Path dir;

    private Path traceFile;
    private Path folder;

    @BeforeEach
    void setUp() {
        traceFile = dir.resolve("trace.json");
        folder = dir.resolve("orders");
    }

    private MessageRecording recording(int count) throws Exception {
        return new MessageRecording(traceFile, new MessageRecording.Options("orders", folder, count, true, false));
    }

    private void append(String text) {
        try {
            Files.writeString(traceFile, text, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String message(String id) {
        return TraceRecorderTest.line(TraceRecorderTest.trace(true, "orders", id, "in " + id, Map.of())) + "\n";
    }

    private static String answer(String id) {
        return TraceRecorderTest.line(TraceRecorderTest.last("orders", id, "out " + id, Map.of(), null)) + "\n";
    }

    @Test
    void recordsAsTheMessagesCome() throws Exception {
        MessageRecording recording = recording(2);
        // no traces yet
        assertThat(recording.read()).isFalse();

        append(message("E1"));
        assertThat(recording.read()).isFalse();
        assertThat(recording.saved()).isZero();

        append(answer("E1") + message("E2"));
        assertThat(recording.read()).isFalse();
        assertThat(recording.saved()).isEqualTo(1);
        assertThat(folder.resolve("001.txt")).hasContent("in E1");
        assertThat(folder.resolve("001.reply.txt")).hasContent("out E1");

        append(answer("E2") + message("E3") + answer("E3"));
        assertThat(recording.read()).isTrue();
        recording.finish();
        assertThat(recording.saved()).isEqualTo(2);
        assertThat(recording.withReply()).isEqualTo(2);
        assertThat(folder.resolve("003.txt")).doesNotExist();
    }

    @Test
    void aLineThatIsStillWrittenIsReadTheNextTime() throws Exception {
        MessageRecording recording = recording(20);
        String line = message("Ø1");
        byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
        // in the middle of a character of two bytes
        int half = line.indexOf('Ø') + 1;
        Files.write(traceFile, Arrays.copyOf(bytes, half));
        recording.read();

        Files.write(traceFile, Arrays.copyOfRange(bytes, half, bytes.length), StandardOpenOption.APPEND);
        append(answer("Ø1"));
        recording.read();
        assertThat(folder.resolve("001.txt")).hasContent("in Ø1");
        assertThat(recording.withReply()).isEqualTo(1);
    }

    @Test
    void messagesTracedBeforeCanBeLeftOut() throws Exception {
        append(message("E1") + answer("E1"));
        MessageRecording recording = recording(20);
        recording.skipTraced();
        append(message("E2") + answer("E2"));
        recording.read();

        assertThat(recording.saved()).isEqualTo(1);
        assertThat(folder.resolve("001.txt")).hasContent("in E2");
    }

    @Test
    void aMessageWithoutAnAnswerIsSavedAtTheEnd() throws Exception {
        append(message("E1"));
        MessageRecording recording = recording(20);
        recording.read();
        recording.finish();

        assertThat(recording.saved()).isEqualTo(1);
        assertThat(recording.withReply()).isZero();
        assertThat(recording.noReply()).containsExactly("the route was not done yet");
    }

    @Test
    void theLastAnswerThatIsNotWrittenYetIsWaitedFor() throws Exception {
        append(message("E1"));
        MessageRecording recording = recording(1);
        recording.read();
        AtomicInteger calls = new AtomicInteger();
        recording.readLast(() -> {
            // the integration writes the answer later
            if (calls.incrementAndGet() == 2) {
                append(answer("E1"));
            }
            return true;
        });
        recording.finish();

        assertThat(calls).hasValue(2);
        assertThat(recording.withReply()).isEqualTo(1);
        assertThat(folder.resolve("001.reply.txt")).hasContent("out E1");
    }

    @Test
    void anIntegrationThatEndedIsReadOnceMore() throws Exception {
        MessageRecording recording = recording(20);
        recording.read();
        AtomicInteger calls = new AtomicInteger();
        recording.readLast(() -> {
            append(message("E1") + answer("E1"));
            calls.incrementAndGet();
            return false;
        });

        assertThat(calls).hasValue(1);
        assertThat(recording.withReply()).isEqualTo(1);
    }

    @Test
    void aFolderWithMessagesIsRefused() throws Exception {
        Files.writeString(Files.createDirectories(folder).resolve("001.txt"), "Hello");
        assertThatThrownBy(() -> recording(20)).isInstanceOf(CliException.class).hasMessageContaining("has messages already");
    }
}
