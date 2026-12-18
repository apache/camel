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

import java.util.List;

import com.openai.models.audio.transcriptions.TranscriptionCreateParams;
import org.apache.camel.Message;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultMessage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAIAudioTranscriptionParamsTest {

    private static final String ALICE = "data:audio/wav;base64,UklGRgAA";
    private static final String BOB = "data:audio/wav;base64,UklGRgBB";

    @Test
    void knownSpeakerReferencesKeepTheCommaOfEachDataUrl() {
        OpenAIConfiguration config = new OpenAIConfiguration();
        config.setAudioKnownSpeakerNames("Alice,Bob");
        config.setAudioKnownSpeakerReferences(ALICE + ", " + BOB);

        TranscriptionCreateParams params
                = OpenAIAudioTranscriptionProducer.buildParams(audioMessage(), config, "gpt-4o-transcribe-diarize");

        assertThat(params.knownSpeakerNames()).hasValue(List.of("Alice", "Bob"));
        assertThat(params.knownSpeakerReferences()).hasValue(List.of(ALICE, BOB));
    }

    @Test
    void knownSpeakerReferencesHeaderKeepsTheCommaOfEachDataUrl() {
        Message in = audioMessage();
        in.setHeader(OpenAIConstants.AUDIO_KNOWN_SPEAKER_REFERENCES, ALICE + "," + BOB);

        TranscriptionCreateParams params
                = OpenAIAudioTranscriptionProducer.buildParams(in, new OpenAIConfiguration(), "gpt-4o-transcribe-diarize");

        assertThat(params.knownSpeakerReferences()).hasValue(List.of(ALICE, BOB));
    }

    private static Message audioMessage() {
        Message in = new DefaultMessage(new DefaultCamelContext());
        in.setBody(new byte[] { 0x00, 0x01, 0x02 });
        return in;
    }
}
