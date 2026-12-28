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
package org.apache.camel.dsl.jbang.core.common.genai;

import java.util.Map;

import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonObject;

/**
 * A span of the span dump of a running integration (the OpenTelemetry dev console, {@code camel cmd span} and the
 * {@code get_spans} tool), as the Camel TUI and the MCP server read it.
 *
 * @param attributes the span attributes, {@code null} when there are none
 */
public record SpanEntry(
        String traceId,
        String spanId,
        String parentSpanId,
        String name,
        String kind,
        String status,
        long startEpochNanos,
        long endEpochNanos,
        long durationMs,
        String routeId,
        String processorId,
        String scopeName,
        Map<String, Object> attributes) {

    /** A span of the dump. */
    @SuppressWarnings("unchecked")
    public static SpanEntry fromJson(JsonObject jo) {
        Map<String, Object> attrs = null;
        JsonObject attrsObj = jo.getMap("attributes");
        if (attrsObj != null && !attrsObj.isEmpty()) {
            attrs = attrsObj;
        }
        return new SpanEntry(
                jo.getString("traceId"),
                jo.getString("spanId"),
                jo.getString("parentSpanId"),
                jo.getString("name"),
                jo.getString("kind"),
                jo.getString("status"),
                jo.getLongOrDefault("startEpochNanos", 0),
                jo.getLongOrDefault("endEpochNanos", 0),
                jo.getLongOrDefault("durationMs", 0),
                jo.getString("routeId"),
                jo.getString("processorId"),
                jo.getString("scopeName"),
                attrs);
    }

    public boolean isRoot() {
        return parentSpanId == null || parentSpanId.isEmpty();
    }

    public boolean isError() {
        return "ERROR".equals(status);
    }

    public boolean isCamelSpan() {
        return scopeName == null || "camel".equals(scopeName);
    }

    /**
     * The scheme of the Camel component of a span, or that of the URL for a span that is not of an endpoint;
     * {@code null} when there is none. This is the url.scheme attribute, except with the stable HTTP semantic
     * conventions: there it is the scheme of the HTTP request, and an HTTP client span has none.
     */
    public static String componentScheme(Map<String, Object> attributes) {
        Object scheme = attributes.get("url.scheme");
        Object uri = attributes.get("camel.uri");
        if (uri != null && attributes.containsKey("http.request.method")) {
            scheme = StringHelper.before(uri.toString(), ":");
        }
        return scheme != null ? scheme.toString() : null;
    }
}
