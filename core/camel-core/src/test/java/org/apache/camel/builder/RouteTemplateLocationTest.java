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
package org.apache.camel.builder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.spi.Registry;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.RouteTemplateParameterSource;
import org.apache.camel.spi.RoutesBuilderLoader;
import org.apache.camel.support.DefaultRegistry;
import org.apache.camel.support.RouteTemplateHelper;
import org.apache.camel.util.FileUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A route template that is not defined yet is loaded from the {@code location} parameter given when a route is added
 * from it. An entry of the location is either the template file itself, or a directory holding
 * {@code <templateId>.kamelet.yaml}, and a dot in the name of that directory must not make it look like a file.
 */
public class RouteTemplateLocationTest extends ContextTestSupport {

    private static final String BASE = "file:src/test/resources/org/apache/camel/builder/route-template-location";

    private final List<String> loaded = new ArrayList<>();

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry registry = new DefaultRegistry();
        registry.bind("routes-builder-loader-kamelet.yaml", new MyRoutesLoader("kamelet.yaml"));
        registry.bind("routes-builder-loader-xml", new MyRoutesLoader("xml"));
        return registry;
    }

    @Test
    public void testTemplateInDottedDirectory() throws Exception {
        addGreetRoute(BASE + "/templates-1.0");

        assertEquals(List.of(BASE + "/templates-1.0/greet.kamelet.yaml"), loaded);
        assertGreetRoute();
    }

    @Test
    public void testTemplateAfterDottedDirectoryWithoutIt() throws Exception {
        addGreetRoute(BASE + "/other-2.0," + BASE + "/templates-1.0");

        assertEquals(List.of(BASE + "/templates-1.0/greet.kamelet.yaml"), loaded);
        assertGreetRoute();
    }

    @Test
    public void testTemplateFile() throws Exception {
        addGreetRoute(BASE + "/greet.xml");

        assertEquals(List.of(BASE + "/greet.xml"), loaded);
        assertGreetRoute();
    }

    @Test
    public void testResolveTemplateNotInLocation() {
        assertNull(RouteTemplateHelper.resolveRouteTemplateResource(context, "greet", BASE + "/other-2.0"));
        assertNull(RouteTemplateHelper.resolveRouteTemplateResource(context, "greet", null));
    }

    private void addGreetRoute(String location) throws Exception {
        context.addRouteFromTemplate("myRoute", "greet",
                Map.of("name", "a", RouteTemplateParameterSource.LOCATION, location));
    }

    private void assertGreetRoute() throws Exception {
        getMockEndpoint("mock:a").expectedBodiesReceived("Hello World");

        template.sendBody("direct:a", "World");

        assertMockEndpointsSatisfied();
    }

    /**
     * camel-core has no routes loader for YAML or XML, so the route template is built in Java, with the id taken from
     * the name of the file that was found. Which file that is, is recorded.
     */
    private class MyRoutesLoader implements RoutesBuilderLoader {

        private final String extension;
        private CamelContext camelContext;

        MyRoutesLoader(String extension) {
            this.extension = extension;
        }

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
            return extension;
        }

        @Override
        public RoutesBuilder loadRoutesBuilder(Resource resource) {
            loaded.add(resource.getLocation());
            String name = FileUtil.stripPath(resource.getLocation());
            String id = name.substring(0, name.indexOf('.'));
            return new RouteBuilder() {
                @Override
                public void configure() {
                    routeTemplate(id)
                            .templateParameter("name")
                            .from("direct:{{name}}")
                            .transform(simple("Hello ${body}"))
                            .to("mock:{{name}}");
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
}
