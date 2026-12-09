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
package org.apache.camel.component.freemarker;

import java.io.IOException;

import freemarker.cache.StringTemplateLoader;
import freemarker.template.Configuration;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit5.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The CamelFreemarkerResourceUri header selects the template that the endpoint renders, with the options of the
 * endpoint.
 */
public class FreemarkerResourceUriHeaderTest extends CamelTestSupport {

    @Test
    public void resourceUriHeaderSelectsTemplate() {
        Exchange out = request("direct:start", "ref:contextMapTemplate");

        assertNull(out.getException());
        assertEquals("exchange in data model: false", out.getMessage().getBody(String.class));
        assertNull(out.getMessage().getHeader(FreemarkerConstants.FREEMARKER_RESOURCE_URI));
    }

    @Test
    public void resourceUriHeaderDoesNotSetEndpointOptions() {
        Exchange out = request("direct:start", "ref:contextMapTemplate?allowContextMapAll=true");

        // the whole value is the name of the template, which does not exist
        IOException cause = assertInstanceOf(IOException.class, out.getException());
        assertTrue(cause.getMessage().contains("contextMapTemplate?allowContextMapAll=true"), cause.getMessage());
        assertEquals("World", out.getMessage().getBody(String.class));
    }

    @Test
    public void resourceUriHeaderDoesNotCreateEndpoints() {
        Exchange out = request("direct:start", null);
        assertEquals("Hello World", out.getMessage().getBody(String.class));
        int endpoints = context.getEndpoints().size();

        assertEquals("Hello World from A", request("direct:start", "ref:templateA").getMessage().getBody(String.class));
        assertEquals("Hello World from B", request("direct:start", "ref:templateB").getMessage().getBody(String.class));
        assertEquals("Hello World from A", request("direct:start", "ref:templateA").getMessage().getBody(String.class));

        assertEquals(endpoints, context.getEndpoints().size());
    }

    @Test
    public void resourceUriHeaderKeepsEndpointOptions() {
        // the template is loaded through the configuration option of the endpoint, whose value contains the
        // resource name of the endpoint
        Exchange out = request("direct:configured", "greeting");

        assertNull(out.getException());
        assertEquals("Greetings World", out.getMessage().getBody(String.class));
    }

    private Exchange request(String uri, String resourceUri) {
        return template.request(uri, e -> {
            e.getIn().setBody("World");
            if (resourceUri != null) {
                e.getIn().setHeader(FreemarkerConstants.FREEMARKER_RESOURCE_URI, resourceUri);
            }
        });
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                context.getComponent("freemarker", FreemarkerComponent.class).setAllowTemplateFromHeader(true);

                context.getRegistry().bind("defaultTemplate", "Hello ${body}");
                context.getRegistry().bind("templateA", "Hello ${body} from A");
                context.getRegistry().bind("templateB", "Hello ${body} from B");
                context.getRegistry().bind("contextMapTemplate", "exchange in data model: ${(exchange??)?c}");

                StringTemplateLoader loader = new StringTemplateLoader();
                loader.putTemplate("greeting", "Greetings ${body}");
                Configuration configuration = new Configuration(Configuration.VERSION_2_3_34);
                configuration.setTemplateLoader(loader);
                context.getRegistry().bind("dummyConfiguration", configuration);

                from("direct:start")
                        .to("freemarker:ref:defaultTemplate");
                from("direct:configured")
                        .to("freemarker:dummy?configuration=#dummyConfiguration");
            }
        };
    }
}
