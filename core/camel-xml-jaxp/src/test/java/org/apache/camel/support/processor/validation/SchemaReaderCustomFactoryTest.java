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
 * Tests for {@link SchemaReader} custom-factory handling (CAMEL-27866).
 *
 * <p>
 * When a user supplies a custom {@link SchemaFactory}, {@code SchemaReader} must not touch its resource-resolver
 * setting — the user owns the factory and may have configured its own resolver.
 */
class SchemaReaderCustomFactoryTest {

    /**
     * When a custom {@link SchemaFactory} is injected and no resource resolver has been set on the reader, the
     * factory's resolver must remain null (untouched).
     */
    @Test
    void testCustomFactoryResolverIsNotTouched() {
        SchemaFactory customFactory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);

        SchemaReader reader = new SchemaReader();
        reader.setSchemaFactory(customFactory);

        assertThat(customFactory.getResourceResolver())
                .as("SchemaReader must not modify the resolver of a user-supplied SchemaFactory")
                .isNull();
    }

    /**
     * When a custom {@link SchemaFactory} is injected and a resource resolver was previously set on the reader, the
     * factory's resolver must still be untouched — the user is responsible for configuring their own factory.
     */
    @Test
    void testCustomFactoryResolverIsNotForwardedFromReader() {
        LSResourceResolver resolver = new StubResolver();
        SchemaFactory customFactory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);

        SchemaReader reader = new SchemaReader();
        reader.setResourceResolver(resolver);
        reader.setSchemaFactory(customFactory);

        assertThat(customFactory.getResourceResolver())
                .as("SchemaReader must not forward its resolver to a user-supplied SchemaFactory")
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
