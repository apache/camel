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

import java.nio.file.Path;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The template that Camel loads itself (resource URI with a scheme) is rendered with every resolver, the DEFAULT
 * resolver renders the template of each message, and the URL resolver applies checkExistence.
 */
public class ThymeleafResolverTemplateTest extends ThymeleafAbstractBaseTest {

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

                from("direct:url")
                        .to("thymeleaf:dontcare?allowTemplateFromHeader=true&checkExistence=true&resolver=URL");
            }
        };
    }
}
