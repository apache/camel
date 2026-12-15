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

import com.ibm.cloud.sdk.core.security.IamAuthenticator;
import com.ibm.watson.text_to_speech.v1.TextToSpeech;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Synthesize speech from text with IBM Watson Text to Speech, and list or get its voices, custom models and the
 * pronunciation of words.
 */
@UriEndpoint(firstVersion = "4.17.0", scheme = "ibm-watson-text-to-speech", title = "IBM Watson Text to Speech",
             syntax = "ibm-watson-text-to-speech:label", producerOnly = true, category = { Category.AI, Category.CLOUD },
             headersClass = WatsonTextToSpeechConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The text to synthesize, or the voice name, custom model ID or word for getVoice,"
                                                + " getCustomModel and getPronunciation, read as text unless the"
                                                + " CamelIBMWatsonTTSText, CamelIBMWatsonTTSVoiceName, CamelIBMWatsonTTSModelId or"
                                                + " CamelIBMWatsonTTSWord header gives it. No body fails, and a Map or a POJO is"
                                                + " sent as its toString(). listVoices and listCustomModels do not read the body"),
           producerOut = @BodyType(value = Carrier.STREAM, javaType = "java.io.InputStream",
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "listVoices", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "getVoice", carriers = Carrier.POJO,
                                                          javaType = "com.ibm.watson.text_to_speech.v1.model.Voice"),
                                           @BodyType.When(option = "operation", value = "listCustomModels",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "getCustomModel",
                                                          carriers = Carrier.POJO,
                                                          javaType = "com.ibm.watson.text_to_speech.v1.model.CustomModel"),
                                           @BodyType.When(option = "operation", value = "getPronunciation",
                                                          carriers = Carrier.POJO,
                                                          javaType = "com.ibm.watson.text_to_speech.v1.model.Pronunciation") },
                                   description = "synthesize gives the audio in the format of accept (audio/wav by default) as the"
                                                 + " InputStream of the HTTP response, which can be read once: write it to a file"
                                                 + " or convert it to bytes. listVoices gives a List of Voice and"
                                                 + " listCustomModels a List of CustomModel of the IBM Watson SDK"))
public class WatsonTextToSpeechEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    @UriPath(description = "A logical name for the endpoint, for example to tell endpoints apart. The component does not"
                           + " use it.")
    @Metadata(required = true)
    private String label;

    @UriParam
    private WatsonTextToSpeechConfiguration configuration;

    private TextToSpeech ttsClient;

    public WatsonTextToSpeechEndpoint(
                                      String uri, WatsonTextToSpeechComponent component,
                                      WatsonTextToSpeechConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new WatsonTextToSpeechProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer not supported for IBM Watson Text to Speech");
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (configuration.getApiKey() == null) {
            throw new IllegalArgumentException("API key is required");
        }

        ttsClient = createTtsClient();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ttsClient = null;
    }

    public String getLabel() {
        return label;
    }

    /**
     * A logical name for the endpoint, for example to tell endpoints apart. The component does not use it.
     */
    public void setLabel(String label) {
        this.label = label;
    }

    public WatsonTextToSpeechConfiguration getConfiguration() {
        return configuration;
    }

    public TextToSpeech getTtsClient() {
        return ttsClient;
    }

    @Override
    public String getServiceUrl() {
        return configuration.getServiceUrl();
    }

    @Override
    public String getServiceProtocol() {
        return "https";
    }

    private TextToSpeech createTtsClient() {
        IamAuthenticator authenticator = (new IamAuthenticator.Builder()).apikey(configuration.getApiKey()).build();
        TextToSpeech service = new TextToSpeech(authenticator);

        if (configuration.getServiceUrl() != null) {
            service.setServiceUrl(configuration.getServiceUrl());
        }

        return service;
    }
}
