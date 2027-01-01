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
package org.apache.camel.impl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.apache.camel.CamelContext;
import org.apache.camel.CatalogCamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.ExchangePattern;
import org.apache.camel.NamedNode;
import org.apache.camel.Route;
import org.apache.camel.builder.ExpressionClause;
import org.apache.camel.model.EndpointRequiredDefinition;
import org.apache.camel.model.EnrichDefinition;
import org.apache.camel.model.ExpressionNode;
import org.apache.camel.model.ExpressionSubElementDefinition;
import org.apache.camel.model.Model;
import org.apache.camel.model.OnExceptionDefinition;
import org.apache.camel.model.PollDefinition;
import org.apache.camel.model.PollEnrichDefinition;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.ProcessorDefinitionHelper;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.SendDefinition;
import org.apache.camel.model.ToDynamicDefinition;
import org.apache.camel.model.WireTapDefinition;
import org.apache.camel.model.errorhandler.DeadLetterChannelDefinition;
import org.apache.camel.model.errorhandler.NoErrorHandlerDefinition;
import org.apache.camel.model.language.ConstantExpression;
import org.apache.camel.model.language.ExpressionDefinition;
import org.apache.camel.spi.EndpointUriFactory;
import org.apache.camel.spi.RouteTopologyDumper;
import org.apache.camel.spi.RouteTopologyTargets;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

@JdkService(RouteTopologyDumper.FACTORY)
public class DefaultRouteTopologyDumper implements RouteTopologyDumper {

    private static final Set<String> TRIGGER_SCHEMES = Set.of("timer", "quartz", "cron", "scheduler");
    private static final Set<String> INTERNAL_SCHEMES = Set.of("direct", "seda", "vertx", "disruptor", "disruptor-vm");
    // the schemes whose target runs before the route goes on, whatever the exchange pattern
    private static final Set<String> WAITING_SCHEMES = Set.of("direct", "kamelet");

    @Override
    public TopologyResult dumpTopology(CamelContext context) {
        Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
        List<RouteDefinition> routeDefs = model.getRouteDefinitions();

        List<TopologyNode> nodes = new ArrayList<>();
        Map<String, Input> inputs = new HashMap<>();

        for (RouteDefinition rd : routeDefs) {
            String inputUri = rd.getInput().getEndpointUri();
            String normalizedInput = normalizeUri(context, inputUri);
            String resolvedInput = resolveUri(context, inputUri);
            String scheme = extractScheme(resolvedInput);
            String nodeType = TRIGGER_SCHEMES.contains(scheme) ? "trigger" : "route";
            String description = rd.getDescriptionText();

            nodes.add(new TopologyNode(rd.getRouteId(), description, normalizedInput, scheme, nodeType));
            inputs.computeIfAbsent(resolvedInput, k -> new Input(normalizedInput, new ArrayList<>()))
                    .routeIds().add(rd.getRouteId());
        }

        // the routes that read from an in-memory queue such as seda with a poll or a pollEnrich
        Map<String, Set<String>> polls = new HashMap<>();
        for (RouteDefinition rd : routeDefs) {
            for (Use use : uses(rd.getOutputs())) {
                if (use.poll() && !use.computed()) {
                    String uri = resolveUri(context, use.uri());
                    if (INTERNAL_SCHEMES.contains(extractScheme(uri))) {
                        polls.computeIfAbsent(uri, k -> new LinkedHashSet<>()).add(rd.getRouteId());
                    }
                }
            }
        }

        List<TopologyEdge> edges = new ArrayList<>();
        for (RouteDefinition rd : routeDefs) {
            ErrorHandlerFactory eh = rd.isErrorHandlerFactorySet()
                    ? rd.getErrorHandlerFactory() : context.getCamelContextExtension().getErrorHandlerFactory();
            // with no error handler a failure goes back to the caller, whose error handler acts: no error paths here
            boolean handlesFailures = !(eh instanceof NoErrorHandlerDefinition);
            // what the consumer calls by itself, such as the operations of a contract-first Rest DSL
            if (inputEndpoint(context, rd) instanceof RouteTopologyTargets targets) {
                for (String uri : targets.getRouteTopologyTargets()) {
                    addEdges(context, edges, inputs, rd.getRouteId(), uri, EDGE_CALL, null, null, true);
                }
            }
            for (ProcessorDefinition<?> output : rd.getOutputs()) {
                // an onException clause (a global one is copied into every route) sends only when handling a failure
                boolean onException = output instanceof OnExceptionDefinition;
                if (onException && !handlesFailures) {
                    continue;
                }
                String kind = onException ? EDGE_ERROR : EDGE_CALL;
                String via = onException ? VIA_ON_EXCEPTION : null;
                String handling = onException ? handling((OnExceptionDefinition) output) : null;
                for (Use use : uses(List.of(output))) {
                    // only an endpoint the route names, not one it computes for each message
                    if (use.poll() || use.computed()) {
                        continue;
                    }
                    // an error path ends there: what it sends to is no answer the route waits for
                    boolean reply = !onException && waitsForAnswer(context, rd, use.node(), use.uri());
                    addEdges(context, edges, inputs, rd.getRouteId(), use.uri(), kind, via, handling, reply);
                    if (!onException) {
                        addPollEdges(context, edges, polls, rd.getRouteId(), use.uri());
                    }
                }
            }
            if (handlesFailures && eh instanceof DeadLetterChannelDefinition dlc && dlc.getDeadLetterUri() != null) {
                // a dead letter channel handles the failure: the message ends at the dead letter uri
                addEdges(context, edges, inputs, rd.getRouteId(), dlc.getDeadLetterUri(), EDGE_ERROR,
                        VIA_ERROR_HANDLER, HANDLING_HANDLED, false);
            }
        }

        // Compute external endpoints (remote systems that routes communicate with)
        List<TopologyExternalEndpoint> externalEndpoints = computeExternalEndpoints(context, routeDefs, inputs);

        return new TopologyResult(nodes, edges, externalEndpoints);
    }

    /**
     * The routes that consume from an endpoint.
     *
     * @param uri the uri as it is written in the first of the routes, which can have property placeholders
     */
    private record Input(String uri, List<String> routeIds) {
    }

    /** The endpoint a route consumes from, or null when it does not exist (yet). */
    private static Endpoint inputEndpoint(CamelContext context, RouteDefinition route) {
        Route running = route.getRouteId() != null ? context.getRoute(route.getRouteId()) : null;
        return running != null ? running.getEndpoint() : context.hasEndpoint(route.getInput().getEndpointUri());
    }

    private static void addEdges(
            CamelContext context, List<TopologyEdge> edges, Map<String, Input> inputs,
            String fromRouteId, String uri, String kind, String via, String handling, boolean reply) {
        String outputUri = resolveUri(context, uri);
        Input input = inputs.get(outputUri);
        if (input != null) {
            boolean internal = INTERNAL_SCHEMES.contains(extractScheme(outputUri));
            // a placeholder of a remote system is kept, as its value can have a host name or a password
            String endpoint = internal ? outputUri : input.uri();
            String connType = internal ? "internal" : "external";
            for (String targetId : input.routeIds()) {
                edges.add(new TopologyEdge(fromRouteId, targetId, endpoint, connType, kind, via, handling, reply));
            }
        }
    }

    /**
     * The lines to the other routes that read what the route sends to an in-memory queue, with a poll or a pollEnrich.
     * There are none for a remote system, which both routes have as an external endpoint: the route that reads from it
     * is not started by the one that sends to it.
     */
    private static void addPollEdges(
            CamelContext context, List<TopologyEdge> edges, Map<String, Set<String>> polls, String fromRouteId, String uri) {
        String outputUri = resolveUri(context, uri);
        for (String targetId : polls.getOrDefault(outputUri, Set.of())) {
            TopologyEdge edge = new TopologyEdge(fromRouteId, targetId, outputUri, "internal");
            // a route that reads what it wrote by itself is no line between routes
            if (!targetId.equals(fromRouteId) && !edges.contains(edge)) {
                edges.add(edge);
            }
        }
    }

    /**
     * An endpoint that a step of a route uses.
     *
     * @param uri      the uri as it is written
     * @param node     the step
     * @param poll     whether the step reads from the endpoint (poll, pollEnrich), and does not send to it
     * @param computed whether the uri has an expression in it, so a part of it is known only for each message
     */
    private record Use(String uri, NamedNode node, boolean poll, boolean computed) {
    }

    /** The endpoints that the steps use, at any depth and in the order of the steps. */
    private static List<Use> uses(List<ProcessorDefinition<?>> outputs) {
        List<Use> answer = new ArrayList<>();
        for (NamedNode node : ProcessorDefinitionHelper.filterTypeInOutputs(outputs, NamedNode.class)) {
            String uri = null;
            boolean expression = true;
            if (node instanceof EnrichDefinition || node instanceof PollEnrichDefinition) {
                ExpressionDefinition exp = expression((ExpressionNode) node);
                expression = exp != null && !"constant".equals(exp.getLanguage());
                if (exp != null && (!expression || "simple".equals(exp.getLanguage()))) {
                    uri = exp.getExpression();
                }
            } else if (node instanceof ToDynamicDefinition td) {
                uri = td.getUri();
            } else if (node instanceof EndpointRequiredDefinition erd) {
                uri = erd.getEndpointUri();
                expression = node instanceof PollDefinition;
            }
            if (uri != null) {
                boolean poll = node instanceof PollDefinition || node instanceof PollEnrichDefinition;
                answer.add(new Use(uri.trim(), node, poll, expression && indexOfExpression(uri) != -1));
            }
        }
        return answer;
    }

    /** The expression of the step, also when it is one of the Java DSL that is not in the model yet. */
    private static ExpressionDefinition expression(ExpressionNode node) {
        ExpressionDefinition answer = node.getExpression();
        if (answer != null && answer.getExpressionValue() instanceof ExpressionClause<?> clause
                && clause.getExpressionType() instanceof ExpressionDefinition definition) {
            return definition;
        }
        return answer;
    }

    /** The index of the first Simple expression in the uri, or -1 when it has none. */
    private static int indexOfExpression(String uri) {
        int pos = uri.indexOf("${");
        int pos2 = uri.indexOf("$simple{");
        return pos == -1 || pos2 == -1 ? Math.max(pos, pos2) : Math.min(pos, pos2);
    }

    /**
     * Whether the route waits for the answer of what it sends to, as the send processor decides the exchange pattern:
     * the exchangePattern of the endpoint uri, else the pattern of the send (to with pattern InOut, a wire tap is
     * InOnly), else the pattern of the message the route consumed (InOut from platform-http, InOnly from a timer).
     * Direct always runs the target before the route goes on.
     */
    static boolean waitsForAnswer(CamelContext context, RouteDefinition route, NamedNode send, String uri) {
        if (uri == null || send instanceof WireTapDefinition) {
            // a wire tap sends a copy on another thread: the route goes on without its answer
            return false;
        }
        if (WAITING_SCHEMES.contains(extractScheme(resolveUri(context, uri)))) {
            return true;
        }
        ExchangePattern pattern = null;
        try {
            pattern = EndpointHelper.resolveExchangePatternFromUrl(context.resolvePropertyPlaceholders(uri));
        } catch (Exception e) {
            // a uri that cannot be resolved says nothing
        }
        if (pattern == null && send instanceof EnrichDefinition) {
            // an enrich is always a request for data
            return true;
        }
        if (pattern == null) {
            String sendPattern = send instanceof SendDefinition<?> sd ? sd.getPattern()
                    : send instanceof ToDynamicDefinition td ? td.getPattern() : null;
            if (sendPattern != null) {
                try {
                    pattern = context.getTypeConverter().tryConvertTo(ExchangePattern.class,
                            context.resolvePropertyPlaceholders(sendPattern));
                } catch (Exception e) {
                    // a pattern that cannot be resolved says nothing
                }
            }
        }
        if (pattern == null) {
            Route running = route.getRouteId() != null ? context.getRoute(route.getRouteId()) : null;
            pattern = running != null && running.getEndpoint() != null ? running.getEndpoint().getExchangePattern() : null;
        }
        return pattern == ExchangePattern.InOut;
    }

    /**
     * What an onException clause does with the failure: continued, handled or not handled (a side trip, the failure
     * goes on to the caller); null when a predicate decides it at runtime.
     */
    private static String handling(OnExceptionDefinition oe) {
        Boolean continued = constant(oe.getContinued());
        Boolean handled = constant(oe.getHandled());
        if (Boolean.TRUE.equals(continued)) {
            return HANDLING_CONTINUED;
        }
        if (Boolean.TRUE.equals(handled)) {
            return HANDLING_HANDLED;
        }
        boolean decidedAtRuntime = (oe.getContinued() != null && continued == null)
                || (oe.getHandled() != null && handled == null);
        return decidedAtRuntime ? null : HANDLING_NOT_HANDLED;
    }

    /**
     * The value of a handled or continued option set as a constant (true or false), or null when it is not set or is a
     * predicate.
     */
    private static Boolean constant(ExpressionSubElementDefinition option) {
        if (option != null && option.getExpressionType() instanceof ConstantExpression ce) {
            return Boolean.valueOf(ce.getExpression().trim());
        }
        return null;
    }

    private List<TopologyExternalEndpoint> computeExternalEndpoints(
            CamelContext context, List<RouteDefinition> routeDefs, Map<String, Input> inputs) {

        // Build scheme -> isRemote map from endpoint registry
        // Skip stub endpoints — they mask the real component's remote status
        Map<String, Boolean> schemeRemoteMap = new HashMap<>();
        for (Endpoint ep : context.getEndpoints()) {
            if (isStubEndpoint(ep)) {
                continue;
            }
            String scheme = extractScheme(ep.getEndpointUri());
            schemeRemoteMap.putIfAbsent(scheme, ep.isRemote());
        }

        // The endpoints are compared with their property placeholders resolved, and have the uri as it is written
        // Collect all output URIs to determine which "from" endpoints are truly external
        Set<String> allOutputUris = new HashSet<>();
        for (RouteDefinition rd : routeDefs) {
            for (Use use : uses(rd.getOutputs())) {
                if (!use.poll() && !use.computed()) {
                    allOutputUris.add(resolveBase(context, use.uri()));
                }
            }
        }

        List<TopologyExternalEndpoint> externalEndpoints = new ArrayList<>();

        for (RouteDefinition rd : routeDefs) {
            String routeId = rd.getRouteId();

            // Consumer (direction=in): only if no route sends to this URI (truly from outside Camel)
            String inputUri = writtenBase(rd.getInput().getEndpointUri());
            String resolvedInputUri = resolveBase(context, rd.getInput().getEndpointUri());
            String inputScheme = extractScheme(resolvedInputUri);
            if (isRemoteScheme(context, inputScheme, schemeRemoteMap) && !allOutputUris.contains(resolvedInputUri)) {
                externalEndpoints.add(
                        new TopologyExternalEndpoint(
                                "in-" + routeId, inputUri, inputScheme, "in", routeId, inputDescription(rd, inputScheme)));
            }

            // Producers (direction=out): only if no route consumes from this URI (truly leaving Camel). A system that
            // the route reads from with a poll or a pollEnrich is here too, as the route is the one that asks for it.
            // By the address, as a route has one external endpoint for the same address
            Map<String, List<Use>> systems = new LinkedHashMap<>();
            for (Use use : uses(rd.getOutputs())) {
                systems.computeIfAbsent(resolveBase(context, use.uri()), k -> new ArrayList<>()).add(use);
            }
            int outIdx = 0;
            for (Map.Entry<String, List<Use>> system : systems.entrySet()) {
                String outputUri = system.getKey();
                List<Use> uses = system.getValue();
                boolean poll = uses.stream().allMatch(Use::poll);
                if (hasComputedScheme(outputUri) || !poll && inputs.containsKey(outputUri)) {
                    continue;
                }
                String outputScheme = extractScheme(outputUri);
                if (isRemoteScheme(context, outputScheme, schemeRemoteMap)) {
                    String description = uses.stream().map(u -> u.node().getDescriptionText())
                            .filter(d -> d != null && !d.isBlank()).findFirst().orElse(null);
                    externalEndpoints.add(
                            new TopologyExternalEndpoint(
                                    "out-" + routeId + "-" + outIdx, writtenBase(uses.get(0).uri()), outputScheme, "out",
                                    routeId, description, poll));
                    outIdx++;
                }
            }
        }

        return externalEndpoints;
    }

    /** Whether not even the scheme of the uri is known, as it starts with an expression: ${header.target}. */
    private static boolean hasComputedScheme(String uri) {
        if (uri.startsWith("{{")) {
            // a property placeholder without a value names the system
            return false;
        }
        int expression = indexOfExpression(uri);
        int colon = uri.indexOf(':');
        return expression != -1 && (colon == -1 || expression < colon);
    }

    /**
     * The description of the external system that a route consumes from. The from of a contract-first Rest DSL is
     * generated: what the user described is the rest, whose description is on the route.
     */
    private static String inputDescription(RouteDefinition route, String scheme) {
        String description = route.getInput().getDescriptionText();
        if ((description == null || description.isBlank()) && "rest-openapi".equals(scheme)) {
            description = route.getDescriptionText();
        }
        return description != null && !description.isBlank() ? description : null;
    }

    private static boolean isRemoteScheme(CamelContext context, String scheme, Map<String, Boolean> schemeRemoteMap) {
        // internal and trigger schemes are not remote, also when they have no endpoint yet
        return schemeRemoteMap.computeIfAbsent(scheme, s -> {
            if (INTERNAL_SCHEMES.contains(s) || TRIGGER_SCHEMES.contains(s)) {
                return false;
            }
            return isRemoteComponent(context, s);
        });
    }

    /**
     * What the metadata of the component says, for an endpoint that is created with the first message; a component that
     * is not known is remote.
     */
    private static boolean isRemoteComponent(CamelContext context, String scheme) {
        // a stub takes the place of a system
        if (context instanceof CatalogCamelContext catalog && !"stub".equals(scheme) && !scheme.contains("{{")) {
            try {
                String json = catalog.getComponentParameterJsonSchema(scheme);
                JsonObject root = json != null ? Jsoner.deserialize(json, (JsonObject) null) : null;
                Map<String, Object> component = root != null ? root.getMap("component") : null;
                return component == null || !Boolean.FALSE.equals(component.get("remote"));
            } catch (Exception e) {
                // there is no metadata
            }
        }
        return true;
    }

    private static boolean isStubEndpoint(Endpoint ep) {
        return "StubEndpoint".equals(ep.getClass().getSimpleName());
    }

    /**
     * The normalized uri with its property placeholders resolved, for comparing the endpoints of the routes. Only the
     * part that is compared is resolved, and not options such as a password.
     */
    private static String resolveUri(CamelContext context, String uri) {
        String base = writtenBase(uri);
        String resolved = resolvePlaceholders(context, base);
        if (uri.length() > base.length() + 1) {
            resolved += (resolved.indexOf('?') > 0 ? "&" : "?") + uri.substring(base.length() + 1);
        }
        return resolvePlaceholders(context, normalizeUri(context, resolved));
    }

    /** The uri without its query, with its property placeholders resolved. */
    private static String resolveBase(CamelContext context, String uri) {
        return writtenBase(resolvePlaceholders(context, writtenBase(uri)));
    }

    /**
     * The uri as it is written, without its query: a ? inside a placeholder, as in {{?name}}, or inside an expression,
     * as in ${body?.id}, does not start it.
     */
    private static String writtenBase(String uri) {
        int depth = 0;
        for (int i = 0; i < uri.length(); i++) {
            char ch = uri.charAt(i);
            if (ch == '{') {
                depth++;
            } else if (ch == '}' && depth > 0) {
                depth--;
            } else if (ch == '?' && depth == 0) {
                return uri.substring(0, i);
            }
        }
        int pos = URISupport.indexOfQuestionMark(uri);
        return depth > 0 && pos != -1 ? uri.substring(0, pos) : uri;
    }

    private static String resolvePlaceholders(CamelContext context, String text) {
        if (text.contains("{{")) {
            try {
                return context.resolvePropertyPlaceholders(text);
            } catch (Exception e) {
                // there is no value, such as when the topology is made from source files
            }
        }
        return text;
    }

    /**
     * Normalizes an endpoint URI for topology matching. Strips all query parameters except those marked as endpoint
     * identity parameters in the component metadata.
     */
    private static String normalizeUri(CamelContext context, String uri) {
        String base = URISupport.stripQuery(uri);
        String scheme = extractScheme(uri);

        EndpointUriFactory factory = context.getCamelContextExtension().getEndpointUriFactory(scheme);
        if (factory == null) {
            return base;
        }

        Set<String> identityNames = factory.endpointIdentityPropertyNames();
        if (identityNames == null || identityNames.isEmpty()) {
            return base;
        }

        String query = URISupport.extractQuery(uri);
        if (query == null || query.isEmpty()) {
            return base;
        }

        try {
            Map<String, Object> params = URISupport.parseQuery(query);
            // extract only identity params (sorted for deterministic matching)
            Map<String, String> identityParams = new TreeMap<>();
            for (String name : identityNames) {
                Object value = params.get(name);
                if (value != null) {
                    identityParams.put(name, value.toString());
                }
            }
            if (!identityParams.isEmpty()) {
                StringBuilder sb = new StringBuilder(base);
                sb.append('?');
                boolean first = true;
                for (Map.Entry<String, String> entry : identityParams.entrySet()) {
                    if (!first) {
                        sb.append('&');
                    }
                    sb.append(entry.getKey()).append('=').append(entry.getValue());
                    first = false;
                }
                return sb.toString();
            }
        } catch (Exception e) {
            // ignore parse errors, fall back to base
        }

        return base;
    }

    private static String extractScheme(String uri) {
        int idx = uri.indexOf(':');
        return idx > 0 ? uri.substring(0, idx) : uri;
    }

}
