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
package org.apache.camel.component.platform.http.vertx;

import java.util.function.Consumer;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.model.rest.RestBindingMode;
import org.apache.camel.model.rest.RestConfigurationDefinition;
import org.apache.camel.model.rest.RestParamType;
import org.apache.camel.spi.RestClientRequestValidator;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

/**
 * CAMEL-28987: the clientError of the rest configuration is the answer to a request that Rest DSL refuses.
 */
public class VertxRestClientErrorTest {

    private static final String TEMPLATE = """
            {
              "code": "INVALID_REQUEST",
              "status": ${variable.CamelRestErrorStatus},
              "correlationId": "${escape(json,${header.X-Correlation-ID})}",
              "details": ${toJson(${variable.CamelRestErrorReasons})}
            }
            """;

    @FunctionalInterface
    private interface Requests {
        void send() throws Exception;
    }

    private static void run(
            Consumer<CamelContext> setup, Consumer<RestConfigurationDefinition> config, Requests requests)
            throws Exception {
        CamelContext context = VertxPlatformHttpEngineTest.createCamelContext();
        try {
            setup.accept(context);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    config.accept(restConfiguration().clientRequestValidation(true));

                    rest("/users/").post("{id}/update")
                            .consumes("application/json").produces("application/json")
                            .param().name("kind").type(RestParamType.query).required(true).endParam()
                            .to("direct:update");
                    // answers with the variables that the templates use, which must not be left over
                    from("direct:update").setBody(simple("{\"status\": \"${variable.CamelRestErrorStatus}\"}"));
                }
            });
            VertxPlatformHttpEngineTest.startCamelContext(context);
            requests.send();
        } finally {
            context.stop();
        }
    }

    @Test
    public void testTemplate() throws Exception {
        run(c -> {
        }, r -> r.clientError(400, TEMPLATE), () -> {
            // a header of the client cannot add fields to the answer
            given().contentType("application/json").header("X-Correlation-ID", "a\", \"code\": \"X").body("{}")
                    .post("/users/123/update")
                    .then().statusCode(400).contentType("application/json")
                    .body("$", aMapWithSize(4))
                    .body("code", equalTo("INVALID_REQUEST"))
                    .body("status", equalTo(400))
                    .body("correlationId", equalTo("a\", \"code\": \"X"))
                    .body("details", contains("Some of the required query parameters are missing."));

            given().contentType("application/json").body("{\"name\": ").post("/users/123/update?kind=a")
                    .then().statusCode(400).contentType("application/json")
                    .body("details", contains("Invalid JSon payload."));

            given().contentType("application/json").body("{}").post("/users/123/update?kind=a")
                    .then().statusCode(200).body("status", equalTo(""));
        });
    }

    @Test
    public void testInvalidPayloadWithBinding() throws Exception {
        // the binding parses the body itself, when the validator is not the one that finds the error
        run(c -> c.getRegistry().bind("noValidation", (RestClientRequestValidator) (exchange, context) -> null),
                r -> r.bindingMode(RestBindingMode.json).clientError(400, TEMPLATE),
                () -> given().contentType("application/json").body("{\"name\": ").post("/users/123/update?kind=a")
                        .then().statusCode(400).contentType("application/json")
                        .body("details", contains("Invalid JSon payload.")));
    }

    @Test
    public void testDefaultTemplateFromFile() throws Exception {
        run(c -> c.getComponent("platform-http", PlatformHttpComponent.class)
                .setServerRequestValidation(false),
                r -> r.clientError(400, TEMPLATE).clientError("default", "resource:classpath:errors/default.json")
                        .clientErrorContentType("application/problem+json"),
                () -> {
                    given().contentType("text/csv").body("a,b").post("/users/123/update?kind=a")
                            .then().statusCode(415).contentType("application/problem+json")
                            .body(equalTo("{\"code\": \"NOT_ACCEPTED\", \"message\": \"Requisição não suportada\"}\n"));

                    given().contentType("application/json").body("{}").post("/users/123/update")
                            .then().statusCode(400).contentType("application/problem+json");
                });
    }

    @Test
    public void testNoTemplateForTheStatus() throws Exception {
        run(c -> {
        }, r -> r.clientError(415, TEMPLATE),
                () -> given().contentType("application/json").body("{}").post("/users/123/update")
                        .then().statusCode(400).contentType("text/plain")
                        .body(equalTo("Some of the required query parameters are missing.")));
    }

    @Test
    public void testTemplateThatFails() throws Exception {
        run(c -> {
        }, r -> r.clientError(400, "{\"id\": \"${body.unknownMethod}\"}"),
                () -> given().contentType("application/json").body("{}").post("/users/123/update")
                        .then().statusCode(400).contentType("text/plain")
                        .body(equalTo("Some of the required query parameters are missing.")));
    }

    @Test
    public void testCustomValidatorGivesItsOwnAnswer() throws Exception {
        run(c -> c.getRegistry().bind("myValidator", new RestClientRequestValidator() {
            @Override
            public ValidationError validate(Exchange exchange, ValidationContext context) {
                return new ValidationError(400, "{\"mine\": true}");
            }
        }), r -> r.clientError(400, TEMPLATE),
                () -> given().contentType("application/json").body("{}").post("/users/123/update")
                        .then().statusCode(400).contentType("application/json")
                        .body("mine", equalTo(true)).body("code", nullValue()));
    }

    @Test
    public void testInvalidConfiguration() {
        assertThatThrownBy(() -> run(c -> {
        }, r -> r.clientError("4xx", "{}"), () -> {
        })).hasStackTraceContaining("clientError has the status 4xx, which must be a HTTP status code from 400 to 499");

        assertThatThrownBy(() -> run(c -> {
        }, r -> r.clientError(400, "resource:classpath:errors/unknown.json"), () -> {
        })).hasStackTraceContaining("clientError has a template for the status 400 that is not valid:"
                                    + " Cannot find resource: resource:classpath:errors/unknown.json");
    }
}
