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
package org.apache.camel.component.springai.image;

import org.apache.camel.spi.Metadata;

public final class SpringAiImageHeaders {

    @Metadata(description = "The number of images to generate. Overrides the n option; an ImagePrompt body that sets"
                            + " n wins over both.",
              javaType = "Integer")
    public static final String N = "CamelSpringAiImageN";

    @Metadata(description = "The width of the image in pixels. Overrides the width option; an ImagePrompt body that"
                            + " sets the width wins over both.",
              javaType = "Integer")
    public static final String WIDTH = "CamelSpringAiImageWidth";

    @Metadata(description = "The height of the image in pixels. Overrides the height option; an ImagePrompt body"
                            + " that sets the height wins over both.",
              javaType = "Integer")
    public static final String HEIGHT = "CamelSpringAiImageHeight";

    @Metadata(description = "The name of the model of the provider that generates the images. Overrides the model"
                            + " option; an ImagePrompt body that sets the model wins over both.",
              javaType = "String")
    public static final String MODEL = "CamelSpringAiImageModel";

    @Metadata(description = "The format of the generated image: url or b64_json. Overrides the responseFormat"
                            + " option; an ImagePrompt body that sets the response format wins over both.",
              javaType = "String")
    public static final String RESPONSE_FORMAT = "CamelSpringAiImageResponseFormat";

    @Metadata(description = "The style of the generated image, such as vivid or natural. Overrides the style option;"
                            + " an ImagePrompt body that sets the style wins over both.",
              javaType = "String")
    public static final String STYLE = "CamelSpringAiImageStyle";

    @Metadata(description = "The ImageResponseMetadata of the response, such as the creation time and, when the"
                            + " provider reports it, the usage.",
              javaType = "org.springframework.ai.image.ImageResponseMetadata")
    public static final String RESPONSE_METADATA = "CamelSpringAiImageResponseMetadata";

    @Metadata(description = "The ImageGeneration when the model returns one image: the Image and its"
                            + " ImageGenerationMetadata (such as the revised prompt of OpenAI).",
              javaType = "org.springframework.ai.image.ImageGeneration")
    public static final String IMAGE_GENERATION = "CamelSpringAiImageGeneration";

    @Metadata(description = "The list of ImageGeneration when the model returns more than one image, in the order of"
                            + " the Image list in the message body.",
              javaType = "java.util.List<org.springframework.ai.image.ImageGeneration>")
    public static final String IMAGE_GENERATIONS = "CamelSpringAiImageGenerations";

    private SpringAiImageHeaders() {
    }
}
