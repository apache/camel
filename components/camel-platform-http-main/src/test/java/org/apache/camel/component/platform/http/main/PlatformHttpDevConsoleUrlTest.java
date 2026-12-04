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
package org.apache.camel.component.platform.http.main;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.main.Main;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The dev consoles print the URLs the endpoints are really reached with: the management endpoints on the port of the
 * management server when it has its own, and the context path of the HTTP server with its leading slash. Users copy
 * these URLs (and the Camel CLI shows them), so a wrong port or a missing slash sends them to a server that does not
 * answer.
 */
class PlatformHttpDevConsoleUrlTest {

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    @RegisterExtension
    AvailablePortFinder.Port managementPort = AvailablePortFinder.find();

    private Main main;

    @AfterEach
    void stopMain() {
        if (main != null) {
            main.stop();
        }
    }

    @Test
    void managementEndpointsOnTheirOwnPort() {
        startMain("camel.management.port", Integer.toString(managementPort.getPort()));

        String server = "http://0.0.0.0:" + port.getPort();
        String managementServer = "http://0.0.0.0:" + managementPort.getPort();

        JsonObject json = callJson("platform-http");
        assertEquals(server, json.getString("server"));
        assertEquals(managementServer, json.getString("managementServer"));
        assertEquals(server + "/hello", url(json, "endpoints", "/hello"));
        assertEquals(managementServer + "/observe/info", url(json, "managementEndpoints", "/observe/info"));

        String text = callText("platform-http");
        assertTrue(text.contains(server + "/hello"), text);
        assertTrue(text.contains(managementServer + "/observe/info"), text);
        assertFalse(text.contains(server + "/observe/info"), text);
    }

    @Test
    void managementEndpointsSharingThePortOfTheHttpServer() {
        startMain("camel.management.port", Integer.toString(port.getPort()));

        String server = "http://0.0.0.0:" + port.getPort();

        JsonObject json = callJson("platform-http");
        assertEquals(server, json.getString("server"));
        assertEquals(server, json.getString("managementServer"));
        assertEquals(server + "/observe/info", url(json, "managementEndpoints", "/observe/info"));
    }

    @Test
    void mainHttpServerKeepsTheSlashOfThePath() {
        startMain("camel.management.port", Integer.toString(managementPort.getPort()),
                "camel.server.path", "/api");

        String server = "http://0.0.0.0:" + port.getPort() + "/api";
        String text = callText("main-http-server");
        assertTrue(text.contains("Server: " + server), text);

        // the endpoints are served below the context path of the server
        JsonObject json = callJson("platform-http");
        assertEquals(server, json.getString("server"));
        assertEquals(server + "/hello", url(json, "endpoints", "/hello"));
    }

    @Test
    void managementServerKeepsItsOwnPath() {
        startMain("camel.management.port", Integer.toString(managementPort.getPort()),
                "camel.management.path", "/mgmt/");

        String managementServer = "http://0.0.0.0:" + managementPort.getPort() + "/mgmt";

        JsonObject json = callJson("platform-http");
        assertEquals(managementServer, json.getString("managementServer"));
        assertEquals(managementServer + "/observe/info", url(json, "managementEndpoints", "/observe/info"));
    }

    @Test
    void rootPathDoesNotEndWithASlash() {
        startMain("camel.management.port", Integer.toString(managementPort.getPort()));

        String text = callText("main-http-server");
        assertTrue(text.matches("(?s)\\s*Server: http://0\\.0\\.0\\.0:" + port.getPort() + "\\R.*"), text);
    }

    private void startMain(String... properties) {
        main = new Main();
        main.configure().addRoutesBuilder(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/hello").setBody(constant("Hello"));
            }
        });
        main.addOverrideProperty("camel.server.enabled", "true");
        main.addOverrideProperty("camel.server.port", Integer.toString(port.getPort()));
        main.addOverrideProperty("camel.management.enabled", "true");
        main.addOverrideProperty("camel.management.infoEnabled", "true");
        for (int i = 0; i < properties.length; i += 2) {
            main.addOverrideProperty(properties[i], properties[i + 1]);
        }
        main.start();
    }

    private DevConsole console(String id) {
        return PluginHelper.getDevConsoleResolver(main.getCamelContext()).resolveDevConsole(id);
    }

    private String callText(String id) {
        return (String) console(id).call(DevConsole.MediaType.TEXT);
    }

    private JsonObject callJson(String id) {
        return (JsonObject) console(id).call(DevConsole.MediaType.JSON);
    }

    private static String url(JsonObject json, String key, String path) {
        JsonArray endpoints = (JsonArray) json.get(key);
        for (Object o : endpoints) {
            JsonObject endpoint = (JsonObject) o;
            if (path.equals(endpoint.getString("path"))) {
                return endpoint.getString("url");
            }
        }
        return null;
    }
}
