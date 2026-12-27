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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.Resource;
import io.quarkiverse.mcp.server.ResourceTemplate;
import io.quarkiverse.mcp.server.ResourceTemplateArg;
import io.quarkiverse.mcp.server.TextResourceContents;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * MCP Resources exposing Camel test infrastructure reference data.
 * <p>
 * These resources provide browseable test-infra service mappings that clients can pull into context when helping users
 * write tests for Camel routes. Each service maps component schemes to their Testcontainers-based test infrastructure
 * classes and Maven dependencies.
 */
@ApplicationScoped
public class TestInfraResources {

    @Inject
    TestInfraData testInfraData;

    /**
     * All available Camel test infrastructure services with their supported component schemes.
     */
    @Resource(uri = "camel://testing/infra-services",
              name = "camel_testing_infra_services",
              title = "Camel Test Infrastructure Services",
              description = "Registry of the Camel test infrastructure services (most of them Testcontainers-based) "
                            + "including Kafka, Artemis (JMS), MongoDB, PostgreSQL, Redis, RabbitMQ, FTP, and more. "
                            + "Each service lists its supported component schemes, service class, factory class (if any), "
                            + "the expression that creates it with its imports, and Maven artifact ID.",
              mimeType = "application/json")
    public TextResourceContents infraServices() {
        JsonObject result = new JsonObject();

        // Group schemes by unique service (reverse the map)
        Map<TestInfraData.TestInfraInfo, List<String>> serviceToSchemes = new LinkedHashMap<>();
        for (Map.Entry<String, TestInfraData.TestInfraInfo> entry : testInfraData.getTestInfraMap().entrySet()) {
            serviceToSchemes
                    .computeIfAbsent(entry.getValue(), k -> new ArrayList<>())
                    .add(entry.getKey());
        }

        JsonArray services = new JsonArray();
        for (Map.Entry<TestInfraData.TestInfraInfo, List<String>> entry : serviceToSchemes.entrySet()) {
            TestInfraData.TestInfraInfo info = entry.getKey();
            JsonObject serviceJson = new JsonObject();
            putService(serviceJson, info);

            JsonArray schemesJson = new JsonArray();
            for (String scheme : entry.getValue()) {
                schemesJson.add(scheme);
            }
            serviceJson.put("schemes", schemesJson);

            services.add(serviceJson);
        }

        result.put("services", services);
        result.put("totalServices", services.size());
        result.put("totalSchemes", testInfraData.getTestInfraMap().size());

        return new TextResourceContents("camel://testing/infra-services", result.toJson(), "application/json");
    }

    /**
     * Test infrastructure detail for a specific component scheme.
     */
    @ResourceTemplate(uriTemplate = "camel://testing/infra-service/{scheme}",
                      name = "camel_testing_infra_service_detail",
                      title = "Test Infrastructure Service Detail",
                      description = "Test infrastructure detail for a specific Camel component scheme including "
                                    + "the service class, factory class (if any), Maven artifact ID, "
                                    + "and a usage snippet with @RegisterExtension and its imports.",
                      mimeType = "application/json")
    public TextResourceContents infraServiceDetail(
            @ResourceTemplateArg(name = "scheme") String scheme) {

        String uri = "camel://testing/infra-service/" + scheme;

        TestInfraData.TestInfraInfo info = testInfraData.getTestInfra(scheme);
        if (info == null) {
            JsonObject result = new JsonObject();
            result.put("scheme", scheme);
            result.put("found", false);
            result.put("message", "No test infrastructure service is available for scheme '" + scheme + "'. "
                                  + "Use the camel://testing/infra-services resource to see all supported schemes.");
            return new TextResourceContents(uri, result.toJson(), "application/json");
        }

        JsonObject result = new JsonObject();
        result.put("scheme", scheme);
        result.put("found", true);
        putService(result, info);

        // Usage snippet
        String snippet = "@RegisterExtension\n"
                         + "static " + info.serviceClass() + " service = " + info.creation() + ";";
        result.put("usageSnippet", snippet);

        // Maven dependency
        result.put("mavenDependency",
                "<dependency>\n"
                                      + "    <groupId>org.apache.camel</groupId>\n"
                                      + "    <artifactId>" + info.artifactId() + "</artifactId>\n"
                                      + "    <scope>test</scope>\n"
                                      + "</dependency>");

        return new TextResourceContents(uri, result.toJson(), "application/json");
    }

    private static void putService(JsonObject json, TestInfraData.TestInfraInfo info) {
        json.put("serviceClass", info.serviceClass());
        if (info.factoryClass() != null) {
            json.put("factoryClass", info.factoryClass());
        }
        json.put("creation", info.creation());
        JsonArray imports = new JsonArray();
        imports.addAll(info.imports());
        json.put("imports", imports);
        json.put("artifactId", info.artifactId());
        json.put("package", info.packageName());
    }
}
