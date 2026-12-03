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
package org.apache.camel.component.rest.openapi;

import java.nio.file.Files;
import java.nio.file.Path;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The boolean schemas of an OpenAPI 3.1 specification, in the model that the endpoint loads and gives to the client
 * request and response validators.
 */
class RestOpenApiBooleanSchemaTest {

    private final CamelContext camelContext = new DefaultCamelContext();

    @Test
    void keepsTheValueOfEachBooleanSchema(@TempDir Path dir) throws Exception {
        // true and false are two schemas that differ only in their value
        Path specification = Files.writeString(dir.resolve("things.yaml"), """
                openapi: 3.1.0
                info:
                  title: Things
                  version: "1.0"
                paths:
                  /things:
                    post:
                      requestBody:
                        content:
                          application/json:
                            schema:
                              type: object
                              properties:
                                open: true
                                closed: false
                      responses:
                        "200":
                          description: OK
                """);

        OpenAPI openApi = RestOpenApiEndpoint.loadSpecificationFrom(camelContext, "file:" + specification);

        Schema<?> body = openApi.getPaths().get("/things").getPost().getRequestBody().getContent().get("application/json")
                .getSchema();
        assertEquals(Boolean.TRUE, body.getProperties().get("open").getBooleanSchemaValue());
        assertEquals(Boolean.FALSE, body.getProperties().get("closed").getBooleanSchemaValue());
    }
}
