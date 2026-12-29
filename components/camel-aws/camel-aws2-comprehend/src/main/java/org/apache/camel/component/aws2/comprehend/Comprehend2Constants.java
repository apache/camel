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
package org.apache.camel.component.aws2.comprehend;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS2 Comprehend module
 */
public interface Comprehend2Constants {
    /**
     * The operation that the producer performs, which replaces the operation option. The value is the name of the
     * operation, such as detectSentiment.
     */
    @Metadata(description = "The operation that the producer performs, which replaces the operation option. The value"
                            + " is the name of the operation, such as detectSentiment.",
              javaType = "org.apache.camel.component.aws2.comprehend.Comprehend2Operations")
    String OPERATION = "CamelAwsComprehendOperation";
    /**
     * The language code of the text, such as en, which replaces the languageCode option. detectDominantLanguage and
     * classifyDocument do not use it, and it is not used when pojoRequest is true.
     */
    @Metadata(description = "The language code of the text, such as en, which replaces the languageCode option."
                            + " detectDominantLanguage and classifyDocument do not use it, and it is not used when pojoRequest is true.",
              javaType = "String")
    String LANGUAGE_CODE = "CamelAwsComprehendLanguageCode";
    /**
     * The ARN of the Amazon Comprehend endpoint that classifies the text, which replaces the endpointArn option. Only
     * classifyDocument uses it, and it is not used when pojoRequest is true.
     */
    @Metadata(description = "The ARN of the Amazon Comprehend endpoint that classifies the text, which replaces the"
                            + " endpointArn option. Only classifyDocument uses it, and it is not used when pojoRequest is true.",
              javaType = "String")
    String ENDPOINT_ARN = "CamelAwsComprehendEndpointArn";
    /**
     * The RFC 5646 language code, such as en, of the first language in the response of detectDominantLanguage. The
     * header is not set when no language is detected.
     */
    @Metadata(description = "The RFC 5646 language code, such as en, of the first language in the response of"
                            + " detectDominantLanguage. The header is not set when no language is detected.",
              javaType = "String")
    String DETECTED_LANGUAGE = "CamelAwsComprehendDetectedLanguage";
    /**
     * The confidence score, from 0 to 1, of the language in the CamelAwsComprehendDetectedLanguage header.
     */
    @Metadata(description = "The confidence score, from 0 to 1, of the language in the CamelAwsComprehendDetectedLanguage"
                            + " header.",
              javaType = "Float")
    String DETECTED_LANGUAGE_SCORE = "CamelAwsComprehendDetectedLanguageScore";
    /**
     * The sentiment that detectSentiment found in the text: POSITIVE, NEGATIVE, NEUTRAL or MIXED.
     */
    @Metadata(description = "The sentiment that detectSentiment found in the text: POSITIVE, NEGATIVE, NEUTRAL or MIXED.",
              javaType = "String")
    String DETECTED_SENTIMENT = "CamelAwsComprehendDetectedSentiment";
    /**
     * The confidence scores of detectSentiment for each sentiment: positive, negative, neutral and mixed.
     */
    @Metadata(description = "The confidence scores of detectSentiment for each sentiment: positive, negative, neutral and"
                            + " mixed.",
              javaType = "software.amazon.awssdk.services.comprehend.model.SentimentScore")
    String DETECTED_SENTIMENT_SCORE = "CamelAwsComprehendDetectedSentimentScore";
}
