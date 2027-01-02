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
package org.apache.camel.semantic;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResourceHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The XML parser can be another one than that of the JDK, such as Apache Xerces, which the Camel CLI has. */
class SemanticXmlParserTest {
    private static final String FACTORY = "javax.xml.parsers.DocumentBuilderFactory";

    private static final String DECLARATION = """
            <semantic>
              <evaluation expert="fixture" name="urgent" type="boolean"><instructions>Urgent?</instructions></evaluation>
            </semantic>
            """;

    private final String previous = System.getProperty(FACTORY);

    @AfterEach
    void restore() {
        if (previous == null) {
            System.clearProperty(FACTORY);
        } else {
            System.setProperty(FACTORY, previous);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void loadsWithAnyParser(boolean other) throws Exception {
        useParser(other);
        try (var context = new DefaultCamelContext()) {
            context.getRegistry().bind("fixture", new SemanticLanguageTest.CountingAdapter());
            PluginHelper.getRoutesLoader(context).loadRoutes(ResourceHelper.fromString("evaluations.xml", DECLARATION));
            context.start();
            assertThat(SemanticEvaluations.get(context).get("urgent").getParameters().get("instructions"))
                    .isEqualTo("Urgent?");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void refusesDoctypeWithAnyParser(boolean other) throws Exception {
        useParser(other);
        String xml = "<!DOCTYPE semantic [<!ENTITY q \"Urgent?\">]>\n" + DECLARATION.replace("Urgent?", "&q;");
        try (var context = new DefaultCamelContext()) {
            context.getRegistry().bind("fixture", new SemanticLanguageTest.CountingAdapter());
            SemanticXmlRoutesBuilderLoader loader = new SemanticXmlRoutesBuilderLoader();
            loader.setCamelContext(context);
            assertThatThrownBy(() -> loader.loadRoutesBuilder(ResourceHelper.fromString("evaluations.xml", xml)))
                    .hasMessageContaining("DOCTYPE");
        }
    }

    private static void useParser(boolean other) {
        if (other) {
            System.setProperty(FACTORY, OtherFactory.class.getName());
        }
    }

    /** As Apache Xerces: it knows the features, but not the attributes that came with JAXP 1.5. */
    public static class OtherFactory extends DocumentBuilderFactory {
        private final DocumentBuilderFactory delegate = DocumentBuilderFactory.newDefaultInstance();

        @Override
        public DocumentBuilder newDocumentBuilder() throws ParserConfigurationException {
            delegate.setNamespaceAware(isNamespaceAware());
            return delegate.newDocumentBuilder();
        }

        @Override
        public void setAttribute(String name, Object value) {
            if (XMLConstants.ACCESS_EXTERNAL_DTD.equals(name) || XMLConstants.ACCESS_EXTERNAL_SCHEMA.equals(name)) {
                throw new IllegalArgumentException("Property '" + name + "' is not recognized.");
            }
            delegate.setAttribute(name, value);
        }

        @Override
        public Object getAttribute(String name) {
            return delegate.getAttribute(name);
        }

        @Override
        public void setFeature(String name, boolean value) throws ParserConfigurationException {
            delegate.setFeature(name, value);
        }

        @Override
        public boolean getFeature(String name) throws ParserConfigurationException {
            return delegate.getFeature(name);
        }
    }
}
