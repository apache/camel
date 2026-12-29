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

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.RestUnmatchedRequestHandler;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

/**
 * CAMEL-29009: a contract-first API without a base path has an HTTP route per operation, as one with a base path.
 */
public class PlatformHttpRestOpenApiBasePathTest {

    private static final String HANDLER = "answered by Camel";

    @ParameterizedTest
    @CsvSource({ "'',''", "/,''", "/api,/api" })
    void requestsThatMatchNoOperationAreAnsweredByTheHttpServer(String basePath, String prefix) throws Exception {
        CamelContext context = createContext(basePath, "platform", false);
        try {
            VertxPlatformHttpEngineTest.startCamelContext(context);

            assertOperations(prefix);
            assertOtherRoutes();
            given().when().get("/").then().statusCode(200).body(equalTo("home"));

            given().when().get(prefix + "/unknown").then().statusCode(404).body(equalTo(notFound()));
            given().when().delete(prefix + "/pets").then().statusCode(405).header("Allow", containsString("POST"));
            given().contentType("text/plain").body("tiger").when().post(prefix + "/pets").then().statusCode(415);
        } finally {
            context.stop();
        }
    }

    @ParameterizedTest
    @CsvSource({ "'',''", "/,''", "/api,/api" })
    void requestsThatMatchNoOperationAreAnsweredByCamel(String basePath, String prefix) throws Exception {
        CamelContext context = createContext(basePath, "camel", false);
        try {
            VertxPlatformHttpEngineTest.startCamelContext(context);

            assertOperations(prefix);
            // a route that starts after the API is not hidden by it
            assertOtherRoutes();

            given().when().get(prefix + "/unknown").then().statusCode(404).body(equalTo(HANDLER));
            given().when().delete(prefix + "/pets").then().statusCode(405).body(equalTo(HANDLER));
            given().contentType("text/plain").body("tiger").when().post(prefix + "/pets").then().statusCode(415)
                    .body(equalTo(HANDLER));
        } finally {
            context.stop();
        }
    }

    @ParameterizedTest
    @CsvSource({ "'','',platform", "/api,/api,platform", "'','',camel", "/api,/api,camel" })
    void aPreflightRequestIsAnsweredWhenCorsIsEnabled(String basePath, String prefix, String unmatched) throws Exception {
        CamelContext context = createContext(basePath, unmatched, true);
        try {
            VertxPlatformHttpEngineTest.startCamelContext(context);

            assertOperations(prefix);
            for (String path : new String[] { "/pets", "/pets/1" }) {
                given().header("Origin", "http://localhost").header("Access-Control-Request-Method", "POST")
                        .when().options(prefix + path)
                        .then().statusCode(204)
                        .header("Access-Control-Allow-Origin", equalTo("*"))
                        .header("Access-Control-Allow-Methods", containsString("POST"));
            }
            given().when().options(prefix + "/unknown").then().statusCode(404);
        } finally {
            context.stop();
        }
    }

    @ParameterizedTest
    @CsvSource({ "'',''", "/api,/api" })
    void theApiAnswersAgainWhenItsRouteIsRestarted(String basePath, String prefix) throws Exception {
        CamelContext context = createContext(basePath, "platform", false);
        try {
            VertxPlatformHttpEngineTest.startCamelContext(context);

            context.getRouteController().stopRoute("api");
            given().when().get(prefix + "/pets").then().statusCode(404);
            given().when().get("/").then().statusCode(200).body(equalTo("home"));

            context.getRouteController().startRoute("api");
            assertOperations(prefix);
            given().when().get("/").then().statusCode(200).body(equalTo("home"));
        } finally {
            context.stop();
        }
    }

    private static void assertOperations(String prefix) {
        given().when().get(prefix + "/pets").then().statusCode(200).body(equalTo("pets"));
        given().when().get(prefix + "/pets/1").then().statusCode(200).body(equalTo("pet 1"));
        given().contentType("application/json").body("{}").when().post(prefix + "/pets").then().statusCode(200)
                .body(equalTo("added"));
        given().when().get(prefix + "/openapi").then().statusCode(200).body(containsString("listPets"));
    }

    private static void assertOtherRoutes() {
        given().when().get("/files/a").then().statusCode(200).body(equalTo("files"));
    }

    /** The answer of the HTTP server to a path that nothing serves. */
    private static String notFound() {
        return given().when().get("/nobody").then().statusCode(404).extract().body().asString();
    }

    private static CamelContext createContext(String basePath, String unmatched, boolean cors) throws Exception {
        CamelContext context = VertxPlatformHttpEngineTest.createCamelContext();
        context.getRegistry().bind("handler", (RestUnmatchedRequestHandler) (exchange, status, allow) -> {
            exchange.getMessage().setHeader("CamelHttpResponseCode", status);
            exchange.getMessage().setBody(HANDLER);
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().enableCORS(cors);

                if ("platform".equals(unmatched)) {
                    // an ordinary route at the root is not the API
                    from("platform-http:/").setBody().constant("home");
                }
                fromF("rest-openapi:classpath:openapi-no-servers.json?apiContextPath=/openapi&unmatchedRequestHandling=%s%s",
                        unmatched, basePath.isEmpty() ? "" : "&basePath=" + basePath)
                        .routeId("api")
                        .log("${header.CamelHttpPath}");
                from("direct:listPets").setBody().constant("pets");
                from("direct:addPet").setBody().constant("added");
                from("direct:getPet").setBody().simple("pet ${header.id}");
                from("platform-http:/files?matchOnUriPrefix=true").setBody().constant("files");
            }
        });
        return context;
    }
}
