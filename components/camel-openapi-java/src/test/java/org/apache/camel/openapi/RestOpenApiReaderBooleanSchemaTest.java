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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.swagger.v3.oas.models.OpenAPI;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.rest.RestDefinition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The boolean schemas of an OpenAPI 3.1 contract-first openApi element, in the contract served as api-doc.
 */
class RestOpenApiReaderBooleanSchemaTest {

    private final CamelContext context = new DefaultCamelContext();

    @BeforeEach
    void start() {
        context.start();
    }

    @AfterEach
    void stop() {
        context.stop();
    }

    @Test
    void servesTheValueOfEachBooleanSchema(@TempDir Path dir) throws Exception {
        // true and false are two schemas that differ only in their value
        Path contract = Files.writeString(dir.resolve("things.yaml"), """
                openapi: 3.1.0
                info:
                  title: Things
                  version: "1.0"
                servers:
                  - url: http://localhost:8080/api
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
        RestDefinition rest = new RestDefinition();
        rest.openApi("file:" + contract);
        BeanConfig config = new BeanConfig();
        config.setVersion("3.1.0");

        OpenAPI openApi = new RestOpenApiReader().read(context, List.of(rest), config, context.getName(),
                context.getClassResolver());
        String json = RestOpenApiSupport.getJsonFromOpenAPIAsString(openApi, config).replaceAll("\\s+", " ");

        assertTrue(json.contains("\"properties\" : { \"open\" : true, \"closed\" : false }"), json);
    }
}
