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
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.rest.RestBindingMode;
import org.apache.camel.model.rest.RestParamType;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

public class VertxInvalidJSonClientRequestValidationTest {
    @Test
    public void testInvalidJSon() throws Exception {
        final CamelContext context = VertxPlatformHttpEngineTest.createCamelContext();

        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() throws Exception {
                    restConfiguration()
                            .bindingMode(RestBindingMode.json)
                            // turn on request validation
                            .clientRequestValidation(true);

                    // use the rest DSL to define the rest services
                    rest("/users/").post("{id}/update2")
                            .consumes("application/json").produces("application/json")
                            .to("direct:update");
                    from("direct:update").setBody(constant("{ \"status\": \"ok\"}"));
                }
            });

            VertxPlatformHttpEngineTest.startCamelContext(context);

            given()
                    .when()
                    .contentType("application/json")
                    .body("{\"name\": \"Donald\"") // the body is invalid as the ending } is missing
                    .post("/users/123/update2")
                    .then()
                    .statusCode(400)
                    .contentType("text/plain")
                    .body(equalTo("Invalid JSon payload."));
        } finally {
            context.stop();
        }
    }

    /**
     * CAMEL-28984: the answer to a refused request has the Content-Type of its own body, not the one of the request.
     */
    @Test
    public void testContentTypeOfARefusedRequest() throws Exception {
        final CamelContext context = VertxPlatformHttpEngineTest.createCamelContext();

        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() throws Exception {
                    restConfiguration().clientRequestValidation(true).clientResponseValidation(true);

                    rest("/users/").post("{id}/update")
                            .consumes("application/json").produces("application/json")
                            .param().name("kind").type(RestParamType.query).required(true).endParam()
                            .to("direct:update");
                    from("direct:update").setBody(constant("not json"))
                            .setHeader(Exchange.CONTENT_TYPE, constant("application/json"));
                }
            });

            VertxPlatformHttpEngineTest.startCamelContext(context);

            given().contentType("application/json").body("{}").post("/users/123/update")
                    .then().statusCode(400).contentType("text/plain")
                    .body(equalTo("Some of the required query parameters are missing."));

            given().contentType("application/json").body("{\"name\": ").post("/users/123/update?kind=a")
                    .then().statusCode(400).contentType("text/plain")
                    .body(equalTo("Invalid JSon payload."));

            // the answer of the route is refused
            given().contentType("application/json").body("{}").post("/users/123/update?kind=a")
                    .then().statusCode(500).contentType("text/plain")
                    .body(equalTo("Invalid response JSon payload."));
        } finally {
            context.stop();
        }
    }

}
