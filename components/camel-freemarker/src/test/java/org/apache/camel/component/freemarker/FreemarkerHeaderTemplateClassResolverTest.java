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

import java.util.List;

import freemarker.core.TemplateClassResolver;
import freemarker.template.Configuration;
import freemarker.template.TemplateException;
import freemarker.template.TemplateMethodModelEx;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit5.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The class resolver of the ?new built-in for a template that comes from a header.
 */
public class FreemarkerHeaderTemplateClassResolverTest extends CamelTestSupport {

    private static final String OBJECT_CONSTRUCTOR_TEMPLATE
            = "<#assign oc = \"freemarker.template.utility.ObjectConstructor\"?new()>${oc(\"java.lang.String\", body)}";
    private static final String UPPER_CASE_TEMPLATE
            = "<#assign upper = \"" + UpperCaseMethod.class.getName() + "\"?new()>${upper(body)}";

    @Test
    public void newBuiltinIsRestrictedForHeaderTemplate() {
        Exchange out = template.request("direct:header", e -> {
            e.getIn().setBody("Hello");
            e.getIn().setHeader(FreemarkerConstants.FREEMARKER_TEMPLATE, OBJECT_CONSTRUCTOR_TEMPLATE);
        });

        assertNotAllowed(out);
    }

    @Test
    public void newBuiltinIsRestrictedForResourceUriHeaderTemplate() {
        Exchange out = template.request("direct:header", e -> {
            e.getIn().setBody("Hello");
            e.getIn().setHeader(FreemarkerConstants.FREEMARKER_RESOURCE_URI, "ref:objectConstructorTemplate");
        });

        assertNotAllowed(out);
    }

    @Test
    public void newBuiltinWorksForOtherClassesInHeaderTemplate() {
        Exchange out = template.request("direct:header", e -> {
            e.getIn().setBody("Hello");
            e.getIn().setHeader(FreemarkerConstants.FREEMARKER_TEMPLATE, UPPER_CASE_TEMPLATE);
        });

        assertNull(out.getException());
        assertEquals("HELLO", out.getMessage().getBody(String.class));
    }

    @Test
    public void newBuiltinUnchangedForEndpointTemplate() {
        Exchange out = template.request("direct:endpoint", e -> e.getIn().setBody("Hello"));

        assertNull(out.getException());
        assertEquals("Hello", out.getMessage().getBody(String.class));
    }

    @Test
    public void configuredClassResolverIsKeptForHeaderTemplate() {
        Exchange out = template.request("direct:configured", e -> {
            e.getIn().setBody("Hello");
            e.getIn().setHeader(FreemarkerConstants.FREEMARKER_TEMPLATE, OBJECT_CONSTRUCTOR_TEMPLATE);
        });

        assertNull(out.getException());
        assertEquals("Hello", out.getMessage().getBody(String.class));
    }

    private static void assertNotAllowed(Exchange out) {
        TemplateException cause = assertInstanceOf(TemplateException.class, out.getException());
        assertTrue(cause.getMessage().contains("freemarker.template.utility.ObjectConstructor is not allowed"),
                cause.getMessage());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                context.getRegistry().bind("objectConstructorTemplate", OBJECT_CONSTRUCTOR_TEMPLATE);

                // a class resolver that the user configured on purpose
                Configuration configuration = new Configuration(Configuration.VERSION_2_3_34);
                configuration.setNewBuiltinClassResolver(
                        (className, env, template) -> TemplateClassResolver.UNRESTRICTED_RESOLVER.resolve(className, env,
                                template));
                context.getRegistry().bind("customConfiguration", configuration);

                from("direct:header")
                        .to("freemarker:org/apache/camel/component/freemarker/example.ftl?allowTemplateFromHeader=true");
                from("direct:endpoint")
                        .to("freemarker:ref:objectConstructorTemplate");
                from("direct:configured")
                        .to("freemarker:dummy?allowTemplateFromHeader=true&configuration=#customConfiguration");
            }
        };
    }

    public static class UpperCaseMethod implements TemplateMethodModelEx {

        @Override
        public Object exec(List arguments) {
            return arguments.get(0).toString().toUpperCase();
        }
    }
}
