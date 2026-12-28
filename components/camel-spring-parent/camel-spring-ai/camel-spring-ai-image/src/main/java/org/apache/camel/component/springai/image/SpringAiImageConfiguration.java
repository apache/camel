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

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.springframework.ai.image.ImageModel;

@Configurer
@UriParams
public class SpringAiImageConfiguration implements Cloneable {

    @Metadata(required = true, autowired = true)
    @UriParam(description = "The Spring AI ImageModel that generates the images, such as OpenAiImageModel. When not"
                            + " set, the single ImageModel in the registry is used.")
    private ImageModel imageModel;

    @UriParam(description = "The number of images to generate. When the model returns more than one image, the"
                            + " message body is a List of Image. When not set, the ImageModel uses its default.")
    private Integer n;

    @UriParam(description = "The width of the image in pixels. The accepted sizes depend on the provider and the"
                            + " model. OpenAI uses the width only together with the height, as the size WIDTHxHEIGHT"
                            + " (such as 1024x1024).")
    private Integer width;

    @UriParam(description = "The height of the image in pixels. The accepted sizes depend on the provider and the"
                            + " model. OpenAI uses the height only together with the width, as the size WIDTHxHEIGHT"
                            + " (such as 1024x1024).")
    private Integer height;

    @UriParam(description = "The name of the model of the provider that generates the images, such as"
                            + " gpt-image-2.6-flare for OpenAI. When not set, the model of the default options of the"
                            + " ImageModel is used.")
    private String model;

    @UriParam(description = "The format of the generated image: url (the Image has a URL to download the image"
                            + " from) or b64_json (the Image has the base64-encoded image data, which converts to"
                            + " byte[]). When not set, the provider default applies. Support depends on the provider"
                            + " and the model.")
    private String responseFormat;

    @UriParam(description = "The style of the generated image, such as vivid or natural. The accepted values depend"
                            + " on the provider and the model. The OpenAI GPT image models do not support it.")
    private String style;

    public ImageModel getImageModel() {
        return imageModel;
    }

    /**
     * The Spring AI ImageModel that generates the images, such as OpenAiImageModel. When not set, the single ImageModel
     * in the registry is used.
     */
    public void setImageModel(ImageModel imageModel) {
        this.imageModel = imageModel;
    }

    public Integer getN() {
        return n;
    }

    /**
     * The number of images to generate. When the model returns more than one image, the message body is a List of
     * Image. When not set, the ImageModel uses its default.
     */
    public void setN(Integer n) {
        this.n = n;
    }

    public Integer getWidth() {
        return width;
    }

    /**
     * The width of the image in pixels. The accepted sizes depend on the provider and the model. OpenAI uses the width
     * only together with the height, as the size WIDTHxHEIGHT (such as 1024x1024).
     */
    public void setWidth(Integer width) {
        this.width = width;
    }

    public Integer getHeight() {
        return height;
    }

    /**
     * The height of the image in pixels. The accepted sizes depend on the provider and the model. OpenAI uses the
     * height only together with the width, as the size WIDTHxHEIGHT (such as 1024x1024).
     */
    public void setHeight(Integer height) {
        this.height = height;
    }

    public String getModel() {
        return model;
    }

    /**
     * The name of the model of the provider that generates the images, such as gpt-image-2.6-flare for OpenAI. When not
     * set, the model of the default options of the ImageModel is used.
     */
    public void setModel(String model) {
        this.model = model;
    }

    public String getResponseFormat() {
        return responseFormat;
    }

    /**
     * The format of the generated image: url (the Image has a URL to download the image from) or b64_json (the Image
     * has the base64-encoded image data, which converts to byte[]). When not set, the provider default applies. Support
     * depends on the provider and the model.
     */
    public void setResponseFormat(String responseFormat) {
        this.responseFormat = responseFormat;
    }

    public String getStyle() {
        return style;
    }

    /**
     * The style of the generated image, such as vivid or natural. The accepted values depend on the provider and the
     * model. The OpenAI GPT image models do not support it.
     */
    public void setStyle(String style) {
        this.style = style;
    }

    public SpringAiImageConfiguration copy() {
        try {
            return (SpringAiImageConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
