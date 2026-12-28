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
package org.apache.camel.component.thymeleaf;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The template that Camel loads itself (resource URI with a scheme) is rendered with every resolver, the DEFAULT
 * resolver renders the template of each message, the URL resolver applies checkExistence, and the endpoint of the
 * resource URI header is not stopped after use.
 */
public class ThymeleafResolverTemplateTest extends ThymeleafAbstractBaseTest {

    private static final String SHARED_URI
            = "thymeleaf:org/apache/camel/component/thymeleaf/letter.html?allowContextMapAll=true&allowTemplateFromHeader=true";

    @TempDir
    static Path tempDir;

    @Test
    public void testClasspathResourceWithClassLoaderResolver() throws Exception {
        String out = template.request("direct:classpath", basicHeaderProcessor).getMessage().getBody(String.class);
        assertTrue(out.contains(THANK_YOU_FOR_YOUR_ORDER), out);
    }

    @Test
    public void testFileResourceWithFileResolver() throws Exception {
        String out = template.request("direct:file", basicHeaderProcessor).getMessage().getBody(String.class);
        assertTrue(out.contains(THANK_YOU_FOR_YOUR_ORDER), out);
    }

    @Test
    public void testLoadedTemplateUsesEncodingOption() throws Exception {
        Path latin1File = tempDir.resolve("latin1.txt");
        Files.writeString(latin1File, "Café résumé [(${body})]", StandardCharsets.ISO_8859_1);
        String latin1Uri = "thymeleaf:" + latin1File.toUri() + "?encoding=ISO-8859-1&templateMode=TEXT";
        assertEquals("Café résumé World\n", template.requestBody(latin1Uri, "World", String.class));

        Path utf16File = tempDir.resolve("utf16.txt");
        Files.writeString(utf16File, "Café résumé [(${body})]", StandardCharsets.UTF_16);
        String utf16Uri = "thymeleaf:" + utf16File.toUri() + "?encoding=UTF-16&templateMode=TEXT";
        assertEquals("Café résumé World\n", template.requestBody(utf16Uri, "World", String.class));
    }

    @Test
    public void testClasspathResourceWithWebAppResolver() throws Exception {
        // Camel loads the template itself, so no web application is needed
        String out = template.request("direct:webapp", basicHeaderProcessor).getMessage().getBody(String.class);
        assertTrue(out.contains(THANK_YOU_FOR_YOUR_ORDER), out);
    }

    @Test
    public void testDefaultResolverRendersTemplateOfEachMessage() throws Exception {
        assertEquals("Hello World",
                template.requestBodyAndHeader("direct:default", "World", ThymeleafConstants.THYMELEAF_TEMPLATE,
                        "Hello [(${body})]"));
        assertEquals("Bye World",
                template.requestBodyAndHeader("direct:default", "World", ThymeleafConstants.THYMELEAF_TEMPLATE,
                        "Bye [(${body})]"));
        assertEquals("Hello World",
                template.requestBodyAndHeader("direct:default", "World", ThymeleafConstants.THYMELEAF_TEMPLATE,
                        "Hello [(${body})]"));
    }

    @Test
    public void testTemplateHeaderThatStartsWithSchemeIsRendered() throws Exception {
        // the template header is never replaced by the resource of the endpoint
        assertEquals("http: World",
                template.requestBodyAndHeader("direct:header", "World", ThymeleafConstants.THYMELEAF_TEMPLATE,
                        "http: [(${body})]"));
    }

    @Test
    public void testUrlResolverChecksExistence() throws Exception {
        String missing = tempDir.resolve("missing.html").toUri().toString();
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBodyAndHeader("direct:url", "World", ThymeleafConstants.THYMELEAF_TEMPLATE, missing));
        String message = e.getCause().getMessage();
        assertTrue(message.contains("template might not exist"), message);
    }

    @Test
    public void testResourceUriHeaderKeepsSharedEndpointStarted() throws Exception {
        // the endpoint that route shared sends to
        ThymeleafEndpoint shared = context.getEndpoint(SHARED_URI, ThymeleafEndpoint.class);
        assertTrue(shared.isStarted());

        String out = template.request("direct:uri", resourceUriHeaderProcessor).getMessage().getBody(String.class);
        assertTrue(out.contains(THANK_YOU_FOR_YOUR_ORDER), out);

        // the endpoint of the resource uri header is the one of route shared, and it must still be started
        assertSame(shared, context.getEndpoint(SHARED_URI));
        assertTrue(shared.isStarted());

        out = template.request("direct:shared", basicHeaderProcessor).getMessage().getBody(String.class);
        assertTrue(out.contains(THANK_YOU_FOR_YOUR_ORDER), out);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:classpath")
                        .setBody(constant(SPAZZ_TESTING_SERVICE))
                        .to("thymeleaf:classpath:org/apache/camel/component/thymeleaf/letter.html?allowContextMapAll=true");

                from("direct:file")
                        .setBody(constant(SPAZZ_TESTING_SERVICE))
                        .to("thymeleaf:file:src/test/resources/org/apache/camel/component/thymeleaf/letter.html"
                            + "?allowContextMapAll=true&resolver=FILE");

                from("direct:webapp")
                        .setBody(constant(SPAZZ_TESTING_SERVICE))
                        .to("thymeleaf:classpath:org/apache/camel/component/thymeleaf/letter.html"
                            + "?allowContextMapAll=true&resolver=WEB_APP");

                from("direct:default")
                        .to("thymeleaf:dontcare?allowTemplateFromHeader=true&templateMode=TEXT&resolver=DEFAULT");

                from("direct:header")
                        .to("thymeleaf:classpath:org/apache/camel/component/thymeleaf/letter.html"
                            + "?allowTemplateFromHeader=true&templateMode=TEXT&resolver=STRING");

                from("direct:uri")
                        .setBody(constant(SPAZZ_TESTING_SERVICE))
                        .to("thymeleaf:dontcare?allowContextMapAll=true&allowTemplateFromHeader=true");

                from("direct:shared")
                        .setBody(constant(SPAZZ_TESTING_SERVICE))
                        .to(SHARED_URI);

                from("direct:url")
                        .to("thymeleaf:dontcare?allowTemplateFromHeader=true&checkExistence=true&resolver=URL");
            }
        };
    }
}
