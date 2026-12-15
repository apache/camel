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
package org.apache.camel.component.google.texttospeech;

import com.google.cloud.texttospeech.v1.TextToSpeechClient;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class GoogleCloudTextToSpeechConfiguration implements Cloneable, GoogleCommonConfiguration {

    @UriPath(label = "common",
             description = "The operation to perform: synthesize turns the text of the message body into audio, listVoices"
                           + " lists the voices that the service supports. The CamelGoogleCloudTextToSpeechOperation"
                           + " header overrides it.")
    @Metadata(required = true)
    private String operation;

    @UriParam(label = "common",
              description = "The service account key file (JSON) used to create the TextToSpeechClient. It is loaded as a"
                            + " resource with the classpath:, file:, http: or https: prefix, or base64: followed by the"
                            + " Base64 encoded content of the file. A value without a prefix is looked up on the classpath"
                            + " first, then in the file system. When not set, the Application Default Credentials are"
                            + " used, for example from the GOOGLE_APPLICATION_CREDENTIALS environment variable. Not used"
                            + " when the client option is set.")
    private String serviceAccountKey;

    @UriParam(label = "producer", defaultValue = "en-US",
              description = "The BCP-47 language tag of the voice, such as en-US or fr-FR. For synthesize it is the"
                            + " language code of the VoiceSelectionParams; the service may pick a voice of another region"
                            + " (or a close language) when it has no voice for this one. For listVoices it returns only the"
                            + " voices that can speak this language, and only when the option is set: the default en-US"
                            + " applies to synthesize, and without the option listVoices returns the voices of all"
                            + " languages.")
    private String languageCode = "en-US";
    // whether languageCode was set: listVoices filters by the language only then, not by the default
    private boolean languageCodeSet;

    @UriParam(label = "producer",
              description = "The name of the voice for synthesize, such as en-US-Wavenet-D, as returned by listVoices."
                            + " When not set, the service chooses a voice for the language in the languageCode option.")
    private String voiceName;

    @UriParam(label = "producer", defaultValue = "MP3",
              description = "The encoding of the audio that synthesize returns, as the name of an AudioEncoding"
                            + " constant (case-sensitive): MP3, OGG_OPUS, LINEAR16, MULAW or ALAW (these three with a WAV"
                            + " header), PCM (16-bit linear PCM without a header) or M4A.")
    private String audioEncoding = "MP3";

    @UriParam(label = "producer",
              description = "The speaking rate of synthesize, from 0.25 to 2.0: 1.0 is the native speed of the voice,"
                            + " 2.0 twice as fast and 0.5 half as fast. When not set (or 0.0), the native speed is used;"
                            + " other values outside the range fail the request.")
    private Double speakingRate;

    @UriParam(label = "producer",
              description = "The change of the speaking pitch of synthesize, in semitones from -20.0 to 20.0. When not"
                            + " set (or 0.0), the native pitch of the voice is used.")
    private Double pitch;

    @UriParam(defaultValue = "false",
              description = "Whether the message body is the request of the Google Cloud SDK: a SynthesizeSpeechRequest"
                            + " for synthesize (for example to send SSML in the SynthesisInput) or a ListVoicesRequest for"
                            + " listVoices. The languageCode, voiceName, audioEncoding, speakingRate and pitch options are"
                            + " not used then.")
    private boolean pojoRequest;

    @UriParam(label = "advanced",
              description = "The TextToSpeechClient to use, instead of a client that the endpoint creates from the"
                            + " serviceAccountKey option. Camel does not close this client when the endpoint stops.")
    @Metadata(autowired = true)
    private TextToSpeechClient client;

    public String getOperation() {
        return operation;
    }

    /**
     * The operation to perform: synthesize turns the text of the message body into audio, listVoices lists the voices
     * that the service supports. The CamelGoogleCloudTextToSpeechOperation header overrides it.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The service account key file (JSON) used to create the TextToSpeechClient. It is loaded as a resource with the
     * classpath:, file:, http: or https: prefix, or base64: followed by the Base64 encoded content of the file. A value
     * without a prefix is looked up on the classpath first, then in the file system. When not set, the Application
     * Default Credentials are used, for example from the GOOGLE_APPLICATION_CREDENTIALS environment variable. Not used
     * when the client option is set.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    public String getLanguageCode() {
        return languageCode;
    }

    /**
     * The BCP-47 language tag of the voice, such as en-US or fr-FR. For synthesize it is the language code of the
     * VoiceSelectionParams; the service may pick a voice of another region (or a close language) when it has no voice
     * for this one. For listVoices it returns only the voices that can speak this language, and only when the option is
     * set: the default en-US applies to synthesize, and without the option listVoices returns the voices of all
     * languages.
     */
    public void setLanguageCode(String languageCode) {
        this.languageCode = languageCode;
        this.languageCodeSet = true;
    }

    /**
     * Whether the language code was set, as opposed to holding the default value.
     */
    boolean isLanguageCodeSet() {
        return languageCodeSet;
    }

    public String getVoiceName() {
        return voiceName;
    }

    /**
     * The name of the voice for synthesize, such as en-US-Wavenet-D, as returned by listVoices. When not set, the
     * service chooses a voice for the language in the languageCode option.
     */
    public void setVoiceName(String voiceName) {
        this.voiceName = voiceName;
    }

    public String getAudioEncoding() {
        return audioEncoding;
    }

    /**
     * The encoding of the audio that synthesize returns, as the name of an AudioEncoding constant (case-sensitive):
     * MP3, OGG_OPUS, LINEAR16, MULAW or ALAW (these three with a WAV header), PCM (16-bit linear PCM without a header)
     * or M4A.
     */
    public void setAudioEncoding(String audioEncoding) {
        this.audioEncoding = audioEncoding;
    }

    public Double getSpeakingRate() {
        return speakingRate;
    }

    /**
     * The speaking rate of synthesize, from 0.25 to 2.0: 1.0 is the native speed of the voice, 2.0 twice as fast and
     * 0.5 half as fast. When not set (or 0.0), the native speed is used; other values outside the range fail the
     * request.
     */
    public void setSpeakingRate(Double speakingRate) {
        this.speakingRate = speakingRate;
    }

    public Double getPitch() {
        return pitch;
    }

    /**
     * The change of the speaking pitch of synthesize, in semitones from -20.0 to 20.0. When not set (or 0.0), the
     * native pitch of the voice is used.
     */
    public void setPitch(Double pitch) {
        this.pitch = pitch;
    }

    public TextToSpeechClient getClient() {
        return client;
    }

    /**
     * The TextToSpeechClient to use, instead of a client that the endpoint creates from the serviceAccountKey option.
     * Camel does not close this client when the endpoint stops.
     */
    public void setClient(TextToSpeechClient client) {
        this.client = client;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the message body is the request of the Google Cloud SDK: a SynthesizeSpeechRequest for synthesize (for
     * example to send SSML in the SynthesisInput) or a ListVoicesRequest for listVoices. The languageCode, voiceName,
     * audioEncoding, speakingRate and pitch options are not used then.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public GoogleCloudTextToSpeechConfiguration copy() {
        try {
            return (GoogleCloudTextToSpeechConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
