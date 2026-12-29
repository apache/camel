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
package org.apache.camel.impl;

import java.nio.file.Files;
import java.util.List;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.Model;
import org.apache.camel.model.rest.RestConfigurationDefinition;
import org.apache.camel.support.ResourceHelper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28995: the rest configuration, and the error handler of all the routes, are dumped too.
 */
public class DefaultDumpRoutesStrategyRestConfigurationTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    private String dump(String include) throws Exception {
        DefaultDumpRoutesStrategy drd = new DefaultDumpRoutesStrategy();
        drd.setCamelContext(context);
        drd.setInclude(include);
        drd.setLog(false);
        drd.setOutput(testDirectory().resolve("dump.xml").toString());
        drd.dumpRoutes("xml");
        return Files.readString(testDirectory().resolve("dump.xml"));
    }

    @Test
    public void testDumpXml() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead"));
                restConfiguration().host("localhost").apiProperty("api.title", "My API");
                from("direct:a").routeId("a").to("mock:a");
            }
        });

        String xml = dump("rests,routes");
        assertThat(xml).containsSubsequence("<camel>", "<restConfiguration host=\"localhost\">",
                "<apiProperty key=\"api.title\" value=\"My API\"/>", "</restConfiguration>", "<route id=\"a\">",
                "<deadLetterChannel deadLetterUri=\"mock:dead\"", "</route>", "</camel>");
        // only while it is dumped
        assertThat(context.getCamelContextExtension().getContextPlugin(Model.class).getRouteDefinition("a").getErrorHandler())
                .isNull();
        assertThat(dump("routes")).doesNotContain("restConfiguration");
    }

    @Test
    public void testARestConfigurationIsReplacedWhenItsResourceIsReloaded() {
        Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
        RestConfigurationDefinition first = restConfiguration("file:a.yaml");
        RestConfigurationDefinition second = restConfiguration("file:b.yaml");
        RestConfigurationDefinition reloaded = restConfiguration("file:a.yaml");
        List.of(first, second, reloaded, reloaded).forEach(model::addRestConfigurationDefinition);

        assertThat(model.getRestConfigurationDefinitions()).containsExactly(second, reloaded);
    }

    private static RestConfigurationDefinition restConfiguration(String location) {
        RestConfigurationDefinition answer = new RestConfigurationDefinition();
        answer.setResource(ResourceHelper.fromString(location, ""));
        return answer;
    }

    @Test
    public void testDisabledRestConfiguration() throws Exception {
        context.getGlobalOptions().put(RestConfigurationDefinition.DISABLE_REST_CONFIGURATION, "true");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().host("myhost").port("{{port}}");
            }
        });

        assertThat(context.getRestConfiguration().getHost()).isNull();
        assertThat(dump("rests")).contains("host=\"myhost\"", "port=\"{{port}}\"");
    }
}
