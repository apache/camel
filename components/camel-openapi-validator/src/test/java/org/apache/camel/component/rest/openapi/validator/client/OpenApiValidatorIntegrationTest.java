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
package org.apache.camel.component.rest.openapi.validator.client;

import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServer;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.RestClientRequestValidator;
import org.apache.camel.spi.RestUnmatchedRequestHandler;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;

/**
 * Integration test that verifies the OpenAPI validator works end-to-end with real HTTP requests through Camel REST DSL
 * routes. The {@code camel-openapi-validator} is auto-discovered from the classpath and used instead of the default
 * validator, providing full OpenAPI schema validation via the Atlassian Swagger Request Validator library.
 */
public class OpenApiValidatorIntegrationTest {

    @Test
    public void testValidRequestSucceeds() throws Exception {
        CamelContext context = createCamelContext();
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest().clientRequestValidation(true)
                            .openApi().specification("petstore-v3.json").missingOperation("ignore");

                    from("direct:updatePet")
                            .setBody().constant("{\"name\": \"tiger\", \"photoUrls\": [\"img.jpg\"]}");
                }
            });
            context.start();

            given().port(server.getPort())
                    .contentType("application/json")
                    .body("{\"name\": \"tiger\", \"photoUrls\": [\"img.jpg\"]}")
                    .when()
                    .put("/api/v3/pet")
                    .then()
                    .statusCode(200);
        } finally {
            context.stop();
        }
    }

    @Test
    public void testMissingRequiredBodyReturns400() throws Exception {
        CamelContext context = createCamelContext();
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest().clientRequestValidation(true)
                            .openApi().specification("petstore-v3.json").missingOperation("ignore");

                    from("direct:updatePet")
                            .setBody().constant("should not reach here");
                }
            });
            context.start();

            given().port(server.getPort())
                    .contentType("application/json")
                    .when()
                    .put("/api/v3/pet")
                    .then()
                    .statusCode(400)
                    .body(containsString("A request body is required but none found"));
        } finally {
            context.stop();
        }
    }

    @Test
    public void testInvalidBodySchemaReturns400() throws Exception {
        CamelContext context = createCamelContext();
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest().clientRequestValidation(true)
                            .openApi().specification("petstore-v3.json").missingOperation("ignore");

                    from("direct:updatePet")
                            .setBody().constant("should not reach here");
                }
            });
            context.start();

            given().port(server.getPort())
                    .contentType("application/json")
                    .body("{\"name\": \"tiger\"}")
                    .when()
                    .put("/api/v3/pet")
                    .then()
                    .statusCode(400)
                    .body(containsString("photoUrls"));
        } finally {
            context.stop();
        }
    }

    /**
     * CAMEL-28984: the report is text, or JSON when the client accepts it, and has the Content-Type of what it is.
     */
    @Test
    public void testContentTypeOfTheReport() throws Exception {
        CamelContext context = createCamelContext();
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest().clientRequestValidation(true)
                            .openApi().specification("petstore-v3.json").missingOperation("ignore");

                    from("direct:updatePet")
                            .setBody().constant("should not reach here");
                }
            });
            context.start();

            given().port(server.getPort())
                    .contentType("application/json")
                    .body("{\"name\": \"tiger\"}")
                    .when()
                    .put("/api/v3/pet")
                    .then()
                    .statusCode(400)
                    .contentType("text/plain")
                    .body(containsString("Validation failed."));

            given().port(server.getPort())
                    .contentType("application/json")
                    .accept("application/json")
                    .body("{\"name\": \"tiger\"}")
                    .when()
                    .put("/api/v3/pet")
                    .then()
                    .statusCode(400)
                    .contentType("application/json")
                    .body("messages[0].key", containsString("validation.request.body.schema"));
        } finally {
            context.stop();
        }
    }

    /**
     * CAMEL-28984: one bean in the registry gives all the refused requests the error format of the API. This is the
     * example of the user manual.
     */
    @Test
    public void testCustomErrorFormat() throws Exception {
        CamelContext context = createCamelContext();
        try {
            context.getRegistry().bind("apiErrors", new ApiErrors());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest().clientRequestValidation(true)
                            .openApi().specification("petstore-v3.json").missingOperation("ignore")
                            .unmatchedRequestHandling("camel");

                    from("direct:updatePet")
                            .setBody().constant("{\"name\": \"tiger\", \"photoUrls\": [\"img.jpg\"]}");
                }
            });
            context.start();

            given().port(server.getPort())
                    .contentType("application/json")
                    .body("{\"name\": \"tiger\"}")
                    .when()
                    .put("/api/v3/pet")
                    .then()
                    .statusCode(400)
                    .contentType("application/problem+json")
                    .body(containsString("\"title\":\"The request is not valid\""))
                    .body(containsString("photoUrls"));

            given().port(server.getPort())
                    .when()
                    .get("/api/v3/unknown")
                    .then()
                    .statusCode(404)
                    .contentType("application/problem+json")
                    .body(containsString("\"title\":\"There is no such resource\""));

            given().port(server.getPort())
                    .contentType("application/json")
                    .body("{\"name\": \"tiger\", \"photoUrls\": [\"img.jpg\"]}")
                    .when()
                    .put("/api/v3/pet")
                    .then()
                    .statusCode(200)
                    .body(containsString("tiger"));
        } finally {
            context.stop();
        }
    }

    /**
     * CAMEL-28987: the templates of the rest configuration answer what the validator refuses, and what is not in the
     * specification.
     */
    @Test
    public void testClientErrorTemplates() throws Exception {
        CamelContext context = createCamelContext();
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    restConfiguration().clientRequestValidation(true)
                            .clientError(400,
                                    "{\"code\": \"INVALID\", \"details\": ${toJson(${variable.CamelRestErrorReasons})}}")
                            .clientError("default", "{\"code\": \"E${variable.CamelRestErrorStatus}\"}");
                    rest().openApi().specification("petstore-v3.json").missingOperation("ignore")
                            .unmatchedRequestHandling("camel");

                    from("direct:updatePet")
                            .setBody().constant("should not reach here");
                }
            });
            context.start();

            // two reasons: photoUrls is missing, and the name is not a text (the report is the same for any Accept)
            for (String accept : List.of("application/json", "*/*")) {
                given().port(server.getPort())
                        .contentType("application/json")
                        .accept(accept)
                        .body("{\"name\": 5}")
                        .when()
                        .put("/api/v3/pet")
                        .then()
                        .statusCode(400)
                        .contentType("application/json")
                        .body("code", equalTo("INVALID"))
                        .body("details", hasSize(2))
                        .body("details", hasItem(containsString("photoUrls")));
            }

            given().port(server.getPort())
                    .contentType("application/json")
                    .body("{\"name\": ")
                    .when()
                    .put("/api/v3/pet")
                    .then()
                    .statusCode(400)
                    .body("details", hasItem(startsWith("Unable to parse JSON - Unexpected end-of-input")))
                    .body(not(containsString("Source")));

            given().port(server.getPort())
                    .contentType("application/json")
                    .body("{}")
                    .when()
                    .post("/api/v3/unknown")
                    .then()
                    .statusCode(404)
                    .contentType("application/json")
                    .body("code", equalTo("E404"));

            given().port(server.getPort())
                    .when()
                    .patch("/api/v3/pet")
                    .then()
                    .statusCode(405)
                    .header("Allow", containsString("PUT"))
                    .contentType("application/json")
                    .body("code", equalTo("E405"));
        } finally {
            context.stop();
        }
    }

    public static class ApiErrors implements RestClientRequestValidator, RestUnmatchedRequestHandler {

        // the validator that finds the errors
        private final RestClientRequestValidator validator = new OpenApiRestClientRequestValidator();

        @Override
        public ValidationError validate(Exchange exchange, ValidationContext context) {
            ValidationError error = validator.validate(exchange, context);
            if (error == null) {
                return null;
            }
            exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "application/problem+json");
            return new ValidationError(
                    error.statusCode(), problem(error.statusCode(), "The request is not valid", error.body()));
        }

        @Override
        public void handle(Exchange exchange, int statusCode, List<String> allowedMethods) {
            String title = switch (statusCode) {
                case 404 -> "There is no such resource";
                case 405 -> "The method is not allowed";
                default -> "The media type is not supported";
            };
            if (!allowedMethods.isEmpty()) {
                exchange.getMessage().setHeader("Allow", String.join(", ", allowedMethods));
            }
            exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, statusCode);
            exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "application/problem+json");
            exchange.getMessage().setBody(problem(statusCode, title, null));
        }

        private static String problem(int status, String title, String detail) {
            JsonObject json = new JsonObject();
            json.put("status", status);
            json.put("title", title);
            if (detail != null) {
                json.put("detail", detail);
            }
            return json.toJson();
        }
    }

    @Test
    public void testMissingRequiredQueryParamReturns400() throws Exception {
        CamelContext context = createCamelContext();
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest().clientRequestValidation(true)
                            .openApi().specification("petstore-v3.json").missingOperation("ignore");

                    from("direct:findPetsByStatus")
                            .setBody().constant("[]");
                }
            });
            context.start();

            given().port(server.getPort())
                    .when()
                    .get("/api/v3/pet/findByStatus")
                    .then()
                    .statusCode(400)
                    .body(containsString("status"));
        } finally {
            context.stop();
        }
    }

    @Test
    public void testMissingRequiredHeaderReturns400() throws Exception {
        CamelContext context = createCamelContext();
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest().clientRequestValidation(true)
                            .openApi().specification("petstore-v3.json").missingOperation("ignore");

                    from("direct:findPetsByTags")
                            .setBody().constant("[]");
                }
            });
            context.start();

            given().port(server.getPort())
                    .when()
                    .get("/api/v3/pet/findByTags")
                    .then()
                    .statusCode(400)
                    .body(containsString("tags"));
        } finally {
            context.stop();
        }
    }

    @Test
    public void testValidationLevelOverride() throws Exception {
        CamelContext context = createCamelContext();
        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    restConfiguration()
                            .clientRequestValidation(true)
                            .validationLevelProperty("validation.request.body.schema.required", "INFO");

                    rest().openApi().specification("petstore-v3.json").missingOperation("ignore");

                    from("direct:updatePet")
                            .setBody().constant("{\"name\": \"tiger\"}");
                }
            });
            context.start();

            // Body missing required "photoUrls" field, but the validation level for
            // schema.required is downgraded to INFO, so the request passes.
            given().port(server.getPort())
                    .contentType("application/json")
                    .body("{\"name\": \"tiger\"}")
                    .when()
                    .put("/api/v3/pet")
                    .then()
                    .statusCode(200);
        } finally {
            context.stop();
        }
    }

    private VertxPlatformHttpServer server;

    private CamelContext createCamelContext() throws Exception {
        VertxPlatformHttpServerConfiguration conf = new VertxPlatformHttpServerConfiguration();
        conf.setBindPort(0);
        server = new VertxPlatformHttpServer(conf);
        CamelContext context = new DefaultCamelContext();
        context.addService(server);
        return context;
    }
}
