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
package org.apache.camel.converter.jaxp;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.xml.parsers.SAXParserFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The operator can relax the SAX parser of {@link XmlConverter} with system properties, as for the DOM parser, without
 * changing the routes.
 */
@Isolated("Writes system properties: as a lock writer among the concurrent tests, it would hold back every test reading them until the longest one ends")
class SaxParserFactoryFeatureTest {

    private static final String DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";
    private static final String SAX_PROPERTY = XmlConverter.SAX_PARSER_FACTORY_FEATURE + ":" + DISALLOW_DOCTYPE;
    private static final String DOM_PROPERTY = XmlConverter.DOCUMENT_BUILDER_FACTORY_FEATURE + ":" + DISALLOW_DOCTYPE;
    private static final String UNKNOWN_PROPERTY = XmlConverter.SAX_PARSER_FACTORY_FEATURE + ":http://acme.com/unknown";

    @AfterEach
    void clearProperties() {
        System.clearProperty(SAX_PROPERTY);
        System.clearProperty(DOM_PROPERTY);
        System.clearProperty(UNKNOWN_PROPERTY);
    }

    @Test
    void doctypeIsAcceptedButExternalEntitiesAreStillNotRead(@TempDir Path dir) throws Exception {
        Path secret = Files.writeString(dir.resolve("secret.txt"), "TOP-SECRET-CONTENT");
        System.setProperty(SAX_PROPERTY, "false");

        XmlConverter converter = new XmlConverter();
        String xml = "<!DOCTYPE foo [<!ENTITY ok \"internal\"><!ENTITY ext SYSTEM \"" + secret.toUri()
                     + "\">]><foo>&ok;&ext;</foo>";
        String answer = converter.toString(
                converter.toSAXSource(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), null), null);

        assertThat(answer).isEqualTo("<foo>internal</foo>");
    }

    @Test
    void domPropertyDoesNotRelaxTheSaxParser() throws Exception {
        System.setProperty(DOM_PROPERTY, "false");

        XmlConverter converter = new XmlConverter();
        assertThat(converter.createDocumentBuilderFactory().getFeature(DISALLOW_DOCTYPE)).isFalse();
        assertThat(converter.createSAXParserFactory().getFeature(DISALLOW_DOCTYPE)).isTrue();
    }

    @Test
    void unknownFeatureIsSkipped() throws Exception {
        System.setProperty(UNKNOWN_PROPERTY, "true");

        SAXParserFactory factory = new XmlConverter().createSAXParserFactory();
        assertThat(factory.getFeature(DISALLOW_DOCTYPE)).isTrue();
        assertThat(factory.newSAXParser()).isNotNull();
    }
}
