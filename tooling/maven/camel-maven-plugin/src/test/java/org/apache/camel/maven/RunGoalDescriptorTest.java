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
package org.apache.camel.maven;

import java.io.InputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the plugin descriptor that Maven reads: the run goals compile the project first, and their parameters can be
 * configured with the documented names.
 */
class RunGoalDescriptorTest {

    private static Document descriptor;

    @BeforeAll
    static void loadDescriptor() throws Exception {
        try (InputStream is = RunGoalDescriptorTest.class.getResourceAsStream("/META-INF/maven/plugin.xml")) {
            assertThat(is).as("plugin descriptor").isNotNull();
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            descriptor = factory.newDocumentBuilder().parse(is);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "run", "dev", "debug" })
    void goalCompilesTheProjectFirst(String goal) {
        // as spring-boot:run, but only up to process-classes (configurers are generated there), so no tests run
        assertThat(text(mojo(goal), "executePhase")).isEqualTo("process-classes");
    }

    @ParameterizedTest
    @ValueSource(strings = { "run", "dev", "debug" })
    void goalParameters(String goal) {
        Element mojo = mojo(goal);
        assertThat(configuration(mojo, "durationMaxMessages")).contains("${camel.durationMaxMessages}");
        assertThat(configuration(mojo, "stopUnresponsiveDaemonThreads")).contains("default-value=\"false\"");
        assertThat(parameterNames(mojo)).contains("systemProperties");
    }

    private static Element mojo(String goal) {
        NodeList mojos = descriptor.getElementsByTagName("mojo");
        for (int i = 0; i < mojos.getLength(); i++) {
            Element mojo = (Element) mojos.item(i);
            if (goal.equals(text(mojo, "goal"))) {
                return mojo;
            }
        }
        throw new AssertionError("No goal " + goal + " in the plugin descriptor");
    }

    private static String text(Element parent, String tag) {
        NodeList list = parent.getElementsByTagName(tag);
        return list.getLength() > 0 ? list.item(0).getTextContent() : null;
    }

    private static String configuration(Element mojo, String name) {
        NodeList list = mojo.getElementsByTagName("configuration");
        if (list.getLength() == 0) {
            return "";
        }
        NodeList entries = ((Element) list.item(0)).getElementsByTagName(name);
        if (entries.getLength() == 0) {
            return "";
        }
        Element entry = (Element) entries.item(0);
        String defaultValue = entry.getAttribute("default-value");
        return entry.getTextContent() + (defaultValue.isEmpty() ? "" : " default-value=\"" + defaultValue + "\"");
    }

    private static String parameterNames(Element mojo) {
        StringBuilder sb = new StringBuilder();
        NodeList parameters = mojo.getElementsByTagName("parameter");
        for (int i = 0; i < parameters.getLength(); i++) {
            sb.append(text((Element) parameters.item(i), "name")).append(',');
        }
        return sb.toString();
    }
}
