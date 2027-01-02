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
package org.apache.camel.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.engine.DefaultClassResolver;
import org.apache.camel.model.rest.RestParamType;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

public class RestOpenApiReaderBodyExampleTest extends CamelTestSupport {

    @BindToRegistry("dummy-rest")
    private DummyRestConsumerFactory factory = new DummyRestConsumerFactory();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext ctx = super.createCamelContext();
        ctx.getPropertiesComponent().addInitialProperty("body.example", "{\"id\":1}");
        ctx.getPropertiesComponent().addInitialProperty("json.example", "{\"id\":2}");
        ctx.getPropertiesComponent().addInitialProperty("query.example", "alice");
        return ctx;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                rest("/items")
                        .post("/keyless")
                            .consumes("application/json,application/xml")
                            .param()
                                .name("body")
                                .type(RestParamType.body)
                                .example("", "{{body.example}}")
                            .endParam()
                            .to("log:keyless")
                        .post("/mixed")
                            .consumes("application/json,application/xml")
                            .param()
                                .name("body")
                                .type(RestParamType.body)
                                .example("", "{{body.example}}")
                                .example("application/json", "{{json.example}}")
                                .example("text/plain", "ignored")
                            .endParam()
                            .param()
                                .name("filter")
                                .type(RestParamType.query)
                                .example("", "{{query.example}}")
                                .example("named", "{{query.example}}")
                            .endParam()
                            .to("log:mixed")
                        .post("/unmatched")
                            .consumes("application/json")
                            .param()
                                .name("body")
                                .type(RestParamType.body)
                                .example("text/plain", "plain-value")
                            .endParam()
                            .to("log:unmatched");
            }
        };
    }

    @ParameterizedTest
    @ValueSource(strings = { "3.1", "3.0" })
    public void testBodyAndParameterExamples(String version) throws Exception {
        BeanConfig config = new BeanConfig();
        config.setHost("localhost:8080");
        config.setSchemes(new String[] { "http" });
        config.setBasePath("/api");
        config.setInfo(new Info());
        config.setVersion(version);
        RestOpenApiReader reader = new RestOpenApiReader();

        OpenAPI openApi = reader.read(context, context.getRestDefinitions(), config, context.getName(),
                new DefaultClassResolver());

        // Keyless body example is applied to every consumes media type and resolved via getValue
        Content keylessContent = openApi.getPaths().get("/items/keyless").getPost().getRequestBody().getContent();
        assertNotNull(keylessContent.get("application/json"));
        assertNotNull(keylessContent.get("application/xml"));
        assertEquals("{\"id\":1}", keylessContent.get("application/json").getExample());
        assertEquals("{\"id\":1}", keylessContent.get("application/xml").getExample());

        // Keyed example overrides keyless for matching media type; other media types keep keyless example
        Content mixedContent = openApi.getPaths().get("/items/mixed").getPost().getRequestBody().getContent();
        assertEquals("{\"id\":2}", mixedContent.get("application/json").getExample());
        assertEquals("{\"id\":1}", mixedContent.get("application/xml").getExample());
        assertNull(mixedContent.get("text/plain"));

        // Non-body parameter examples (keyless and keyed) are resolved via getValue
        Parameter queryParam = openApi.getPaths().get("/items/mixed").getPost().getParameters().get(0);
        assertEquals("alice", queryParam.getExample());
        assertEquals("alice", queryParam.getExamples().get("named").getValue());

        // Unmatched keyed example is not added
        Content unmatchedContent = openApi.getPaths().get("/items/unmatched").getPost().getRequestBody().getContent();
        assertNotNull(unmatchedContent.get("application/json"));
        assertNull(unmatchedContent.get("application/json").getExample());
    }
}
