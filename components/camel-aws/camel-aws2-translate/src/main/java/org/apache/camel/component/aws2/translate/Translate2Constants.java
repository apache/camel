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
package org.apache.camel.component.aws2.translate;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS2 Translate module
 */
public interface Translate2Constants {
    /**
     * The language code of the text to translate, such as en or zh-TW, or auto to let Amazon Translate detect the
     * language. It is used only when the sourceLanguage option is not set, and not when autodetectSourceLanguage or
     * pojoRequest is true.
     */
    @Metadata(description = "The language code of the text to translate, such as en or zh-TW, or auto to let Amazon"
                            + " Translate detect the language. It is used only when the sourceLanguage option is not set,"
                            + " and not when autodetectSourceLanguage or pojoRequest is true.",
              javaType = "String")
    String SOURCE_LANGUAGE = "CamelAwsTranslateSourceLanguage";
    /**
     * The language code of the language to translate the text into, such as de or zh-TW. It is used only when the
     * targetLanguage option is not set, and not when pojoRequest is true.
     */
    @Metadata(description = "The language code of the language to translate the text into, such as de or zh-TW. It is"
                            + " used only when the targetLanguage option is not set, and not when pojoRequest is true.",
              javaType = "String")
    String TARGET_LANGUAGE = "CamelAwsTranslateTargetLanguage";
    /**
     * The names of the custom terminologies that Amazon Translate applies to the translation, as a Collection of
     * String, a String array, or a String with one name or names separated by commas. Amazon Translate accepts one
     * custom terminology per request. It is not used when pojoRequest is true.
     */
    @Metadata(description = "The names of the custom terminologies that Amazon Translate applies to the translation, as"
                            + " a Collection of String, a String array, or a String with one name or names separated by"
                            + " commas. Amazon Translate accepts one custom terminology per request. It is not used"
                            + " when pojoRequest is true.",
              javaType = "Collection<String>")
    String TERMINOLOGY_NAMES = "CamelAwsTranslateTerminologyNames";
    /**
     * The operation that the producer performs, which replaces the operation option. The only value is translateText.
     */
    @Metadata(description = "The operation that the producer performs, which replaces the operation option. The only"
                            + " value is translateText.",
              javaType = "org.apache.camel.component.aws2.translate.Translate2Operations")
    String OPERATION = "CamelAwsTranslateOperation";
}
