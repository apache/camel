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

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.engine.DefaultClassResolver;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class RestOpenApiReaderQueryTemplateTest extends CamelTestSupport {

    @BindToRegistry("dummy-rest")
    private DummyRestConsumerFactory factory = new DummyRestConsumerFactory();

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                rest("/hello").get("/foo?a={a}").to("log:foo")
                        .post("/foo").to("log:foo")
                        .get("/bar/{id}?b={b}&c={c}").to("log:bar")
                        .get("/secure?auth={myAuth}&size={max}").to("log:secure")
                        .get("/declared?auth={myAuth}").param().name("auth").description("The token").endParam()
                        .to("log:declared")
                        .get("/users/{id}?id={other}").to("log:users")
                        .get("/orders/{Id}?id={other}").to("log:orders");
            }
        };
    }

    @ParameterizedTest
    @ValueSource(strings = { "3.1", "3.0" })
    public void testQueryTemplateNotInPath(String version) throws Exception {
        BeanConfig config = new BeanConfig();
        config.setHost("localhost:8080");
        config.setSchemes(new String[] { "http" });
        config.setBasePath("/api");
        config.setInfo(new Info());
        config.setVersion(version);
        RestOpenApiReader reader = new RestOpenApiReader();

        OpenAPI openApi = reader.read(context, context.getRestDefinitions(), config, context.getName(),
                new DefaultClassResolver());

        assertEquals(Set.of("/hello/foo", "/hello/bar/{id}", "/hello/secure", "/hello/declared", "/hello/users/{id}",
                "/hello/orders/{Id}"),
                openApi.getPaths().keySet());
        assertEquals(Set.of("query:a"), parameters(openApi.getPaths().get("/hello/foo").getGet()));
        // the operations of the same path are kept together
        assertNotNull(openApi.getPaths().get("/hello/foo").getPost());
        assertEquals(Set.of("path:id", "query:b", "query:c"),
                parameters(openApi.getPaths().get("/hello/bar/{id}").getGet()));
        // the name the client sends, and not the name of the placeholder
        assertEquals(Set.of("query:auth", "query:size"), parameters(openApi.getPaths().get("/hello/secure").getGet()));
        // merged with the declared parameter
        List<Parameter> declared = openApi.getPaths().get("/hello/declared").getGet().getParameters();
        assertEquals(1, declared.size());
        assertEquals("query", declared.get(0).getIn());
        assertEquals("auth", declared.get(0).getName());
        assertEquals("The token", declared.get(0).getDescription());
        // a path parameter with the same name is kept
        assertEquals(Set.of("path:id", "query:id"), parameters(openApi.getPaths().get("/hello/users/{id}").getGet()));
        // also when the names differ in case only
        assertEquals(Set.of("path:Id", "query:id"), parameters(openApi.getPaths().get("/hello/orders/{Id}").getGet()));
    }

    private static Set<String> parameters(Operation operation) {
        return operation.getParameters().stream().map(p -> p.getIn() + ":" + p.getName()).collect(Collectors.toSet());
    }

}
