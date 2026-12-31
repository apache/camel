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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Route;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.api.management.mbean.ManagedDestinationAware;
import org.apache.camel.api.management.mbean.ManagedRouteMBean;
import org.apache.camel.console.DevConsoleRegistry;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RouteTopologyDumper;
import org.apache.camel.spi.RouteTopologyDumper.TopologyEdge;
import org.apache.camel.spi.RouteTopologyDumper.TopologyExternalEndpoint;
import org.apache.camel.spi.RouteTopologyDumper.TopologyNode;
import org.apache.camel.spi.RouteTopologyDumper.TopologyResult;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "route-topology",
            description = "Shows how the routes connect to each other through shared endpoints such as direct, seda or a broker, including error paths, and optionally the external systems they use")
public class RouteTopologyDevConsole extends AbstractDevConsole {

    public record NodeEntry(
            @Metadata(description = "The route ID") String routeId,
            @Metadata(description = "The route description (only present when configured)") String description,
            @Metadata(description = "The endpoint URI the route consumes from, without query parameters") String from,
            @Metadata(description = "The scheme of the endpoint the route consumes from") String fromScheme,
            @Metadata(description = "The node type: trigger for a route that starts from timer, quartz, cron or scheduler, otherwise route") String nodeType,
            @Metadata(description = "Total number of exchanges (only present when metrics were requested and available)") Long exchangesTotal,
            @Metadata(description = "Number of failed exchanges (only present when metrics were requested and available)") Long exchangesFailed) {
    }

    public record EdgeEntry(
            @Metadata(description = "The source route ID") String fromRouteId,
            @Metadata(description = "The target route ID") String toRouteId,
            @Metadata(description = "The endpoint URI connecting the two routes, without query parameters") String endpoint,
            @Metadata(description = "The connection type: internal for direct, seda, vertx, disruptor and disruptor-vm, otherwise external") String connectionType,
            @Metadata(description = "call when the source route sends as it routes a message, or error when it sends only"
                                    + " when it handles a failure (an error path)") String kind,
            @Metadata(description = "For an error path, what sends: errorHandler or onException") String via,
            @Metadata(description = "For an error path, what happens to the failure: handled (the message ends there),"
                                    + " continued (the route goes on after it) or notHandled (the failure goes on to the"
                                    + " caller); absent when a predicate decides it") String handling,
            @Metadata(description = "Whether the source route waits for the answer of the target route: a call (direct)"
                                    + " or a request-reply over a broker, rather than a hand-off") boolean reply) {
    }

    public record ExternalEndpointEntry(
            @Metadata(description = "A generated unique ID of the external endpoint") String id,
            @Metadata(description = "The endpoint URI as it is written, without query parameters; it can have expressions such as ${header.id}") String uri,
            @Metadata(description = "The endpoint scheme") String scheme,
            @Metadata(description = "in when the route consumes from the external system, out when it calls it: sends to it, or reads from it (see poll)") String direction,
            @Metadata(description = "The ID of the route that uses the endpoint") String routeId,
            @Metadata(description = "The description of the EIP that uses the endpoint, or of the from of the route (only present when it has one)") String description,
            @Metadata(description = "Whether the route only reads from the external system, when it asks for it with a poll or a pollEnrich (only present when true)") Boolean poll,
            @Metadata(description = "Total number of exchanges (only present when metrics were requested and available)") Long exchangesTotal,
            @Metadata(description = "Number of failed exchanges (only present when metrics were requested and available)") Long exchangesFailed) {
    }

    public record Response(
            @Metadata(description = "The topology nodes (only present when a route topology dumper is available)") List<NodeEntry> nodes,
            @Metadata(description = "The connections between nodes (only present when a route topology dumper is available)") List<EdgeEntry> edges,
            @Metadata(description = "External systems the routes connect to (only present when requested and there are any)") List<ExternalEndpointEntry> externalEndpoints,
            @Metadata(description = "Route structure data, as opaque JSON objects (only present when requested)") List<Map<String, Object>> routes) {
    }

    /**
     * Whether to include the message counts (total and failed exchanges, from JMX) of the routes and the external
     * endpoints (JSON output only)
     */
    @Metadata(label = "query",
              description = "Whether to include the message counts (total and failed exchanges, from JMX) of the routes and the external endpoints (JSON output only)",
              defaultValue = "false", javaType = "java.lang.Boolean")
    public static final String METRIC = "metric";

    /**
     * Whether to include the external systems (databases, messaging brokers, etc.) the routes consume from or send to
     */
    @Metadata(label = "query",
              description = "Whether to include the external systems (databases, messaging brokers, etc.) the routes consume from or send to",
              defaultValue = "false", javaType = "java.lang.Boolean")
    public static final String EXTERNAL = "external";

    /**
     * Whether to include the structure of every route, as the route-structure console returns it (JSON output only)
     */
    @Metadata(label = "query",
              description = "Whether to include the structure of every route, as the route-structure console returns it (JSON output only)",
              defaultValue = "false", javaType = "java.lang.Boolean")
    public static final String ROUTES = "routes";

    /**
     * Whether to include routes created by Kamelets. These are hidden by default, as they are an implementation detail
     * of the Kamelet
     */
    @Metadata(label = "query",
              description = "Whether to include routes created by Kamelets. These are hidden by default, as they are an implementation detail of the Kamelet",
              defaultValue = "false", javaType = "java.lang.Boolean")
    public static final String KAMELETS = "kamelets";

    public RouteTopologyDevConsole() {
        super("camel", "route-topology", "Route Topology",
              "Shows how the routes connect to each other through shared endpoints such as direct, seda or a broker, including error paths, and optionally the external systems they use");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        RouteTopologyDumper dumper = PluginHelper.getRouteTopologyDumper(getCamelContext());
        if (dumper == null) {
            return "";
        }
        TopologyResult result = filterKamelets(dumper.dumpTopology(getCamelContext()), options);
        boolean external = optionBoolean(options, EXTERNAL, false);

        StringBuilder sb = new StringBuilder();
        long errorPaths = result.edges().stream().filter(TopologyEdge::isErrorPath).count();
        sb.append(String.format("Route Topology (%d routes, %d connections%s)%n%n",
                result.nodes().size(), result.edges().size() - errorPaths,
                errorPaths > 0 ? ", " + errorPaths + " error paths" : ""));

        for (TopologyNode node : result.nodes()) {
            sb.append(String.format("  %s (%s) type=%s%n", node.routeId(), node.from(), node.nodeType()));

            for (TopologyEdge edge : result.edges()) {
                if (edge.fromRouteId().equals(node.routeId())) {
                    if (edge.isErrorPath()) {
                        // sent to only when the route handles a failure
                        sb.append(String.format("    ..> %s via %s [%s, on failure: %s%s]%n",
                                edge.toRouteId(), edge.endpoint(), edge.connectionType(), edge.via(),
                                edge.handling() != null ? ", " + edge.handling() : ""));
                    } else {
                        // a request-reply the component does not imply (direct always waits)
                        boolean requestReply = edge.reply() && !edge.endpoint().startsWith("direct:")
                                && !edge.endpoint().startsWith("kamelet:");
                        sb.append(String.format("    --> %s via %s [%s%s]%n",
                                edge.toRouteId(), edge.endpoint(), edge.connectionType(),
                                requestReply ? ", request-reply" : ""));
                    }
                }
            }
        }

        if (external && !result.externalEndpoints().isEmpty()) {
            sb.append(String.format("%nExternal Endpoints:%n"));
            for (TopologyExternalEndpoint ep : result.externalEndpoints()) {
                sb.append(String.format("  [%s%s] %s (%s) route=%s%s%n",
                        ep.direction(), ep.poll() ? ", poll" : "", ep.uri(), ep.scheme(), ep.routeId(),
                        ep.description() != null ? " - " + ep.description() : ""));
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        RouteTopologyDumper dumper = PluginHelper.getRouteTopologyDumper(getCamelContext());
        if (dumper == null) {
            return JsonRecordSupport.toJsonObject(new Response(null, null, null, null));
        }
        TopologyResult result = filterKamelets(dumper.dumpTopology(getCamelContext()), options);

        boolean metric = optionBoolean(options, METRIC, false);
        boolean external = optionBoolean(options, EXTERNAL, false);
        ManagedCamelContext mcc = metric
                ? getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class)
                : null;

        List<NodeEntry> nodes = new ArrayList<>();
        for (TopologyNode node : result.nodes()) {
            Long exchangesTotal = null;
            Long exchangesFailed = null;
            if (mcc != null) {
                ManagedRouteMBean mrb = mcc.getManagedRoute(node.routeId());
                if (mrb != null) {
                    exchangesTotal = mrb.getExchangesTotal();
                    exchangesFailed = mrb.getExchangesFailed();
                }
            }
            nodes.add(new NodeEntry(
                    node.routeId(), node.description(), node.from(), node.fromScheme(), node.nodeType(),
                    exchangesTotal, exchangesFailed));
        }

        List<EdgeEntry> edges = new ArrayList<>();
        for (TopologyEdge edge : result.edges()) {
            edges.add(new EdgeEntry(
                    edge.fromRouteId(), edge.toRouteId(), edge.endpoint(), edge.connectionType(), edge.kind(),
                    edge.via(), edge.handling(), edge.reply()));
        }

        List<ExternalEndpointEntry> externalEndpoints = null;
        if (external && !result.externalEndpoints().isEmpty()) {
            // Collect per-endpoint metrics for producers (direction=out)
            Map<String, long[]> endpointMetrics = collectEndpointMetrics(mcc, result);

            externalEndpoints = new ArrayList<>();
            for (TopologyExternalEndpoint ep : result.externalEndpoints()) {
                Long exchangesTotal = null;
                Long exchangesFailed = null;

                if (mcc != null) {
                    if ("in".equals(ep.direction())) {
                        // Consumer: use route-level metrics (route has exactly 1 consumer)
                        ManagedRouteMBean mrb = mcc.getManagedRoute(ep.routeId());
                        if (mrb != null) {
                            exchangesTotal = mrb.getExchangesTotal();
                            exchangesFailed = mrb.getExchangesFailed();
                        }
                    } else {
                        // Producer: use processor-level metrics
                        String key = ep.routeId() + "|" + ep.uri();
                        long[] stats = endpointMetrics.get(key);
                        if (stats != null) {
                            exchangesTotal = stats[0];
                            exchangesFailed = stats[1];
                        }
                    }
                }

                externalEndpoints.add(new ExternalEndpointEntry(
                        ep.id(), ep.uri(), ep.scheme(), ep.direction(), ep.routeId(), ep.description(),
                        ep.poll() ? true : null, exchangesTotal, exchangesFailed));
            }
        }

        // Optionally include route structure data in the same response
        List<Map<String, Object>> routes = null;
        if (optionBoolean(options, ROUTES, false)) {
            DevConsoleRegistry registry = getCamelContext().getCamelContextExtension()
                    .getContextPlugin(DevConsoleRegistry.class);
            if (registry != null) {
                var structureConsole = registry.resolveById("route-structure");
                if (structureConsole != null) {
                    String metricStr = metric ? "true" : "false";
                    JsonObject structureResult = (JsonObject) structureConsole.call(
                            org.apache.camel.console.DevConsole.MediaType.JSON,
                            Map.of("filter", "*", "brief", "false", "metric", metricStr));
                    if (structureResult != null) {
                        JsonArray routesArr = structureResult.getCollection("routes");
                        if (routesArr != null) {
                            routes = new ArrayList<>();
                            for (Object o : routesArr) {
                                routes.add((JsonObject) o);
                            }
                        }
                    }
                }
            }
        }

        Response response = new Response(nodes, edges, externalEndpoints, routes);
        return JsonRecordSupport.toJsonObject(response);
    }

    /**
     * Removes the routes created by Kamelets, together with the edges and external endpoints that belong to them,
     * unless the {@link #KAMELETS} option asks for them. Kamelet routes are an implementation detail of the Kamelet and
     * are hidden the same way as in the route console (they are not registered in JMX by default).
     */
    private TopologyResult filterKamelets(TopologyResult result, Map<String, Object> options) {
        if (optionBoolean(options, KAMELETS, false)) {
            return result;
        }
        Set<String> hidden = new HashSet<>();
        for (TopologyNode node : result.nodes()) {
            Route route = getCamelContext().getRoute(node.routeId());
            if (route != null && route.isCreatedByKamelet()) {
                hidden.add(node.routeId());
            }
        }
        if (hidden.isEmpty()) {
            return result;
        }
        List<TopologyNode> nodes = result.nodes().stream()
                .filter(n -> !hidden.contains(n.routeId())).toList();
        List<TopologyEdge> edges = result.edges().stream()
                .filter(e -> !hidden.contains(e.fromRouteId()) && !hidden.contains(e.toRouteId())).toList();
        List<TopologyExternalEndpoint> externalEndpoints = result.externalEndpoints().stream()
                .filter(e -> !hidden.contains(e.routeId())).toList();
        return new TopologyResult(nodes, edges, externalEndpoints);
    }

    /**
     * Collects per-endpoint metrics for producer endpoints by iterating the managed processors that send to an endpoint
     * or read from it (to, toD, wireTap, enrich, pollEnrich, poll). Returns a map keyed by "routeId|normalizedUri" with
     * value [exchangesTotal, exchangesFailed].
     */
    private Map<String, long[]> collectEndpointMetrics(ManagedCamelContext mcc, TopologyResult result) {
        Map<String, long[]> metrics = new HashMap<>();
        if (mcc == null) {
            return metrics;
        }
        for (TopologyExternalEndpoint ep : result.externalEndpoints()) {
            if (!"out".equals(ep.direction())) {
                continue;
            }
            String epUri = stripDoubleSlash(URISupport.stripQuery(ep.uri()));
            ManagedRouteMBean mrb = mcc.getManagedRoute(ep.routeId());
            if (mrb == null) {
                continue;
            }
            Collection<String> ids;
            try {
                ids = mrb.processorIds();
            } catch (Exception e) {
                continue;
            }
            for (String pid : ids) {
                try {
                    ManagedDestinationAware sp = mcc.getManagedProcessor(pid, ManagedDestinationAware.class);
                    if (sp == null) {
                        continue;
                    }
                    String dest = sp.getDestination();
                    if (dest == null) {
                        continue;
                    }
                    dest = stripDoubleSlash(URISupport.stripQuery(dest.trim()));
                    if (epUri.equals(dest)) {
                        String key = ep.routeId() + "|" + ep.uri();
                        long[] existing = metrics.get(key);
                        if (existing != null) {
                            existing[0] += sp.getExchangesTotal();
                            existing[1] += sp.getExchangesFailed();
                        } else {
                            metrics.put(key, new long[] { sp.getExchangesTotal(), sp.getExchangesFailed() });
                        }
                    }
                } catch (Exception e) {
                    // skip this processor
                }
            }
        }
        return metrics;
    }

    private static String stripDoubleSlash(String uri) {
        int idx = uri.indexOf("://");
        if (idx > 0) {
            return uri.substring(0, idx + 1) + uri.substring(idx + 3);
        }
        return uri;
    }

}
