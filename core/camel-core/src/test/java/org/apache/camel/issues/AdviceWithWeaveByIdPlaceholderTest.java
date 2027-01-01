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
package org.apache.camel.issues;

import java.util.Properties;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.builder.AdviceWithRouteBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.TemplatedRouteBuilder;
import org.junit.jupiter.api.Test;

public class AdviceWithWeaveByIdPlaceholderTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testWeaveByIdWithResolvedPlaceholder() throws Exception {
        Properties props = new Properties();
        props.setProperty("myStepId", "resolved-step");
        context.getPropertiesComponent().setInitialProperties(props);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("placeholderRoute")
                        .to("mock:a").id("{{myStepId}}")
                        .to("mock:end");
            }
        });

        AdviceWith.adviceWith(context, "placeholderRoute", a -> a.weaveById("resolved-step").replace().to("mock:replaced"));

        context.start();

        getMockEndpoint("mock:a").expectedMessageCount(0);
        getMockEndpoint("mock:replaced").expectedBodiesReceived("hello");
        getMockEndpoint("mock:end").expectedBodiesReceived("hello");

        template.sendBody("direct:start", "hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testWeaveByIdWithPlaceholderPattern() throws Exception {
        Properties props = new Properties();
        props.setProperty("myStepId", "resolved-step");
        context.getPropertiesComponent().setInitialProperties(props);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("placeholderPatternRoute")
                        .to("mock:a").id("{{myStepId}}")
                        .to("mock:end");
            }
        });

        AdviceWith.adviceWith("placeholderPatternRoute", context, new AdviceWithRouteBuilder() {
            @Override
            public void configure() {
                weaveById("{{myStepId}}").replace().to("mock:replaced");
            }
        });

        context.start();

        getMockEndpoint("mock:a").expectedMessageCount(0);
        getMockEndpoint("mock:replaced").expectedBodiesReceived("hello");
        getMockEndpoint("mock:end").expectedBodiesReceived("hello");

        template.sendBody("direct:start", "hello");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testWeaveByIdWithRouteTemplateParameter() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                routeTemplate("myTemplate")
                        .templateParameter("stepId")
                        .from("direct:start")
                        .to("mock:a").id("{{stepId}}")
                        .to("mock:end");
            }
        });

        TemplatedRouteBuilder.builder(context, "myTemplate")
                .routeId("templatedRoute")
                .parameter("stepId", "tpl-step")
                .add();

        AdviceWith.adviceWith(context, "templatedRoute", a -> a.weaveById("tpl-step").replace().to("mock:replaced"));

        context.start();

        getMockEndpoint("mock:a").expectedMessageCount(0);
        getMockEndpoint("mock:replaced").expectedBodiesReceived("hello");
        getMockEndpoint("mock:end").expectedBodiesReceived("hello");

        template.sendBody("direct:start", "hello");

        assertMockEndpointsSatisfied();
    }
}
