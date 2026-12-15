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
package org.apache.camel.component.validator;

import org.w3c.dom.ls.LSInput;

import org.apache.camel.ContextTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link DefaultLSResourceResolver} URI handling (CAMEL-27866).
 *
 * <p>
 * When a {@code systemId} already carries an absolute scheme (e.g. {@code file:}, {@code http:}), the resolver must use
 * it as-is instead of prefixing it with the resource path. The case-insensitive scheme check ({@code Locale.ROOT}) is
 * also exercised.
 */
class DefaultLSResourceResolverFileSchemeTest extends ContextTestSupport {

    /**
     * A {@code file:} scheme systemId must NOT be prefixed with the resource path. The resolved {@link LSInput} should
     * reference the original file URI.
     */
    @Test
    void testFileSchemeSystemIdIsNotPrefixed() {
        // The resolver has a classpath-based resourceUri, so resourcePath is non-null.
        DefaultLSResourceResolver resolver
                = new DefaultLSResourceResolver(context, "classpath:org/apache/camel/component/validator/schema.xsd");

        String fileSystemId = "file:///tmp/schemas/common.xsd";
        LSInput input = resolver.resolveResource(
                "http://www.w3.org/2001/XMLSchema", "urn:test", null, fileSystemId, null);

        // toString() is "DefaultLSInput[<uri>]" — the uri must be the file: systemId, not prefixed
        assertTrue(input.toString().contains(fileSystemId),
                "file: systemId must be used as-is, got: " + input);
    }

    /**
     * An {@code HTTP:} scheme (upper-case) systemId must also be used as-is thanks to the {@code Locale.ROOT}
     * normalisation in {@code getUri()}.
     */
    @Test
    void testUpperCaseHttpSchemeSystemIdIsNotPrefixed() {
        DefaultLSResourceResolver resolver
                = new DefaultLSResourceResolver(context, "classpath:org/apache/camel/component/validator/schema.xsd");

        String httpSystemId = "HTTP://example.com/schemas/common.xsd";
        LSInput input = resolver.resolveResource(
                "http://www.w3.org/2001/XMLSchema", "urn:test", null, httpSystemId, null);

        assertTrue(input.toString().contains(httpSystemId),
                "HTTP: systemId must be used as-is (case-insensitive scheme check), got: " + input);
    }

    /**
     * A relative systemId (no scheme) must be prefixed with the resource path.
     */
    @Test
    void testRelativeSystemIdIsPrefixed() {
        DefaultLSResourceResolver resolver
                = new DefaultLSResourceResolver(context, "classpath:org/apache/camel/component/validator/schema.xsd");

        String relativeSystemId = "common/types.xsd";
        LSInput input = resolver.resolveResource(
                "http://www.w3.org/2001/XMLSchema", "urn:test", null, relativeSystemId, null);

        String resolved = input.toString();
        // The relative systemId should be prefixed with the resource path
        assertTrue(resolved.contains("org/apache/camel/component/validator"),
                "relative systemId must be prefixed with resource path, got: " + resolved);
        assertTrue(resolved.contains(relativeSystemId),
                "relative systemId must still contain the original name, got: " + resolved);
    }
}
