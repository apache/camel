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

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel IBM Watson Text to Speech module
 */
public interface WatsonTextToSpeechConstants {

    /**
     * The operation that the producer performs. It replaces the operation option.
     */
    @Metadata(description = "The operation that the producer performs. It replaces the operation option.",
              javaType = "org.apache.camel.component.ibm.watson.tts.WatsonTextToSpeechOperations")
    String OPERATION = "CamelIBMWatsonTTSOperation";

    // Synthesis headers
    /**
     * The text that synthesize converts to speech, as plain text or SSML, at most 5 KB including the SSML tags. If not
     * set, the producer reads it from the message body.
     */
    @Metadata(description = "The text that synthesize converts to speech, as plain text or SSML, at most 5 KB including the"
                            + " SSML tags. If not set, the producer reads it from the message body.",
              javaType = "String")
    String TEXT = "CamelIBMWatsonTTSText";
    /**
     * The voice for synthesize and getPronunciation. It replaces the voice option. synthesize sets it on the result to
     * the voice it used.
     */
    @Metadata(description = "The voice for synthesize and getPronunciation. It replaces the voice option. synthesize sets"
                            + " it on the result to the voice it used.",
              javaType = "String")
    String VOICE = "CamelIBMWatsonTTSVoice";
    /**
     * The audio format (MIME type) that synthesize returns. It replaces the accept option. synthesize sets it on the
     * result to the format it requested.
     */
    @Metadata(description = "The audio format (MIME type) that synthesize returns. It replaces the accept option. synthesize"
                            + " sets it on the result to the format it requested.",
              javaType = "String")
    String ACCEPT = "CamelIBMWatsonTTSAccept";
    /**
     * The customization ID (a GUID) of the custom model that synthesize uses. It replaces the customizationId option.
     */
    @Metadata(description = "The customization ID (a GUID) of the custom model that synthesize uses. It replaces the"
                            + " customizationId option.",
              javaType = "String")
    String CUSTOMIZATION_ID = "CamelIBMWatsonTTSCustomizationId";

    // Pronunciation headers
    /**
     * The word whose pronunciation getPronunciation returns. If not set, the producer reads it from the message body.
     */
    @Metadata(description = "The word whose pronunciation getPronunciation returns. If not set, the producer reads it from"
                            + " the message body.",
              javaType = "String")
    String WORD = "CamelIBMWatsonTTSWord";
    /**
     * The phoneme format of the pronunciation that getPronunciation returns: ipa (International Phonetic Alphabet) or
     * ibm (IBM Symbolic Phonetic Representation). If not set, the service uses its default format.
     */
    @Metadata(description = "The phoneme format of the pronunciation that getPronunciation returns: ipa (International"
                            + " Phonetic Alphabet) or ibm (IBM Symbolic Phonetic Representation). If not set, the service"
                            + " uses its default format.",
              javaType = "String")
    String FORMAT = "CamelIBMWatsonTTSFormat";

    // Custom model headers
    /**
     * The language for listCustomModels, for example en-US, to list only the custom models of that language. If not
     * set, all custom models of the service instance are listed.
     */
    @Metadata(description = "The language for listCustomModels, for example en-US, to list only the custom models of that"
                            + " language. If not set, all custom models of the service instance are listed.",
              javaType = "String")
    String LANGUAGE = "CamelIBMWatsonTTSLanguage";
    /**
     * The customization ID (a GUID) of the custom model that getCustomModel returns. If not set, the producer reads it
     * from the message body.
     */
    @Metadata(description = "The customization ID (a GUID) of the custom model that getCustomModel returns. If not set, the"
                            + " producer reads it from the message body.",
              javaType = "String")
    String MODEL_ID = "CamelIBMWatsonTTSModelId";

    // Voice info headers
    /**
     * The name of the voice that getVoice returns, for example en-US_AllisonV3Voice. If not set, the producer reads it
     * from the message body.
     */
    @Metadata(description = "The name of the voice that getVoice returns, for example en-US_AllisonV3Voice. If not set, the"
                            + " producer reads it from the message body.",
              javaType = "String")
    String VOICE_NAME = "CamelIBMWatsonTTSVoiceName";
}
