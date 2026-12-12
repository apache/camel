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
package org.apache.camel.support.processor.validation;

import javax.xml.XMLConstants;
import javax.xml.validation.SchemaFactory;

import org.w3c.dom.ls.LSInput;
import org.w3c.dom.ls.LSResourceResolver;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression tests for CAMEL-27866:
 * <ul>
 * <li>Bug 2: {@link SchemaReader#setSchemaFactory(SchemaFactory)} bypassed {@code createSchemaFactory()} for custom
 * factories, so a user-supplied {@link LSResourceResolver} was never applied.</li>
 * </ul>
 */
class SchemaReaderCustomFactoryTest {

    /**
     * When a custom {@link SchemaFactory} is injected via {@link SchemaReader#setSchemaFactory(SchemaFactory)}, the
     * resource resolver that was previously set on the reader must be forwarded to the factory.
     */
    @Test
    void testCustomFactoryReceivesResourceResolver() {
        LSResourceResolver resolver = new StubResolver();
        SchemaFactory customFactory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);

        SchemaReader reader = new SchemaReader();
        reader.setResourceResolver(resolver);
        reader.setSchemaFactory(customFactory);

        // The factory's resource resolver must be the one we set on the reader.
        assertThat(customFactory.getResourceResolver())
                .as("custom SchemaFactory must receive the resource resolver from SchemaReader")
                .isSameAs(resolver);
    }

    /**
     * When a custom {@link SchemaFactory} is injected without a prior resource resolver, the factory's resolver must
     * remain unset (null).
     */
    @Test
    void testCustomFactoryWithoutResolverIsUntouched() {
        SchemaFactory customFactory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);

        SchemaReader reader = new SchemaReader();
        // no resolver set
        reader.setSchemaFactory(customFactory);

        assertThat(customFactory.getResourceResolver())
                .as("resolver must remain null when none was configured on SchemaReader")
                .isNull();
    }

    // Minimal no-op resolver used to verify identity in assertions.
    private static final class StubResolver implements LSResourceResolver {
        @Override
        public LSInput resolveResource(
                String type, String namespaceURI, String publicId, String systemId,
                String baseURI) {
            return null;
        }
    }
}
