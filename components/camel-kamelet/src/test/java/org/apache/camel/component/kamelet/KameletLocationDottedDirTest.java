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
package org.apache.camel.component.kamelet;

import org.apache.camel.CamelContext;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.RoutesBuilderLoader;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.FileUtil;
import org.junit.jupiter.api.Test;

/**
 * Kamelet locations are directories whose names may contain a dot, such as a version-named folder. Such a directory
 * must be searched for the kamelet file, not loaded as a route file, and it must not stop the search in later
 * locations.
 */
public class KameletLocationDottedDirTest extends CamelTestSupport {

    private static final String DIRS = "file:src/test/resources/kamelet-dirs";

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("routes-builder-loader-kamelet.yaml", new MyRoutesLoader());
        KameletComponent kamelet = context.getComponent("kamelet", KameletComponent.class);
        kamelet.setLocation(DIRS + "/demo-1.0," + DIRS + "/lib-1.0," + DIRS + "/demo-1.0/kamelets");
        return context;
    }

    @Test
    public void testKameletInDottedDir() throws Exception {
        getMockEndpoint("mock:upper").expectedBodiesReceived("HELLO");

        template.sendBody("direct:upper", "Hello");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testKameletAfterDottedDir() throws Exception {
        getMockEndpoint("mock:lower").expectedBodiesReceived("hello");

        template.sendBody("direct:lower", "Hello");

        MockEndpoint.assertIsSatisfied(context);
    }

    /**
     * camel-yaml-dsl cannot be used here, so the route template is built in Java, with the id taken from the name of
     * the kamelet file that was found.
     */
    public static class MyRoutesLoader implements RoutesBuilderLoader {

        private CamelContext camelContext;

        @Override
        public CamelContext getCamelContext() {
            return camelContext;
        }

        @Override
        public void setCamelContext(CamelContext camelContext) {
            this.camelContext = camelContext;
        }

        @Override
        public String getSupportedExtension() {
            return "kamelet.yaml";
        }

        @Override
        public RoutesBuilder loadRoutesBuilder(Resource resource) {
            String name = FileUtil.stripPath(resource.getLocation());
            String id = name.substring(0, name.length() - ".kamelet.yaml".length());
            return new RouteBuilder() {
                @Override
                public void configure() {
                    if ("upper".equals(id)) {
                        routeTemplate(id)
                                .from("kamelet:source")
                                .transform().simple("${body.toUpperCase()}");
                    } else {
                        routeTemplate(id)
                                .from("kamelet:source")
                                .transform().simple("${body.toLowerCase()}");
                    }
                }
            };
        }

        @Override
        public void start() {
        }

        @Override
        public void stop() {
        }
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:upper")
                        .kamelet("upper")
                        .to("mock:upper");

                from("direct:lower")
                        .kamelet("lower")
                        .to("mock:lower");
            }
        };
    }
}
