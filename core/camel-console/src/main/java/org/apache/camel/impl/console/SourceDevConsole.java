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

import java.io.LineNumberReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.apache.camel.Exchange;
import org.apache.camel.Route;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.api.management.mbean.ManagedRouteMBean;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "source", description = "Shows the source file each route was loaded from, with line numbers")
public class SourceDevConsole extends AbstractDevConsole {

    /**
     * Only include the routes whose route id, endpoint URI, source location or source file name matches this pattern
     * (exact, wildcard such as foo* or regular expression)
     */
    @Metadata(label = "query",
              description = "Only include the routes whose route id, endpoint URI, source location or source file name matches this pattern (exact, wildcard such as foo* or regular expression)",
              javaType = "java.lang.String")
    public static final String FILTER = "filter";

    /**
     * Maximum number of routes to show
     */
    @Metadata(label = "query", description = "Maximum number of routes to show",
              javaType = "java.lang.Integer")
    public static final String LIMIT = "limit";

    public record CodeLine(
            @Metadata(description = "The line number") int line,
            @Metadata(description = "The source code line") String code,
            @Metadata(description = "Whether this is the line where the route starts (only present when true)") Boolean match) {
    }

    public record SourceEntry(
            @Metadata(description = "The route ID") String routeId,
            @Metadata(description = "The route's endpoint URI") String from,
            @Metadata(description = "The source location (only present when known)") String source,
            @Metadata(description = "The lines of the source file the route was loaded from (only present when the file can be read)") List<CodeLine> code) {
    }

    public record Response(@Metadata(description = "The routes") List<SourceEntry> routes) {
    }

    public SourceDevConsole() {
        super("camel", "source", "Source", "Shows the source file each route was loaded from, with line numbers");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        final StringBuilder sb = new StringBuilder();
        Function<ManagedRouteMBean, Object> task = mrb -> {
            String loc = mrb.getSourceLocation();
            if (loc != null) {
                loc = LoggerHelper.stripSourceLocationLineNumber(loc);
                StringBuilder code = new StringBuilder();
                try {
                    Resource resource = PluginHelper.getResourceLoader(getCamelContext()).resolveResource(loc);
                    if (resource != null) {
                        if (!sb.isEmpty()) {
                            sb.append("\n");
                        }

                        LineNumberReader reader = new LineNumberReader(resource.getReader());
                        int i = 0;
                        String t;
                        do {
                            t = reader.readLine();
                            if (t != null) {
                                i++;
                                code.append(String.format("%n    #%s %s", i, t));
                            }
                        } while (t != null);
                        IOHelper.close(reader);
                    }
                } catch (Exception e) {
                    // ignore
                }
                sb.append(String.format("    Id: %s", mrb.getRouteId()));
                if (mrb.getSourceLocation() != null) {
                    sb.append(String.format("%n    Source: %s", mrb.getSourceLocation()));
                }
                if (!code.isEmpty()) {
                    sb.append("\n");
                    sb.append(code);
                    sb.append("\n\n");
                }
            }
            sb.append("\n");
            return null;
        };
        doCall(options, task);
        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        final List<SourceEntry> list = new ArrayList<>();

        Function<ManagedRouteMBean, Object> task = mrb -> {
            String loc = mrb.getSourceLocation();
            JsonArray code = ConsoleHelper.loadSourceAsJson(getCamelContext(), loc);
            list.add(new SourceEntry(mrb.getRouteId(), mrb.getEndpointUri(), loc, toCodeLines(code)));
            return null;
        };
        doCall(options, task);

        Response response = new Response(list);
        return JsonRecordSupport.toJsonObject(response);
    }

    private static List<CodeLine> toCodeLines(JsonArray code) {
        // the source is loaded as an empty array when it cannot be resolved, and then there is no code to show
        if (code == null || code.isEmpty()) {
            return null;
        }
        List<CodeLine> lines = new ArrayList<>();
        for (Object o : code) {
            JsonObject jo = (JsonObject) o;
            Boolean match = jo.getBoolean("match");
            lines.add(new CodeLine(jo.getInteger("line"), jo.getString("code"), match));
        }
        return lines;
    }

    protected void doCall(Map<String, Object> options, Function<ManagedRouteMBean, Object> task) {
        String path = optionString(options, Exchange.HTTP_PATH);
        String subPath = path != null ? StringHelper.after(path, "/") : null;
        String filter = optionString(options, FILTER);
        final int max = optionInt(options, LIMIT, Integer.MAX_VALUE);

        ManagedCamelContext mcc = getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
        if (mcc != null) {
            List<Route> routes = getCamelContext().getRoutes();
            routes.sort((o1, o2) -> o1.getRouteId().compareToIgnoreCase(o2.getRouteId()));
            routes.stream()
                    .map(route -> mcc.getManagedRoute(route.getRouteId()))
                    .filter(Objects::nonNull)
                    .filter(r -> accept(r, filter))
                    .filter(r -> accept(r, subPath))
                    .sorted(SourceDevConsole::sort)
                    .limit(max)
                    .forEach(task::apply);
        }
    }

    private static boolean accept(ManagedRouteMBean mrb, String filter) {
        if (filter == null || filter.isBlank()) {
            return true;
        }

        String onlyName = LoggerHelper.sourceNameOnly(mrb.getSourceLocation());
        return PatternHelper.matchPattern(mrb.getRouteId(), filter)
                || PatternHelper.matchPattern(mrb.getEndpointUri(), filter)
                || PatternHelper.matchPattern(mrb.getSourceLocationShort(), filter)
                || PatternHelper.matchPattern(onlyName, filter);
    }

    private static int sort(ManagedRouteMBean o1, ManagedRouteMBean o2) {
        // sort by id
        return o1.getRouteId().compareTo(o2.getRouteId());
    }

}
