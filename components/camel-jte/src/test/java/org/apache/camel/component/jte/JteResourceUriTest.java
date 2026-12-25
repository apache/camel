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
package org.apache.camel.component.jte;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Endpoints with a resource URI with a scheme each render their own template, and contentCache=false loads the template
 * again.
 */
class JteResourceUriTest extends CamelTestSupport {

    private static final String WORK_DIR = "target/jte-resource-uri-" + UUID.randomUUID();

    @TempDir
    static Path templates;

    private static String template(String text) {
        return """
                @import org.apache.camel.component.jte.Model
                @param Model model

                %s ${model.strBody()}.
                """.formatted(text);
    }

    @Test
    void endpointsWithTheSameSchemeRenderTheirOwnTemplate() throws Exception {
        assertEquals("One World.", render("direct:t1", "World"));
        assertEquals("Two World.", render("direct:t2", "World"));
        assertEquals("Three World.", render("direct:t3", "World"));
        assertEquals("One Camel.", render("direct:t1", "Camel"));
    }

    @Test
    void resourceUriHeaderKeepsTheOptions() throws Exception {
        Exchange exchange = template.request("direct:short", e -> {
            e.getIn().setHeader(JteConstants.JTE_RESOURCE_URI, "ref:t2");
            e.getIn().setBody("World");
        });
        if (exchange.isFailed()) {
            throw exchange.getException();
        }
        assertEquals("Two World.", exchange.getMessage().getBody());

        JteEndpoint endpoint = context.getEndpoint("jte:a?allowTemplateFromHeader=true", JteEndpoint.class);
        JteEndpoint other = endpoint.findOrCreateEndpoint(endpoint.getEndpointUri(), "ref:t2");
        assertEquals("ref:t2", other.getResourceUri());
        assertEquals(true, other.isAllowTemplateFromHeader());
    }

    @Test
    void contentCacheFalseLoadsTheTemplateAgain() throws Exception {
        Path file = templates.resolve("nocache.jte");
        Files.writeString(file, template("Hello"));
        assertEquals("Hello World.", render("direct:nocache", "World"));
        assertEquals("Hello World.", render("direct:nocache", "World"));

        Files.writeString(file, template("Bye"));
        assertEquals("Bye World.", render("direct:nocache", "World"));
    }

    @Test
    void contentCacheTrueKeepsTheCompiledTemplate() throws Exception {
        Path file = templates.resolve("cache.jte");
        Files.writeString(file, template("Hello"));
        assertEquals("Hello World.", render("direct:cache", "World"));

        Files.writeString(file, template("Bye"));
        assertEquals("Hello World.", render("direct:cache", "World"));
    }

    private String render(String uri, String body) throws Exception {
        Exchange exchange = template.request(uri, e -> e.getIn().setBody(body));
        if (exchange.isFailed()) {
            throw exchange.getException();
        }
        return exchange.getMessage().getBody(String.class);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                context.getComponent("jte", JteComponent.class).setWorkDir(WORK_DIR);
                context.getRegistry().bind("t1", template("One"));
                context.getRegistry().bind("t2", template("Two"));
                context.getRegistry().bind("t3", template("Three"));

                from("direct:t1").to("jte:ref:t1");
                from("direct:t2").to("jte:ref:t2");
                from("direct:t3").to("jte:ref:t3?allowTemplateFromHeader=true");
                from("direct:short").to("jte:a?allowTemplateFromHeader=true");
                from("direct:nocache").to("jte:file:" + templates.resolve("nocache.jte") + "?contentCache=false");
                from("direct:cache").to("jte:file:" + templates.resolve("cache.jte"));
            }
        };
    }
}
