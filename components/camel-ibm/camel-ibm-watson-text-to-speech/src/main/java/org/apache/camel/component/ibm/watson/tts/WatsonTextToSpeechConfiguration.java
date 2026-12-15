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
package org.apache.camel.component.ibm.watson.tts;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
public class WatsonTextToSpeechConfiguration implements Cloneable {

    @UriParam(label = "security", security = "secret",
              description = "The IBM Cloud API key of the Text to Speech service instance. The client gets IAM access tokens"
                            + " with it. The endpoint fails to start without it.")
    @Metadata(required = true)
    private String apiKey;

    @UriParam(label = "common",
              description = "The URL of the Text to Speech service instance, for example"
                            + " https://api.eu-de.text-to-speech.watson.cloud.ibm.com. If not set, the IBM Watson SDK uses"
                            + " https://api.us-south.text-to-speech.watson.cloud.ibm.com, unless its external configuration,"
                            + " such as the TEXT_TO_SPEECH_URL environment variable, gives a URL.")
    private String serviceUrl;

    @UriParam(label = "producer",
              description = "The operation that the producer performs: synthesize converts text to audio, listVoices and"
                            + " getVoice return the voices, listCustomModels and getCustomModel the custom models, and"
                            + " getPronunciation the pronunciation of a word. The CamelIBMWatsonTTSOperation header replaces"
                            + " this option, and the producer fails if neither is set.")
    private WatsonTextToSpeechOperations operation;

    @UriParam(label = "producer", defaultValue = "en-US_MichaelV3Voice",
              description = "The voice that synthesize speaks with, for example en-US_AllisonV3Voice, en-GB_KateV3Voice or"
                            + " es-ES_EnriqueV3Voice. Use a voice of the language of the text; listVoices returns the"
                            + " available voices. getPronunciation returns the pronunciation in the language"
                            + " of this voice. The CamelIBMWatsonTTSVoice header replaces this option.")
    private String voice = "en-US_MichaelV3Voice";

    @UriParam(label = "producer", defaultValue = "audio/wav",
              description = "The audio format (MIME type) that synthesize returns, for example audio/wav, audio/mp3,"
                            + " audio/flac, audio/ogg;codecs=opus or audio/webm. audio/l16, audio/alaw and audio/mulaw also"
                            + " need the sampling rate, as in audio/l16;rate=22050. The CamelIBMWatsonTTSAccept header"
                            + " replaces this option.")
    private String accept = "audio/wav";

    @UriParam(label = "producer",
              description = "The customization ID (a GUID) of the custom model that synthesize uses, which defines custom"
                            + " pronunciations of words. The language of the custom model must match the language of the"
                            + " voice, and the custom model must belong to the service instance of the apiKey. If not set,"
                            + " the voice is used with no customization. The CamelIBMWatsonTTSCustomizationId header"
                            + " replaces this option.")
    private String customizationId;

    public String getApiKey() {
        return apiKey;
    }

    /**
     * The IBM Cloud API key of the Text to Speech service instance. The client gets IAM access tokens with it. The
     * endpoint fails to start without it.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getServiceUrl() {
        return serviceUrl;
    }

    /**
     * The URL of the Text to Speech service instance, for example
     * https://api.eu-de.text-to-speech.watson.cloud.ibm.com. If not set, the IBM Watson SDK uses
     * https://api.us-south.text-to-speech.watson.cloud.ibm.com, unless its external configuration, such as the
     * TEXT_TO_SPEECH_URL environment variable, gives a URL.
     */
    public void setServiceUrl(String serviceUrl) {
        this.serviceUrl = serviceUrl;
    }

    public WatsonTextToSpeechOperations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs: synthesize converts text to audio, listVoices and getVoice return the
     * voices, listCustomModels and getCustomModel the custom models, and getPronunciation the pronunciation of a word.
     * The CamelIBMWatsonTTSOperation header replaces this option, and the producer fails if neither is set.
     */
    public void setOperation(WatsonTextToSpeechOperations operation) {
        this.operation = operation;
    }

    public String getVoice() {
        return voice;
    }

    /**
     * The voice that synthesize speaks with, for example en-US_AllisonV3Voice, en-GB_KateV3Voice or
     * es-ES_EnriqueV3Voice. Use a voice of the language of the text; listVoices returns the available voices.
     * getPronunciation returns the pronunciation in the language of this voice. The CamelIBMWatsonTTSVoice header
     * replaces this option.
     */
    public void setVoice(String voice) {
        this.voice = voice;
    }

    public String getAccept() {
        return accept;
    }

    /**
     * The audio format (MIME type) that synthesize returns, for example audio/wav, audio/mp3, audio/flac,
     * audio/ogg;codecs=opus or audio/webm. audio/l16, audio/alaw and audio/mulaw also need the sampling rate, as in
     * audio/l16;rate=22050. The CamelIBMWatsonTTSAccept header replaces this option.
     */
    public void setAccept(String accept) {
        this.accept = accept;
    }

    public String getCustomizationId() {
        return customizationId;
    }

    /**
     * The customization ID (a GUID) of the custom model that synthesize uses, which defines custom pronunciations of
     * words. The language of the custom model must match the language of the voice, and the custom model must belong to
     * the service instance of the apiKey. If not set, the voice is used with no customization. The
     * CamelIBMWatsonTTSCustomizationId header replaces this option.
     */
    public void setCustomizationId(String customizationId) {
        this.customizationId = customizationId;
    }

    public WatsonTextToSpeechConfiguration copy() {
        try {
            return (WatsonTextToSpeechConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
