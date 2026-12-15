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
package org.apache.camel.component.platform.http;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "platform-http", displayName = "Platform HTTP",
            description = "Lists the HTTP endpoints of the platform-http component with their verbs and media types, and the HTTP management endpoints")
public class PlatformHttpConsole extends AbstractDevConsole {

    public record EndpointEntry(
            @Metadata(description = "The full endpoint URL") String url,
            @Metadata(description = "The endpoint path") String path,
            @Metadata(description = "The HTTP verbs (only present when configured)") String verbs,
            @Metadata(description = "The consumed media types (only present when configured)") String consumes,
            @Metadata(description = "The produced media types (only present when configured)") String produces) {
    }

    public record Response(
            @Metadata(description = "The base URL of the endpoints: scheme, bind host, port and context path of the server when known, otherwise http://0.0.0.0 with the port of the engine (only present when the platform-http component exists)") String server,
            @Metadata(description = "The base URL of the server of the management endpoints, which can differ from the server"
                                    + " when they have their own port (only present when there are management endpoints)") String managementServer,
            @Metadata(description = "The registered HTTP endpoints (only present when there are any)") List<EndpointEntry> endpoints,
            @Metadata(description = "The registered HTTP management endpoints, such as health and info (only present when there are any)") List<EndpointEntry> managementEndpoints) {
    }

    public PlatformHttpConsole() {
        super("camel", "platform-http", "Platform HTTP",
              "Lists the HTTP endpoints of the platform-http component with their verbs and media types, and the HTTP management endpoints");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        // do not auto-create as during bootstrap then this component in Spring Boot may
        // currently be creating which can lead to a dead-lock in Spring Boot
        PlatformHttpComponent http = (PlatformHttpComponent) getCamelContext().hasComponent("platform-http");
        if (http != null) {
            String server = serverUrl(http);
            sb.append("Endpoints:\n");
            appendEndpoints(sb, server, http.getHttpEndpoints());
            sb.append("\nManagement Endpoints:\n");
            appendEndpoints(sb, managementServerUrl(http, server), http.getHttpManagementEndpoints());
        }

        return sb.toString();
    }

    private static void appendEndpoints(StringBuilder sb, String server, Set<HttpEndpointModel> models) {
        for (HttpEndpointModel model : models) {
            if (model.getVerbs() != null) {
                sb.append(String.format("    %s%s (%s)%n", server, model.getUri(), model.getVerbs()));
            } else {
                sb.append(String.format("    %s%s%n", server, model.getUri()));
            }
        }
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String server = null;
        String managementServer = null;
        List<EndpointEntry> endpoints = null;
        List<EndpointEntry> managementEndpoints = null;

        // do not auto-create as during bootstrap then this component in Spring Boot may
        // currently be creating which can lead to a dead-lock in Spring Boot
        PlatformHttpComponent http = (PlatformHttpComponent) getCamelContext().hasComponent("platform-http");
        if (http != null) {
            server = serverUrl(http);

            List<EndpointEntry> list = buildEndpointList(http, server, false);
            endpoints = list.isEmpty() ? null : list;
            String base = managementServerUrl(http, server);
            list = buildEndpointList(http, base, true);
            if (!list.isEmpty()) {
                managementEndpoints = list;
                managementServer = base;
            }
        }

        Response response = new Response(server, managementServer, endpoints, managementEndpoints);
        return JsonRecordSupport.toJsonObject(response);
    }

    /**
     * The base URL of the server of the http endpoints: as told by the HTTP server (camel-platform-http-main), or else
     * from the scheme and port of the engine (such as with Spring Boot or Quarkus).
     */
    private static String serverUrl(PlatformHttpComponent http) {
        if (http.getServerUrl() != null) {
            return http.getServerUrl();
        }
        String server = http.getEngine().getScheme() + "://0.0.0.0";
        int port = http.getEngine().getServerPort();
        if (port > 0) {
            server += ":" + port;
        }
        return server;
    }

    /**
     * The base URL of the server of the http management endpoints, which is the server of the http endpoints unless the
     * management server tells otherwise (such as when it has its own port).
     */
    private static String managementServerUrl(PlatformHttpComponent http, String server) {
        return http.getManagementServerUrl() != null ? http.getManagementServerUrl() : server;
    }

    private static List<EndpointEntry> buildEndpointList(PlatformHttpComponent http, String server, boolean management) {
        Set<HttpEndpointModel> models = management ? http.getHttpManagementEndpoints() : http.getHttpEndpoints();
        List<EndpointEntry> list = new ArrayList<>();
        for (HttpEndpointModel model : models) {
            String uri = model.getUri();
            if (!uri.startsWith("/")) {
                uri = "/" + uri;
            }
            list.add(new EndpointEntry(
                    server + uri, model.getUri(), model.getVerbs(), model.getConsumes(), model.getProduces()));
        }
        return list;
    }
}
