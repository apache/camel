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
package org.apache.camel.maven.packaging;

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.tooling.model.ComponentModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that {@code endpoint-uri-factory.vm} strips the scheme prefix literally rather than as a regular expression
 * (CAMEL-28821).
 */
class GenerateEndpointUriFactoryMojoTest {

    private final GenerateEndpointUriFactoryMojo mojo = new GenerateEndpointUriFactoryMojo(null, null);

    @Test
    void stripsSchemeWithRegexMetacharacterLiterally() {
        String source = render("coaps+tcp", "coaps+tcp:uri", "coap,coaps,coap+tcp,coaps+tcp");
        assertTrue(source.contains("private static final String BASE = \":uri\";"), source);
    }

    @Test
    void stripsSchemeOnlyAtPrefix() {
        String source = render("foo", "foo:bar/foo", null);
        assertTrue(source.contains("private static final String BASE = \":bar/foo\";"), source);
    }

    @Test
    void keepsSyntaxWhenItDoesNotStartWithScheme() {
        String source = render("custom", "other:custom/path", null);
        assertTrue(source.contains("private static final String BASE = \"other:custom/path\";"), source);
    }

    private String render(String scheme, String syntax, String alternativeSchemes) {
        ComponentModel model = new ComponentModel();
        model.setScheme(scheme);
        model.setSyntax(syntax);
        model.setAlternativeSchemes(alternativeSchemes);

        Map<String, Object> ctx = new HashMap<>();
        ctx.put("generatorClass", GenerateEndpointUriFactoryMojo.class.getName());
        ctx.put("package", "org.apache.camel.example");
        ctx.put("className", "ExampleEndpointUriFactory");
        ctx.put("psn", "org.apache.camel.support.component.EndpointUriFactorySupport");
        ctx.put("model", model);
        ctx.put("mojo", mojo);
        return mojo.velocity("velocity/endpoint-uri-factory.vm", ctx);
    }
}
