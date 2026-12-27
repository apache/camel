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
package org.apache.camel.component.openai;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.openai.errors.OpenAIInvalidDataException;
import com.openai.models.audio.transcriptions.TranscriptionCreateResponse;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** The replies of the audio operations that the OpenAI mock does not produce. */
class OpenAIAudioReplyFormatTest extends CamelTestSupport {

    private static final String VERBOSE = "{\"text\":\"hello\",\"duration\":1.5,\"language\":\"en\"}";

    private HttpServer server;
    private volatile String contentType;
    private volatile String reply;
    private volatile int missingBytes;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(200, bytes.length + missingBytes);
            exchange.getResponseBody().write(bytes);
            // on JDK 25 the headers are only sent with the flush, and closing an incomplete reply does not flush
            exchange.getResponseBody().flush();
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @ParameterizedTest
    @ValueSource(strings = { "audio-transcription", "audio-translation" })
    void verboseReplyWithoutDurationAndLanguage(String operation) {
        Exchange result = send(operation, "verbose_json", "application/json", "{\"text\":\"hello\"}");

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo("hello");
        assertThat(result.getMessage().getHeader(OpenAIConstants.AUDIO_DURATION)).isNull();
        assertThat(result.getMessage().getHeader(OpenAIConstants.AUDIO_DETECTED_LANGUAGE)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "audio-transcription", "audio-translation" })
    void verboseReplyWithInvalidDurationFails(String operation) {
        Exchange result = send(operation, "verbose_json", "application/json",
                "{\"text\":\"hello\",\"duration\":\"bad\",\"language\":\"en\"}");

        assertThat(result.getException()).isInstanceOf(OpenAIInvalidDataException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "audio-transcription,json", "audio-transcription,verbose_json",
            "audio-translation,json", "audio-translation,verbose_json", "audio-translation,text" })
    void unreadableJsonFails(String operation, String format) {
        Exchange result = send(operation, format, "application/json", "{\"text\":\"hello\",\"segments\":[null]}");

        assertThat(result.getException()).isInstanceOf(OpenAIInvalidDataException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "json", "text" })
    void incompleteTranslationReplyFails(String format) {
        missingBytes = 10;

        Exchange result = send("audio-translation", format, "text/plain", "hello");

        assertThat(result.getException()).isInstanceOf(OpenAIInvalidDataException.class);
    }

    @Test
    void storedVerboseTranscriptionKeepsTheJson() {
        Exchange result = send("audio-transcription", "verbose_json&storeFullResponse=true", "application/json", VERBOSE);

        assertThat(result.getException()).isNull();
        TranscriptionCreateResponse stored = result.getProperty(
                OpenAIConstants.AUDIO_TRANSCRIPTION_RESPONSE, TranscriptionCreateResponse.class);
        assertThat(stored.isVerbose()).isTrue();
        assertThat(stored._json().isPresent()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "text,application/json", "srt,application/json", "vtt,application/json",
            "text,text/plain", "text,application/vnd.example+json" })
    void translationWithJsonReplyToAnotherFormat(String format, String contentType) {
        Exchange result = send("audio-translation", format, contentType, VERBOSE);

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo("hello");
        assertThat(result.getMessage().getHeader(OpenAIConstants.AUDIO_DURATION)).isEqualTo(1.5);
        assertThat(result.getMessage().getHeader(OpenAIConstants.AUDIO_DETECTED_LANGUAGE)).isEqualTo("en");
    }

    @Test
    void diarizedTranscription() {
        String json = "{\"task\":\"transcribe\",\"duration\":1.5,\"text\":\"hello\",\"segments\":"
                      + "[{\"type\":\"transcript.text.segment\",\"id\":\"s1\",\"start\":0.0,\"end\":1.5,\"text\":\"hello\",\"speaker\":\"A\"}]}";

        Exchange result = send("audio-transcription", "diarized_json", "application/json", json);

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo("hello");
        assertThat(result.getMessage().getHeader(OpenAIConstants.AUDIO_DURATION)).isEqualTo(1.5);
        assertThat(result.getMessage().getHeader(OpenAIConstants.AUDIO_DIARIZED_SEGMENTS, List.class)).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({
            "audio-transcription,text", "audio-transcription,srt", "audio-transcription,vtt",
            "audio-translation,text", "audio-translation,srt", "audio-translation,vtt" })
    void plainTextReply(String operation, String format) {
        String text = "1\n00:00:00,000 --> 00:00:01,500\nhello\n";

        Exchange result = send(operation, format, "text/plain", text);

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(text);
    }

    private Exchange send(String operation, String format, String contentType, String reply) {
        this.contentType = contentType;
        this.reply = reply;
        String uri = "openai:" + operation + "?audioModel=whisper-1&audioResponseFormat=" + format
                     + "&apiKey=dummy&baseUrl=http://localhost:" + server.getAddress().getPort() + "/v1";
        return template.request(uri, e -> e.getMessage().setBody(new byte[] { 0x00, 0x01, 0x02 }));
    }
}
