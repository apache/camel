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
package org.apache.camel.component.huggingface;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The defaults and header types in the component metadata (catalog and docs) must match the code.
 */
class HuggingFaceMetadataTest {

    private JsonObject json;

    @BeforeEach
    void loadMetadata() throws Exception {
        try (InputStream is = HuggingFaceMetadataTest.class
                .getResourceAsStream("/META-INF/org/apache/camel/component/huggingface/huggingface.json")) {
            assertNotNull(is, "the generated component metadata must be on the classpath");
            try (Reader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                json = (JsonObject) Jsoner.deserialize(reader);
            }
        }
    }

    private String defaultValue(String option) {
        JsonObject properties = (JsonObject) json.get("properties");
        JsonObject property = (JsonObject) properties.get(option);
        assertNotNull(property, "option " + option);
        Object value = property.get("defaultValue");
        return value != null ? value.toString() : null;
    }

    @Test
    void optionDefaultsMatchTheConfiguration() {
        HuggingFaceConfiguration config = new HuggingFaceConfiguration();
        assertEquals(config.getRevision(), defaultValue("revision"));
        assertEquals(config.getDevice(), defaultValue("device"));
        assertEquals(String.valueOf(config.getMaxTokens()), defaultValue("maxTokens"));
        assertEquals(config.getTemperature(), Float.parseFloat(defaultValue("temperature")));
        assertEquals(String.valueOf(config.getMinLength()), defaultValue("minLength"));
        assertEquals(String.valueOf(config.getModelLoadingTimeout()), defaultValue("modelLoadingTimeout"));
        assertEquals(String.valueOf(config.getPredictTimeout()), defaultValue("predictTimeout"));
    }

    @Test
    void outputHeaderIsAProducerHeaderOfAnyType() {
        JsonObject headers = (JsonObject) json.get("headers");
        JsonObject output = (JsonObject) headers.get(HuggingFaceConstants.OUTPUT);
        assertNotNull(output);
        // byte[] for text-to-image and a DJL Audio for text-to-speech, so not only String
        assertEquals("Object", output.getString("javaType"));
        assertEquals("producer", output.getString("label"));
    }
}
