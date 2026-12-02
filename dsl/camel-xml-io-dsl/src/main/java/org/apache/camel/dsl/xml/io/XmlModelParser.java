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

import java.io.IOException;

import org.apache.camel.model.app.BeansDefinition;
import org.apache.camel.spi.Resource;
import org.apache.camel.xml.in.ModelParser;
import org.apache.camel.xml.io.XmlPullParserException;

/**
 * XML {@link ModelParser} that supports loading standard Camel XML DSL (xml-io).
 * <p>
 * Legacy Spring XML {@code <beans>} and OSGi {@code <blueprint>} files are not supported, and fail with a message that
 * explains how to migrate.
 */
public class XmlModelParser extends ModelParser {

    static final String SPRING_BEANS_NS = "http://www.springframework.org/schema/beans";
    static final String BLUEPRINT_BEANS_NS = "http://www.osgi.org/xmlns/blueprint/v1.0.0";
    static final String CAMEL_BLUEPRINT_NS = "http://camel.apache.org/schema/blueprint";

    static final String LEGACY_XML_MESSAGE
            = "Legacy Spring XML <beans> and OSGi <blueprint> XML is not supported by the XML DSL (camel-xml-io-dsl)."
              + " Migrate to the Camel XML DSL (use <bean> elements inside <camel>), or use camel-spring-xml to run"
              + " Spring XML files with Spring.";

    private static final String SPRING_NS = "http://camel.apache.org/schema/spring";

    public XmlModelParser(Resource input, String namespace) throws IOException, XmlPullParserException {
        super(input, namespace);
        // <routes> and other elements of the classic Camel Spring XML namespace
        addSecondaryNamespace(SPRING_NS);
    }

    /**
     * Whether the namespace is the namespace of legacy Spring XML {@code <beans>} or OSGi {@code <blueprint>} files
     * (including the Camel namespace of OSGi Blueprint).
     */
    static boolean isLegacyBeansNamespace(String namespace) {
        return SPRING_BEANS_NS.equals(namespace) || BLUEPRINT_BEANS_NS.equals(namespace)
                || CAMEL_BLUEPRINT_NS.equals(namespace);
    }

    @Override
    protected <T extends BeansDefinition> ElementHandler<T> beansDefinitionElementHandler() {
        ElementHandler<T> handler = super.beansDefinitionElementHandler();
        return (def, key) -> {
            // the elements of <camel> are matched by name in any namespace, so reject the legacy elements first
            // (such as a Spring <bean>) instead of reading them as Camel elements
            checkNotLegacyElement(parser.getNamespace(), key);
            return handler.accept(def, key);
        };
    }

    @Override
    protected boolean handleUnexpectedElement(String namespace, String name) throws XmlPullParserException {
        checkNotLegacyElement(namespace, name);
        // support loading embedded <dataFormats> in <camel> XML files
        if ("dataFormats".equals(name) && isCamelRoot("dataFormats")) {
            return true;
        }
        return super.handleUnexpectedElement(namespace, name);
    }

    private void checkNotLegacyElement(String namespace, String name) throws XmlPullParserException {
        if (isLegacyBeansNamespace(namespace)) {
            throw new XmlPullParserException(
                    "Unsupported element <" + name + "> in namespace " + namespace + ". " + LEGACY_XML_MESSAGE, parser,
                    null);
        }
        if ("camelContext".equals(name)) {
            throw new XmlPullParserException(
                    "Unsupported element <camelContext> of legacy Spring XML or OSGi Blueprint XML."
                                             + " Put the routes, rests, data formats and other elements directly inside <camel>.",
                    parser, null);
        }
    }

    private boolean isCamelRoot(String name) {
        String[] stack = parser.getNames();
        for (int i = 0; i < stack.length - 1; i++) {
            String cur = stack[i];
            String next = stack[i + 1];
            if ("camel".equals(cur) && name.equals(next)) {
                return true;
            }
        }
        return false;
    }

}
