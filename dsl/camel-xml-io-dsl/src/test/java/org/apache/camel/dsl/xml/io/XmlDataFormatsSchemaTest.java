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
package org.apache.camel.dsl.xml.io;

import java.io.StringReader;
import java.io.StringWriter;
import java.net.URL;

import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;

import org.apache.camel.model.app.BeansDefinition;
import org.apache.camel.model.dataformat.Base64DataFormat;
import org.apache.camel.model.dataformat.JsonDataFormat;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.xml.out.ModelWriter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * The data formats in {@code <camel><dataFormats>} are declared in camel-xml-io.xsd by their own element names, as the
 * loader reads them, so the {@code <dataFormats>} of a {@code <camel>} file is valid against the schema and IDEs can
 * complete it (CAMEL-28797).
 */
class XmlDataFormatsSchemaTest {

    private static final String NAMESPACE = "http://camel.apache.org/schema/xml-io";

    private static final String CAMEL_WITH_DATA_FORMATS = """
            <camel xmlns="http://camel.apache.org/schema/xml-io">
                <dataFormats>
                    <json id="orderJson" library="Jackson" prettyPrint="true"/>
                    <base64 id="myBase64" lineLength="60" urlSafe="true"/>
                </dataFormats>
            </camel>
            """;

    private static Schema schema;

    @BeforeAll
    static void loadSchema() throws Exception {
        URL xsd = XmlDataFormatsSchemaTest.class.getResource("/camel-xml-io.xsd");
        assertThat(xsd).as("camel-xml-io.xsd on the classpath").isNotNull();
        schema = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI).newSchema(xsd);
    }

    @Test
    void dataFormatsOfCamelAreValidAgainstTheSchema() {
        assertThatCode(() -> validate(CAMEL_WITH_DATA_FORMATS)).doesNotThrowAnyException();
    }

    @Test
    void dataFormatsOfCamelAreLoadedAndWrittenBackValid() throws Exception {
        BeansDefinition camel = new XmlModelParser(
                ResourceHelper.fromString("camel.xml", CAMEL_WITH_DATA_FORMATS), NAMESPACE)
                .parseBeansDefinition().orElseThrow();

        assertThat(camel.getDataFormats()).hasSize(2);
        assertThat(camel.getDataFormats().get(0)).isInstanceOfSatisfying(JsonDataFormat.class, json -> {
            assertThat(json.getId()).isEqualTo("orderJson");
            assertThat(json.getPrettyPrint()).isEqualTo("true");
        });
        assertThat(camel.getDataFormats().get(1)).isInstanceOfSatisfying(Base64DataFormat.class, base64 -> {
            assertThat(base64.getId()).isEqualTo("myBase64");
            assertThat(base64.getLineLength()).isEqualTo("60");
            assertThat(base64.getUrlSafe()).isEqualTo("true");
        });

        // what the model writer dumps is valid against the same schema, and keeps the kind of each data format
        StringWriter sw = new StringWriter();
        new ModelWriter(sw, NAMESPACE).writeBeansDefinition(camel);
        String written = sw.toString();
        assertThatCode(() -> validate(written)).as(written).doesNotThrowAnyException();
        assertThat(written).contains("<json id=\"orderJson\"", "<base64 id=\"myBase64\"").doesNotContain("<dataFormat ");
    }

    private static void validate(String xml) throws Exception {
        schema.newValidator().validate(new StreamSource(new StringReader(xml)));
    }
}
