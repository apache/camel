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
package org.apache.camel.impl.console;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.apache.camel.spi.BacklogErrorEventMessage;
import org.apache.camel.spi.ErrorRegistry;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "errors", displayName = "Error Registry",
            description = "The routing errors captured by the error registry (when enabled), most recent first, with the exception, route, node, endpoint, message history and message data")
public class ErrorRegistryConsole extends AbstractDevConsole {

    public record Response(
            @Metadata(description = "Whether the error registry is enabled") boolean enabled,
            @Metadata(description = "Number of errors in the registry (before the filters of this call)") int size,
            @Metadata(description = "Maximum number of errors the registry keeps; the oldest are removed beyond it") int maximumEntries,
            @Metadata(description = "How long an error stays in the registry, as an ISO-8601 duration such as PT1H; PT0S means the errors do not expire") String timeToLive,
            @Metadata(description = "Whether exchanges cut off by a route stop, a route reload or a CamelContext stop are also captured") boolean includeRouteStopping,
            @Metadata(description = "The captured errors that match the filters, most recent first; their fields depend on the error message implementation") List<Map<String, Object>> errors) {
    }

    /**
     * Only the errors of the route with this route ID
     */
    @Metadata(label = "query", description = "Only the errors of the route with this route ID", javaType = "java.lang.String")
    public static final String ROUTE_ID = "routeId";

    /**
     * Maximum number of errors to return; unset or 0 returns all
     */
    @Metadata(label = "query", description = "Maximum number of errors to return; unset or 0 returns all",
              javaType = "java.lang.Integer")
    public static final String LIMIT = "limit";

    /**
     * Whether to include the stack trace of each exception
     */
    @Metadata(label = "query", description = "Whether to include the stack trace of each exception",
              javaType = "java.lang.Boolean",
              defaultValue = "false")
    public static final String STACK_TRACE = "stackTrace";

    /**
     * Only the errors whose exception class name contains this text (case insensitive)
     */
    @Metadata(label = "query", description = "Only the errors whose exception class name contains this text (case insensitive)",
              javaType = "java.lang.String")
    public static final String EXCEPTION = "exception";

    /**
     * Only the errors captured within this time before now, as a duration such as 60s, 5m or 1h (a plain number is
     * milliseconds)
     */
    @Metadata(label = "query",
              description = "Only the errors captured within this time before now, as a duration such as 60s, 5m or 1h (a plain number is milliseconds)",
              javaType = "java.lang.String")
    public static final String AGO = "ago";

    /**
     * Only the errors that an error handler handled (true) or that failed the exchange (false)
     */
    @Metadata(label = "query",
              description = "Only the errors that an error handler handled (true) or that failed the exchange (false)",
              javaType = "java.lang.Boolean")
    public static final String HANDLED = "handled";

    public ErrorRegistryConsole() {
        super("camel", "errors", "Error Registry",
              "The routing errors captured by the error registry (when enabled), most recent first, with the exception, route, node, endpoint, message history and message data");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        boolean includeStackTrace = optionBoolean(options, STACK_TRACE, false);

        StringBuilder sb = new StringBuilder();

        ErrorRegistry registry = getCamelContext().getErrorRegistry();
        sb.append(String.format("%n    Enabled: %s", registry.isEnabled()));
        sb.append(String.format("%n    Size: %s", registry.size()));
        sb.append(String.format("%n    Include Route Stopping: %s", registry.isIncludeRouteStopping()));

        List<BacklogErrorEventMessage> entries = fetchAndFilter(registry, options);

        for (BacklogErrorEventMessage entry : entries) {
            sb.append(String.format("%n    %s (route: %s, node: %s, endpoint: %s, handled: %s)",
                    entry.getExchangeId(), entry.getRouteId(), entry.getToNode(), entry.getEndpointUri(),
                    entry.isHandled()));
            if (entry.getLocation() != null) {
                sb.append(String.format("%n      Source: %s", entry.getLocation()));
            }
            sb.append(String.format("%n      Exception: %s - %s",
                    entry.getExceptionType(), entry.getExceptionMessage()));
            sb.append(String.format("%n      Timestamp: %s, Thread: %s",
                    entry.getTimestamp(), entry.getProcessingThreadName()));
            if (entry.getRepeatCount() > 1) {
                sb.append(String.format("%n      Repeated: %s times (first: %s, last: %s)",
                        entry.getRepeatCount(), entry.getRepeatFirstTimestamp(), entry.getRepeatLastTimestamp()));
            }
            if (entry.getMessageHistory() != null) {
                sb.append(String.format("%n      Message History:"));
                for (String step : entry.getMessageHistory()) {
                    sb.append(String.format("%n        %s", step));
                }
            }
            if (includeStackTrace) {
                sb.append(String.format("%n      Stack Trace:"));
                for (StackTraceElement ste : entry.getException().getStackTrace()) {
                    sb.append(String.format("%n        %s", ste));
                }
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        boolean includeStackTrace = optionBoolean(options, STACK_TRACE, false);

        ErrorRegistry registry = getCamelContext().getErrorRegistry();
        List<BacklogErrorEventMessage> entries = fetchAndFilter(registry, options);

        List<Map<String, Object>> errors = new ArrayList<>();
        for (BacklogErrorEventMessage entry : entries) {
            JsonObject jo = (JsonObject) entry.asJSon();
            if (!includeStackTrace) {
                // remove stack trace from the exception sub-object to keep output concise
                Object ex = jo.get("exception");
                if (ex instanceof JsonObject exObj) {
                    exObj.remove("stackTrace");
                }
            }
            errors.add(jo);
        }

        Response response = new Response(
                registry.isEnabled(), registry.size(), registry.getMaximumEntries(), registry.getTimeToLive().toString(),
                registry.isIncludeRouteStopping(), errors);
        return JsonRecordSupport.toJsonObject(response);
    }

    private List<BacklogErrorEventMessage> fetchAndFilter(ErrorRegistry registry, Map<String, Object> options) {
        String routeId = optionString(options, ROUTE_ID);
        String exceptionFilter = optionString(options, EXCEPTION);
        String agoFilter = optionString(options, AGO);
        Boolean handledFilter = optionBoolean(options, HANDLED);
        int max = optionInt(options, LIMIT, Integer.MAX_VALUE);

        // fetch all entries (route-scoped if requested), apply filters, then limit
        Collection<BacklogErrorEventMessage> all;
        if (routeId != null) {
            all = registry.forRoute(routeId).browse();
        } else {
            all = registry.browse();
        }

        long agoCutoff = -1;
        if (agoFilter != null) {
            try {
                long millis = TimeUtils.toMilliSeconds(agoFilter);
                agoCutoff = System.currentTimeMillis() - millis;
            } catch (Exception e) {
                // ignore invalid ago value
            }
        }

        List<BacklogErrorEventMessage> result = new ArrayList<>();
        for (BacklogErrorEventMessage entry : all) {
            if (agoCutoff > 0 && entry.getTimestamp() < agoCutoff) {
                continue;
            }
            if (exceptionFilter != null
                    && !entry.getExceptionType().toLowerCase().contains(exceptionFilter.toLowerCase())) {
                continue;
            }
            if (handledFilter != null && entry.isHandled() != handledFilter) {
                continue;
            }
            result.add(entry);
            if (max > 0 && max < Integer.MAX_VALUE && result.size() >= max) {
                break;
            }
        }
        return result;
    }

    private Boolean optionBoolean(Map<String, Object> options, String key) {
        String val = optionString(options, key);
        return val != null ? Boolean.parseBoolean(val) : null;
    }
}
