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
package org.apache.camel.tooling.model;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CitrusCatalogMapperTest {

    private static final String INDEX = """
            {
              "name": "Citrus 5.1.0",
              "version": "5.1.0",
              "catalogs": {
                "actions": {"name": "actions", "version": "5.1.0", "file": "actions.json"},
                "containers": {"name": "containers", "version": "5.1.0", "file": "containers.json"},
                "endpoints": {"name": "endpoints", "version": "5.1.0", "file": "endpoints.json"},
                "functions": {"name": "functions", "version": "5.1.0", "file": "functions.json"},
                "validationMatcher": {"name": "validationMatcher", "version": "5.1.0", "file": "matchers.json"}
              }
            }
            """;

    private static final String ACTIONS
            = """
                    {
                      "http-sendRequest": {
                        "kind": "testAction",
                        "version": "5.1.0",
                        "name": "http-sendRequest",
                        "group": "http",
                        "module": "citrus-http",
                        "title": "Send HTTP request",
                        "description": "Sends an HTTP request.",
                        "propertiesSchema": {
                          "type": "object",
                          "required": [
                            "client",
                            "mandatoryAdvanced"
                          ],
                          "properties": {
                            "client": {
                              "type": "string",
                              "description": "HTTP client name."
                            },
                            "mandatoryAdvanced": {
                              "type": "string",
                              "description": "Required advanced value.",
                              "$comment": "group:advanced"
                            },
                            "timeout": {
                              "type": "integer",
                              "description": "Request timeout.",
                              "$comment": "group:advanced"
                            }
                          }
                        },
                        "testVariables": [
                          {
                            "name": "CITRUS_HTTP_REPLY",
                            "description": "HTTP reply variable."
                          }
                        ]
                      },
                      "testcontainers:start-kafka": {
                        "kind": "testAction",
                        "version": "5.1.0",
                        "name": "testcontainers:start-kafka",
                        "group": "testcontainers:start",
                        "module": "citrus-testcontainers",
                        "title": "Start Kafka container",
                        "testVariables": [
                          {
                            "name": "CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS"
                          }
                        ]
                      }
                    }
                            """;

    private static final String CONTAINERS = """
            {
              "sequential": {
                "kind": "container",
                "version": "5.1.0",
                "name": "sequential",
                "title": "Sequential container"
              }
            }
            """;

    private static final String ENDPOINTS = """
            {
              "kafka": {
                "kind": "testEndpointGroup",
                "version": "5.1.0",
                "name": "kafka",
                "module": "citrus-kafka",
                "title": "Kafka",
                "description": "Kafka endpoint group."
              },
              "kafka-synchronous": {
                "kind": "testEndpoint",
                "version": "5.1.0",
                "name": "kafka-synchronous",
                "group": "kafka",
                "module": "citrus-kafka",
                "title": "Synchronous Kafka endpoint",
                "description": "Kafka synchronous endpoint description.",
                "propertiesSchema": {
                  "type": "object",
                  "properties": {
                    "topic": {"type": "string", "description": "The Kafka topic."}
                  }
                }
              }
            }
            """;

    private static final String FUNCTIONS = """
            {
              "randomNumber": {
                "kind": "function",
                "version": "5.1.0",
                "name": "randomNumber",
                "module": "citrus-functions",
                "title": "Random number"
              }
            }
            """;

    private static final String MATCHERS = """
            {
              "contains": {
                "kind": "validationMatcher",
                "version": "5.1.0",
                "name": "contains",
                "module": "citrus-validation"
              }
            }
            """;

    @Test
    void readsAggregateFilesNamedByTheIndex() {
        CitrusCatalogModel model = CitrusCatalogMapper.generateCitrusCatalogModel("5.1.0", INDEX,
                file -> Map.of("actions.json", ACTIONS, "containers.json", CONTAINERS, "endpoints.json", ENDPOINTS,
                        "functions.json", FUNCTIONS, "matchers.json", MATCHERS).get(file));

        assertThat(model.getVersion()).isEqualTo("5.1.0");
        assertThat(model.getActions()).containsKey("http:sendRequest");
        assertThat(model.getContainers()).containsKey("sequential");
        assertThat(model.getActions()).containsKey("testcontainers:start:kafka");
        assertThat(model.getActions().get("testcontainers:start:kafka").isTestVariablesDefined()).isTrue();
        assertThat(model.getActions().get("testcontainers:start:kafka").getTestVariables())
                .extracting(CitrusCatalogVariableModel::getName)
                .containsExactly("CITRUS_TESTCONTAINERS_KAFKA_BOOTSTRAP_SERVERS");
        assertThat(model.getEndpoints()).containsKeys("kafka", "kafka:synchronous");
        assertThat(model.getFunctions()).containsKey("randomNumber");
        assertThat(model.getValidationMatchers()).containsKey("contains");
        assertThat(model.getEndpoints().get("kafka").getDescription()).isEqualTo("Kafka endpoint group.");
        assertThat(model.getEndpoints().get("kafka:synchronous").getDescription())
                .isEqualTo("Kafka synchronous endpoint description.");
        assertThat(model.getFunctions().get("randomNumber").isTestVariablesDefined()).isFalse();

        CitrusCatalogItemModel action = model.getActions().get("http:sendRequest");
        assertThat(action.getTitle()).isEqualTo("Send HTTP request");
        assertThat(action.getModule()).isEqualTo("citrus-http");
        assertThat(action.getOptions()).extracting(CitrusCatalogOptionModel::getName)
                .contains("client", "mandatoryAdvanced", "timeout");
        assertThat(action.getOptions().stream().filter(option -> "client".equals(option.getName()))
                .findFirst().orElseThrow().isRequired()).isTrue();
        assertThat(action.getOptions().stream().filter(option -> "timeout".equals(option.getName()))
                .findFirst().orElseThrow().isAdvanced()).isTrue();
        assertThat(action.isTestVariablesDefined()).isTrue();
        assertThat(action.getTestVariables()).extracting(CitrusCatalogVariableModel::getName)
                .containsExactly("CITRUS_HTTP_REPLY");
    }

    @Test
    void readsTheOptionsOfNestedObjectsAndArrayItems() {
        String index = """
                {"version":"5.1.0","catalogs":{"actions":{"file":"actions.json"}}}
                """;
        String actions = """
                {
                  "http-sendRequest": {
                    "kind": "testAction",
                    "version": "5.1.0",
                    "name": "http-sendRequest",
                    "group": "http",
                    "propertiesSchema": {
                      "type": "object",
                      "required": ["headers"],
                      "properties": {
                        "headers": {
                          "type": "array",
                          "description": "HTTP headers.",
                          "items": {
                            "type": "object",
                            "required": ["name"],
                            "properties": {
                              "name": {"type": "string", "description": "Header name."},
                              "value": {"type": "string", "description": "Header value."}
                            }
                          }
                        },
                        "body": {
                          "type": "object",
                          "description": "Request body.",
                          "properties": {
                            "data": {"type": "string", "description": "Body text."}
                          }
                        },
                        "timeout": {
                          "type": "integer",
                          "$comment": "group:advanced"
                        }
                      }
                    }
                  }
                }
                """;
        CitrusCatalogModel model = CitrusCatalogMapper.generateCitrusCatalogModel("5.1.0", index,
                file -> "actions.json".equals(file) ? actions : null);

        List<CitrusCatalogOptionModel> options = model.getActions().get("http:sendRequest").getOptions();
        assertThat(options).extracting(CitrusCatalogOptionModel::getName).containsExactly("headers", "body", "timeout");
        CitrusCatalogOptionModel headers = options.get(0);
        assertThat(headers.getType()).isEqualTo("array");
        assertThat(headers.isRequired()).isTrue();
        assertThat(headers.getOptions()).extracting(CitrusCatalogOptionModel::getName).containsExactly("name", "value");
        assertThat(headers.getOptions().get(0).isRequired()).isTrue();
        assertThat(headers.getOptions().get(1).getDescription()).isEqualTo("Header value.");
        assertThat(options.get(1).getOptions()).extracting(CitrusCatalogOptionModel::getName).containsExactly("data");
        assertThat(options.get(2).isAdvanced()).isTrue();
    }

    @Test
    void rejectsAnIndexWithoutCatalogs() {
        assertThatThrownBy(() -> CitrusCatalogMapper.generateCitrusCatalogModel("5.1.0", "{\"version\":\"5.1.0\"}",
                file -> "{}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has no catalogs");
    }

    @Test
    void unknownCatalogKindsReturnAnEmptyMap() {
        assertThat(new CitrusCatalogModel().getCatalog("not-a-catalog")).isEmpty();
    }
}
