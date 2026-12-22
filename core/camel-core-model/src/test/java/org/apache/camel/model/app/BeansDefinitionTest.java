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
package org.apache.camel.model.app;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import jakarta.xml.bind.annotation.XmlElements;

import org.apache.camel.model.dataformat.DataFormatsDefinition;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeansDefinitionTest {

    /**
     * The data formats of {@code <camel><dataFormats>} and of the standalone {@code <dataFormats>} are the same choice
     * of elements, which camel-xml-io.xsd and the model writers are generated from (CAMEL-28797). A data format added
     * to one list only would be missing from the schema, or from what the writers can dump, for the other element.
     */
    @Test
    void dataFormatsAreTheSameChoiceAsTheStandaloneDataFormats() throws Exception {
        assertEquals(dataFormatElements(DataFormatsDefinition.class), dataFormatElements(BeansDefinition.class));
    }

    /**
     * The catalog model of {@code <camel>} names the option after its {@code <dataFormats>} wrapper, lists the data
     * formats it accepts, and keeps it optional as the wrapper is (CAMEL-28797). Tooling reads the catalog to tell what
     * a {@code <camel>} element may and must hold.
     */
    @Test
    void dataFormatsOptionOfTheCatalogModelIsOptionalWithTheDataFormatsAsChoices() throws Exception {
        JsonObject option = option("camel.json", "dataFormats");
        assertFalse(option.getBoolean("required"), "dataFormats is optional");
        List<String> oneOf = option.getCollection("oneOf").stream().map(String::valueOf).toList();
        assertTrue(oneOf.contains("json"), "oneOf holds the data formats: " + oneOf);
        assertFalse(oneOf.contains("dataFormat"), "oneOf holds no generic <dataFormat>: " + oneOf);
    }

    private static List<String> dataFormatElements(Class<?> type) throws Exception {
        XmlElements elements = type.getDeclaredField("dataFormats").getAnnotation(XmlElements.class);
        assertNotNull(elements, type.getSimpleName() + ".dataFormats has @XmlElements");
        return Arrays.stream(elements.value()).map(e -> e.name() + "=" + e.type().getName()).toList();
    }

    @SuppressWarnings("unchecked")
    private static JsonObject option(String model, String name) throws Exception {
        String resource = "/META-INF/org/apache/camel/model/app/" + model;
        try (InputStream is = BeansDefinitionTest.class.getResourceAsStream(resource)) {
            assertNotNull(is, resource + " on the classpath");
            JsonObject json = (JsonObject) Jsoner.deserialize(new String(is.readAllBytes(), StandardCharsets.UTF_8));
            Map<String, Object> option = (Map<String, Object>) json.getMap("properties").get(name);
            assertNotNull(option, model + " has the option " + name);
            return new JsonObject(option);
        }
    }
}
