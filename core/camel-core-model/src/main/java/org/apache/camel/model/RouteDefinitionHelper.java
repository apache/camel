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
package org.apache.camel.model;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.camel.CamelContext;
import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.ExtendedCamelContext;
import org.apache.camel.NamedNode;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.model.rest.RestDefinition;
import org.apache.camel.model.rest.VerbDefinition;
import org.apache.camel.spi.ModelChecksumGenerator;
import org.apache.camel.spi.NodeIdFactory;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;

import static org.apache.camel.model.ProcessorDefinitionHelper.filterTypeInOutputs;

/**
 * Helper for {@link RouteDefinition}
 * <p>
 * Utility methods to help preparing {@link RouteDefinition} before they are added to
 * {@link org.apache.camel.CamelContext}.
 */
@SuppressWarnings({ "unchecked", "rawtypes" })
public final class RouteDefinitionHelper {

    private RouteDefinitionHelper() {
    }

    /**
     * Gather all the endpoint uri's the route is using from the EIPs that has a static endpoint defined.
     *
     * @param  route          the route
     * @param  includeInputs  whether to include inputs
     * @param  includeOutputs whether to include outputs
     * @return                the endpoints uris
     */
    public static Set<String> gatherAllStaticEndpointUris(
            CamelContext camelContext, RouteDefinition route, boolean includeInputs, boolean includeOutputs) {
        return gatherAllEndpointUris(camelContext, route, includeInputs, includeOutputs, false);
    }

    /**
     * Gather all the endpoint uri's the route is using from the EIPs that has a static or dynamic endpoint defined.
     *
     * @param  route          the route
     * @param  includeInput   whether to include inputs
     * @param  includeOutputs whether to include outputs
     * @param  includeDynamic whether to include dynamic outputs which has been in use during routing at runtime,
     *                        gathered from the {@link org.apache.camel.spi.RuntimeEndpointRegistry}.
     * @return                the endpoints uris
     */
    public static Set<String> gatherAllEndpointUris(
            CamelContext camelContext, RouteDefinition route, boolean includeInput, boolean includeOutputs,
            boolean includeDynamic) {
        Set<String> answer = new LinkedHashSet<>();

        if (includeInput) {
            String uri = normalizeUri(route.getInput().getEndpointUri());
            if (uri != null) {
                answer.add(uri);
            }
        }

        if (includeOutputs) {
            Collection<EndpointRequiredDefinition> col
                    = filterTypeInOutputs(route.getOutputs(), EndpointRequiredDefinition.class);
            for (EndpointRequiredDefinition erd : col) {
                String uri = normalizeUri(erd.getEndpointUri());
                if (uri != null) {
                    answer.add(uri);
                }
            }
            if (includeDynamic && camelContext.getRuntimeEndpointRegistry() != null) {
                List<String> endpoints = camelContext.getRuntimeEndpointRegistry().getEndpointsPerRoute(route.getId(), false);
                for (String uri : endpoints) {
                    if (uri != null) {
                        answer.add(uri);
                    }
                }
            }
        }

        return answer;
    }

    private static String normalizeUri(String uri) {
        try {
            return URISupport.normalizeUri(uri);
        } catch (URISyntaxException e) {
            // ignore
        }
        return null;
    }

    /**
     * Force assigning ids to the routes
     *
     * @param  context   the camel context
     * @param  routes    the routes
     * @throws Exception is thrown if error force assign ids to the routes
     */
    public static void forceAssignIds(CamelContext context, List<RouteDefinition> routes) throws Exception {
        ExtendedCamelContext ecc = context.getCamelContextExtension();

        // handle custom assigned id's first, and then afterwards assign auto
        // generated ids
        Set<String> customIds = new HashSet<>();

        // the custom ids of the routes that are not generated from a rest verb: a verb with the same id as such a route
        // gets a generated id instead (a duplicate id between verbs is kept, so it is reported as a duplicate route id)
        Set<String> routeIds = new HashSet<>();
        for (final RouteDefinition route : routes) {
            if (route.hasCustomIdAssigned()) {
                routeIds.add(context.resolvePropertyPlaceholders(route.getId()));
            }
        }

        for (final RouteDefinition route : routes) {
            // if there was a custom id assigned, then make sure to support
            // property placeholders
            if (route.hasCustomIdAssigned()) {
                final String originalId = route.getId();
                final String id = context.resolvePropertyPlaceholders(originalId);
                // only set id if its changed, such as we did property
                // placeholder
                if (!originalId.equals(id)) {
                    route.setId(id);
                }
                customIds.add(id);
            } else {
                RestDefinition rest = route.getRestDefinition();
                if (rest != null && route.isRest()) {
                    VerbDefinition verb = findVerbDefinition(context, rest, route.getInput().getEndpointUri());
                    if (verb != null) {
                        String id = context.resolvePropertyPlaceholders(verb.getId());
                        if (verb.hasCustomIdAssigned() && ObjectHelper.isNotEmpty(id) && !routeIds.contains(id)) {
                            route.setId(id);
                            customIds.add(id);
                        }
                    }
                }
            }
        }

        // also include already existing on camel context
        for (final RouteDefinition def : ((ModelCamelContext) context).getRouteDefinitions()) {
            if (def.getId() != null) {
                customIds.add(def.getId());
            }
        }

        // auto assign route ids
        for (final RouteDefinition route : routes) {
            if (route.getId() == null) {
                // keep assigning id's until we find a free name

                boolean done = false;
                String id = null;
                int attempts = 0;
                while (!done && attempts < 1000) {
                    attempts++;
                    id = route.idOrCreate(ecc.getContextPlugin(NodeIdFactory.class));
                    if (customIds.contains(id)) {
                        // reset id and try again
                        route.setId(null);
                    } else {
                        done = true;
                    }
                }
                if (!done) {
                    throw new IllegalArgumentException("Cannot auto assign id to route: " + route);
                }
                route.setGeneratedId(id);
                customIds.add(route.getId());
            }
            RestDefinition rest = route.getRestDefinition();
            if (rest != null && route.isRest()) {
                // if its the rest/rest-api endpoints then they should include
                // the route id as well
                if (ObjectHelper.isNotEmpty(route.getInput())) {
                    FromDefinition fromDefinition = route.getInput();
                    String endpointUri = fromDefinition.getEndpointUri();
                    if (ObjectHelper.isNotEmpty(endpointUri)
                            && (endpointUri.startsWith("rest:") || endpointUri.startsWith("rest-api:"))) {

                        // append route id as a new option
                        String query = URISupport.extractQuery(endpointUri);
                        String separator = query == null ? "?" : "&";
                        endpointUri += separator + "routeId=" + route.getId();

                        // replace uri with new routeId
                        fromDefinition.setUri(endpointUri);
                        route.setInput(fromDefinition);
                    }
                }
            }
        }
    }

    /**
     * Find verb associated with the route by mapping uri
     */
    private static VerbDefinition findVerbDefinition(CamelContext camelContext, RestDefinition rest, String endpointUri)
            throws Exception {
        VerbDefinition ret = null;
        String preVerbUri = "";
        String target = URISupport.normalizeUri(endpointUri);
        for (VerbDefinition verb : rest.getVerbs()) {
            String verbUri = URISupport.normalizeUri(rest.buildFromUri(camelContext, verb));
            if (target.startsWith(verbUri) && preVerbUri.length() < verbUri.length()) {
                // if there are multiple verb uri match, select the most specific one
                // for example if the endpoint Uri is
                // rest:get:/user:/{id}/user?produces=text%2Fplain
                // then the verbUri rest:get:/user:/{id}/user should overrule
                // the est:get:/user:/{id}
                preVerbUri = verbUri;
                ret = verb;
            }
        }
        return ret;
    }

    /**
     * Validates that the target route has no duplicate id's from any of the existing routes.
     *
     * @param  target the target route
     * @param  routes the existing routes
     * @return        <code>null</code> if no duplicate id's detected, otherwise the first found duplicate id is
     *                returned.
     */
    public static String validateUniqueIds(RouteDefinition target, List<RouteDefinition> routes) {
        return validateUniqueIds(target, routes, null);
    }

    /**
     * Validates that the target route has no duplicate id's from any of the existing routes.
     *
     * @param  target   the target route
     * @param  routes   the existing routes
     * @param  prefixId optional prefix to use in duplicate id detection
     * @return          <code>null</code> if no duplicate id's detected, otherwise the first found duplicate id is
     *                  returned.
     */
    public static String validateUniqueIds(RouteDefinition target, List<RouteDefinition> routes, String prefixId) {
        List<String> routesIds = new ArrayList<>();
        // gather all ids for the existing route, but only include custom ids, and no abstract ids
        // as abstract nodes is cross-cutting functionality such as interceptors etc
        for (RouteDefinition route : routes) {
            // skip target route as we gather ids in a separate set
            if (route == target) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            ProcessorDefinitionHelper.gatherAllNodeIds(route, ids, true, false);
            String routePrefixId = route.getNodePrefixId();
            for (String id : ids) {
                // the node ids of a route with a prefix (such as a route from a template) are prefixed at runtime,
                // so compare them with the prefix (but not the route id itself)
                if (routePrefixId != null && !id.equals(route.getId())) {
                    id = routePrefixId + id;
                }
                routesIds.add(id);
            }
        }

        // gather all ids for the target route, but only include custom ids, and
        // no abstract ids as abstract nodes is cross-cutting functionality such as interceptors etc
        List<String> targetIds = new ArrayList<>();
        ProcessorDefinitionHelper.gatherAllNodeIds(target, targetIds, true, false);
        // are there any duplicates processor ids in the target route
        List<String> duplicates = targetIds.stream().collect(Collectors.groupingBy(Function.identity()))
                .entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .map(Map.Entry::getKey)
                .toList();
        if (!duplicates.isEmpty()) {
            return duplicates.get(0);
        }

        // now check for clash with the target route
        for (String id : targetIds) {
            // skip ids that are placeholders
            boolean accept = !id.startsWith("{{");
            if (accept) {
                if (prefixId != null) {
                    id = prefixId + id;
                }
                if (routesIds.contains(id)) {
                    return id;
                }
            }
        }

        return null;
    }

    public static void initParent(ProcessorDefinition parent) {
        if (parent instanceof RouteDefinition rd) {
            FromDefinition from = rd.getInput();
            if (from != null) {
                from.setParent(rd);
            }
        }

        List<ProcessorDefinition<?>> children = parent.getOutputs();
        for (ProcessorDefinition child : children) {
            child.setParent(parent);
            if (child.getOutputs() != null && !child.getOutputs().isEmpty()) {
                // recursive the children
                initParent(child);
            }
        }
    }

    public static void prepareRouteForInit(
            RouteDefinition route, List<ProcessorDefinition<?>> abstracts, List<ProcessorDefinition<?>> lower) {
        // filter the route into abstracts and lower
        for (ProcessorDefinition output : route.getOutputs()) {
            if (output.isAbstract()) {
                abstracts.add(output);
            } else {
                lower.add(output);
            }
        }
    }

    /**
     * Prepares the route.
     * <p>
     * This method does <b>not</b> mark the route as prepared afterwards.
     *
     * @param context the camel context
     * @param route   the route
     */
    public static void prepareRoute(CamelContext context, RouteDefinition route) {
        prepareRoute(context, route, null, null, null, null, null, null);
    }

    /**
     * Prepares the route which supports context scoped features such as onException, interceptors and onCompletions
     * <p>
     * This method does <b>not</b> mark the route as prepared afterwards.
     *
     * @param context                            the camel context
     * @param route                              the route
     * @param errorHandler                       optional error handler
     * @param onExceptions                       optional list of onExceptions
     * @param intercepts                         optional list of interceptors
     * @param interceptFromDefinitions           optional list of interceptFroms
     * @param interceptSendToEndpointDefinitions optional list of interceptSendToEndpoints
     * @param onCompletions                      optional list onCompletions
     */
    public static void prepareRoute(
            CamelContext context, RouteDefinition route,
            ErrorHandlerDefinition errorHandler,
            List<OnExceptionDefinition> onExceptions,
            List<InterceptDefinition> intercepts,
            List<InterceptFromDefinition> interceptFromDefinitions,
            List<InterceptSendToEndpointDefinition> interceptSendToEndpointDefinitions,
            List<OnCompletionDefinition> onCompletions) {

        prepareRouteImp(context, route, errorHandler, onExceptions, intercepts, interceptFromDefinitions,
                interceptSendToEndpointDefinitions,
                onCompletions, null);
    }

    /**
     * Prepares the route which supports context scoped features such as onException, interceptors, onCompletions, and
     * the transacted of route configurations
     * <p>
     * This method does <b>not</b> mark the route as prepared afterwards.
     *
     * @param context                            the camel context
     * @param route                              the route
     * @param errorHandler                       optional error handler
     * @param onExceptions                       optional list of onExceptions
     * @param intercepts                         optional list of interceptors
     * @param interceptFromDefinitions           optional list of interceptFroms
     * @param interceptSendToEndpointDefinitions optional list of interceptSendToEndpoints
     * @param onCompletions                      optional list onCompletions
     * @param transacted                         optional transacted of a route configuration, used when the route has
     *                                           no transacted of its own
     */
    public static void prepareRoute(
            CamelContext context, RouteDefinition route,
            ErrorHandlerDefinition errorHandler,
            List<OnExceptionDefinition> onExceptions,
            List<InterceptDefinition> intercepts,
            List<InterceptFromDefinition> interceptFromDefinitions,
            List<InterceptSendToEndpointDefinition> interceptSendToEndpointDefinitions,
            List<OnCompletionDefinition> onCompletions,
            TransactedDefinition transacted) {

        prepareRouteImp(context, route, errorHandler, onExceptions, intercepts, interceptFromDefinitions,
                interceptSendToEndpointDefinitions,
                onCompletions, transacted);
    }

    /**
     * Prepares the route which supports context scoped features such as onException, interceptors and onCompletions
     * <p>
     * This method does <b>not</b> mark the route as prepared afterwards.
     *
     * @param context                            the camel context
     * @param route                              the route
     * @param errorHandler                       optional error handler
     * @param onExceptions                       optional list of onExceptions
     * @param intercepts                         optional list of interceptors
     * @param interceptFromDefinitions           optional list of interceptFroms
     * @param interceptSendToEndpointDefinitions optional list of interceptSendToEndpoints
     * @param onCompletions                      optional list onCompletions
     * @param transacted                         optional transacted of a route configuration
     */
    private static void prepareRouteImp(
            CamelContext context, RouteDefinition route,
            ErrorHandlerDefinition errorHandler,
            List<OnExceptionDefinition> onExceptions,
            List<InterceptDefinition> intercepts,
            List<InterceptFromDefinition> interceptFromDefinitions,
            List<InterceptSendToEndpointDefinition> interceptSendToEndpointDefinitions,
            List<OnCompletionDefinition> onCompletions,
            TransactedDefinition transacted) {

        // init the route inputs
        initRouteInput();

        // the checksum of the route as written, before the parts of route configurations are merged into it
        if (route.getChecksum() == null) {
            route.setChecksum(checksum(context, route));
        }

        // the transacted of route configurations, for a route that has none of its own (after the checksum, as it is
        // not part of the route as written)
        addRouteConfigurationTransacted(route, transacted);

        // abstracts is the cross cutting concerns
        List<ProcessorDefinition<?>> abstracts = new ArrayList<>();

        // upper is the cross cutting concerns such as interceptors, error
        // handlers etc
        List<ProcessorDefinition<?>> upper = new ArrayList<>();

        // lower is the regular route
        List<ProcessorDefinition<?>> lower = new ArrayList<>();

        RouteDefinitionHelper.prepareRouteForInit(route, abstracts, lower);

        // parent and error handler builder should be initialized first
        initParentAndErrorHandlerBuilder(context, route, errorHandler, onExceptions);
        // validate top-level violations
        validateTopLevel(route.getOutputs());
        // also validate global and route configuration onCompletions (XML/YAML load them via setOnCompletions,
        // bypassing addOutput, and their children need initParent before parent checks run)
        if (onCompletions != null) {
            for (OnCompletionDefinition global : onCompletions) {
                if (global.getOutputs() != null && !global.getOutputs().isEmpty()) {
                    initParent(global);
                    validateTopLevel(global.getOutputs());
                }
            }
        }
        // then interceptors
        initInterceptors(context, route, abstracts, upper, intercepts, interceptFromDefinitions,
                interceptSendToEndpointDefinitions);
        // then on completion
        initOnCompletions(route, abstracts, upper, onCompletions);
        // then transactions
        initTransacted(route.getOutputs(), abstracts, lower);
        // then on exception
        initOnExceptions(abstracts, upper, onExceptions);

        // rebuild route as upper + lower
        route.clearOutput();
        route.getOutputs().addAll(lower);
        route.getOutputs().addAll(0, upper);
    }

    /**
     * The checksum of a route as written: the same route gives the same checksum in every run, so tools can tell which
     * routes changed (see {@link ModelChecksumGenerator}). A tool that reads a route from its source without running it
     * gets the checksum of the running route from this method too.
     *
     * @param  context the camel context
     * @param  route   the route, before it is prepared
     * @return         the checksum, or <code>null</code> when it cannot be computed (camel-xml-io is not on the
     *                 classpath)
     */
    public static String checksum(CamelContext context, NamedNode route) {
        if (context == null || route == null) {
            return null;
        }
        ModelChecksumGenerator generator
                = context.getCamelContextExtension().getContextPlugin(ModelChecksumGenerator.class);
        return generator != null ? generator.generateChecksum(context, route) : null;
    }

    /**
     * Sanity check the route, that it has input(s) and outputs.
     *
     * @param  route                    the route
     * @throws IllegalArgumentException is thrown if the route is invalid
     */
    public static void sanityCheckRoute(RouteDefinition route) {
        ObjectHelper.notNull(route, "route");

        if (route.getInput() == null) {
            String msg = "Route has no inputs: " + route;
            if (route.getId() != null) {
                msg = "Route " + route.getId() + " has no inputs: " + route;
            }
            throw new IllegalArgumentException(msg);
        }

        if (route.getOutputs() == null || route.getOutputs().isEmpty()) {
            String msg = "Route has no outputs: " + route;
            if (route.getId() != null) {
                msg = "Route " + route.getId() + " has no outputs: " + route;
            }
            throw new IllegalArgumentException(msg);
        }
    }

    /**
     * Validates that top-level only definitions is not added in the wrong places, such as nested inside a splitter etc.
     */
    private static void validateTopLevel(List<ProcessorDefinition<?>> children) {
        for (ProcessorDefinition child : children) {
            // validate that top-level is only added on the route (eg top level)
            RouteDefinition route = ProcessorDefinitionHelper.getRoute(child);
            boolean parentIsRoute = child.getParent() == route;
            boolean parentIsAlreadyTop = child.getParent() == null || child.getParent().isTopLevelOnly();
            boolean nestedOnCompletion
                    = child instanceof OnCompletionDefinition && child.getParent() instanceof OnCompletionDefinition;
            if (nestedOnCompletion || (child.isTopLevelOnly() && !(parentIsRoute || parentIsAlreadyTop))) {
                throw new IllegalArgumentException(topLevelViolationMessage(child.getParent(), child));
            }
            if (child.getOutputs() != null && !child.getOutputs().isEmpty()) {
                validateTopLevel(child.getOutputs());
            }
        }
    }

    /**
     * The message of the error when a top-level only definition is added in the wrong place.
     */
    static String topLevelViolationMessage(ProcessorDefinition<?> parent, ProcessorDefinition<?> output) {
        if (parent instanceof OnCompletionDefinition && output instanceof OnCompletionDefinition) {
            return "An onCompletion cannot be nested inside another onCompletion. Write each global or route"
                   + " configuration onCompletion() as its own statement (inside a route, close the previous"
                   + " onCompletion() first with end()): " + output;
        }
        if (parent instanceof SagaDefinition && output instanceof TransactedDefinition) {
            return "The transacted cannot be inside a saga, as it applies to the entire route. Place the transacted before"
                   + " the saga: " + output;
        }
        if (parent instanceof SagaDefinition) {
            return "The output cannot be inside a saga, as it applies to the entire route (since Camel 4.25 a saga is a"
                   + " block that only covers its nested steps). Place it at the top of the route, before the saga: "
                   + output;
        }
        return "The output must be added as top-level on the route. Try moving " + output + " to the top of route.";
    }

    private static void initRouteInput() {
        // noop
    }

    private static void initParentAndErrorHandlerBuilder(
            CamelContext context, RouteDefinition route, ErrorHandlerDefinition errorHandler,
            List<OnExceptionDefinition> onExceptions) {

        if (errorHandler != null) {
            route.setErrorHandlerFactoryIfNull(errorHandler.getErrorHandlerType());
        } else if (context != null) {
            // let the route inherit the error handler builder from camel
            // context if none already set

            // must clone to avoid side effects while building routes using
            // multiple RouteBuilders
            ErrorHandlerFactory builder = context.getCamelContextExtension().getErrorHandlerFactory();
            if (builder != null) {
                ErrorHandlerFactory clone = builder.cloneBuilder();
                route.setErrorHandlerFactoryIfNull(clone);
            }
        }

        // init parent and error handler builder on the route
        initParent(route);

        // set the parent and error handler builder on the global on exceptions
        if (onExceptions != null) {
            for (OnExceptionDefinition global : onExceptions) {
                initParent(global);
            }
        }
    }

    private static void initOnExceptions(
            List<ProcessorDefinition<?>> abstracts, List<ProcessorDefinition<?>> upper,
            List<OnExceptionDefinition> onExceptions) {
        // add global on exceptions if any
        if (onExceptions != null && !onExceptions.isEmpty()) {
            for (OnExceptionDefinition output : onExceptions) {
                // these are context scoped on exceptions so set this flag
                output.setRouteScoped(false);
                // a route that is prepared again (adviceWith) has it already, as the first prepare merged it
                if (!containsInstance(abstracts, output)) {
                    abstracts.add(output);
                }
            }
        }

        // now add onExceptions to the route
        for (ProcessorDefinition output : abstracts) {
            if (output instanceof OnExceptionDefinition) {
                // on exceptions must be added at top, so the route flow is
                // correct as
                // on exceptions should be the first outputs

                // find the index to add the on exception, it should be in the
                // top
                // but it should add itself after any existing onException
                int index = 0;
                for (int i = 0; i < upper.size(); i++) {
                    ProcessorDefinition up = upper.get(i);
                    if (!(up instanceof OnExceptionDefinition)) {
                        index = i;
                        break;
                    } else {
                        index++;
                    }
                }
                upper.add(index, output);
            }
        }
    }

    private static void initInterceptors(
            CamelContext context, RouteDefinition route, List<ProcessorDefinition<?>> abstracts,
            List<ProcessorDefinition<?>> upper,
            List<InterceptDefinition> intercepts, List<InterceptFromDefinition> interceptFromDefinitions,
            List<InterceptSendToEndpointDefinition> interceptSendToEndpointDefinitions) {

        // Build an identity set of the passed-in (context-scoped) intercepts before merging the route's own abstracts.
        // Using identity (not equals) avoids false positives when two definitions are structurally equal.
        Set<Object> contextScoped = Collections.newSetFromMap(new IdentityHashMap<>());
        if (intercepts != null) {
            contextScoped.addAll(intercepts);
        }
        if (interceptFromDefinitions != null) {
            contextScoped.addAll(interceptFromDefinitions);
        }
        if (interceptSendToEndpointDefinitions != null) {
            contextScoped.addAll(interceptSendToEndpointDefinitions);
        }

        // Merge the route's own inline intercepts (from abstracts) into the shared lists — same as before the fix,
        // preserving the original single-pass insertion order.
        for (ProcessorDefinition processor : abstracts) {
            if (contextScoped.contains(processor)) {
                // a route that is prepared again (adviceWith) has it already, as the first prepare merged it
                continue;
            }
            if (processor instanceof InterceptSendToEndpointDefinition interceptSendToEndpointDefinition) {
                if (interceptSendToEndpointDefinitions == null) {
                    interceptSendToEndpointDefinitions = new ArrayList<>();
                }
                interceptSendToEndpointDefinitions.add(interceptSendToEndpointDefinition);
            } else if (processor instanceof InterceptFromDefinition interceptFromDefinition) {
                if (interceptFromDefinitions == null) {
                    interceptFromDefinitions = new ArrayList<>();
                }
                interceptFromDefinitions.add(interceptFromDefinition);
            } else if (processor instanceof InterceptDefinition interceptDefinition) {
                if (intercepts == null) {
                    intercepts = new ArrayList<>();
                }
                intercepts.add(interceptDefinition);
            }
        }

        doInitInterceptors(context, route, upper, intercepts, interceptFromDefinitions,
                interceptSendToEndpointDefinitions, contextScoped);
    }

    private static void doInitInterceptors(
            CamelContext context, RouteDefinition route, List<ProcessorDefinition<?>> upper,
            List<InterceptDefinition> intercepts,
            List<InterceptFromDefinition> interceptFromDefinitions,
            List<InterceptSendToEndpointDefinition> interceptSendToEndpointDefinitions,
            Set<Object> contextScoped) {

        // configure intercept
        if (intercepts != null && !intercepts.isEmpty()) {
            Set<InterceptDefinition> added = Collections.newSetFromMap(new IdentityHashMap<>());
            for (InterceptDefinition intercept : intercepts) {
                if (!added.add(intercept)) {
                    // the same intercept once, such as when a route is prepared again (adviceWith), and the intercept of
                    // a route configuration is both in the outputs of the route and merged again from the configuration
                    continue;
                }
                if (contextScoped.contains(intercept)) {
                    // mark as context-scoped so the YAML dumper can distinguish them from route-scoped intercepts
                    intercept.setRouteScoped(false);
                    // keep a reference on the route definition, so the YAML dumper can find the context-scoped intercepts
                    route.addContextScopedIntercept(intercept);
                }
                // init the parent
                initParent(intercept);
                // add as first output so intercept is handled before the actual
                // route and that gives
                // us the needed head start to init and be able to intercept all
                // the remaining processing steps
                upper.add(0, intercept);
            }
        }

        // configure intercept from
        if (interceptFromDefinitions != null && !interceptFromDefinitions.isEmpty()) {
            for (InterceptFromDefinition intercept : interceptFromDefinitions) {

                // should we only apply interceptor for a given endpoint uri
                boolean match = true;
                if (intercept.getUri() != null) {

                    // the uri can have property placeholders so resolve them
                    // first
                    String pattern;
                    try {
                        pattern = context.resolvePropertyPlaceholders(intercept.getUri());
                    } catch (Exception e) {
                        throw RuntimeCamelException.wrapRuntimeCamelException(e);
                    }
                    boolean isRefPattern = pattern.startsWith("ref*") || pattern.startsWith("ref:");

                    match = false;

                    // a bit more logic to lookup the endpoint as it can be
                    // uri/ref based
                    String uri = route.getInput().getEndpointUri();
                    // if the pattern is not a ref itself, then resolve the ref
                    // uris, so we can match the actual uri's with each other
                    if (!isRefPattern) {
                        if (uri != null && uri.startsWith("ref:")) {
                            // its a ref: so lookup the endpoint to get its url
                            String ref = uri.substring(4);
                            uri = CamelContextHelper.getMandatoryEndpoint(context, ref).getEndpointUri();
                        }
                    }

                    // the route input uri can have property placeholders, so set them
                    // as local properties on PropertiesComponent to have them resolved
                    Properties properties = null;
                    if (route.getTemplateParameters() != null && !route.getTemplateParameters().isEmpty()) {
                        properties = context.getTypeConverter().tryConvertTo(Properties.class, route.getTemplateParameters());
                    }
                    try {
                        if (properties != null) {
                            context.getPropertiesComponent().setLocalProperties(properties);
                        }
                        if (EndpointHelper.matchEndpoint(context, uri, pattern)) {
                            match = true;
                        }
                    } finally {
                        if (properties != null) {
                            context.getPropertiesComponent().setLocalProperties(null);
                        }
                    }
                }

                if (match) {
                    if (contextScoped.contains(intercept)) {
                        // mark as context-scoped so the YAML dumper can distinguish them from route-scoped intercepts
                        intercept.setRouteScoped(false);
                    }
                    // init the parent
                    initParent(intercept);
                    // add as first output so intercept is handled before the
                    // actual route and that gives
                    // us the needed head start to init and be able to intercept
                    // all the remaining processing steps
                    upper.add(0, intercept);
                }
            }
        }

        // configure intercept send to endpoint
        if (interceptSendToEndpointDefinitions != null && !interceptSendToEndpointDefinitions.isEmpty()) {
            for (InterceptSendToEndpointDefinition intercept : interceptSendToEndpointDefinitions) {
                intercept.afterPropertiesSet();
                if (contextScoped.contains(intercept)) {
                    // mark as context-scoped so the YAML dumper can distinguish them from route-scoped intercepts
                    intercept.setRouteScoped(false);
                }
                // init the parent
                initParent(intercept);
                // add as first output so intercept is handled before the actual
                // route and that gives
                // us the needed head start to init and be able to intercept all
                // the remaining processing steps
                upper.add(0, intercept);
            }
        }
    }

    private static void initOnCompletions(
            RouteDefinition route, List<ProcessorDefinition<?>> abstracts, List<ProcessorDefinition<?>> upper,
            List<OnCompletionDefinition> onCompletions) {
        List<OnCompletionDefinition> completions = new ArrayList<>();
        boolean routeScoped = false;

        // find the route scoped onCompletions
        for (ProcessorDefinition out : abstracts) {
            if (out instanceof OnCompletionDefinition onCompletionDefinition) {
                completions.add(onCompletionDefinition);
                // a route that is prepared again (adviceWith) has the global onCompletions already, as the first
                // prepare merged them, and they do not count as the route's own
                if (onCompletions == null || !containsInstance(onCompletions, onCompletionDefinition)) {
                    routeScoped = true;
                }
            }
        }

        // only add global onCompletion if there are no route already
        if (!routeScoped && onCompletions != null) {
            completions = onCompletions;
            // init the parent and record as context-scoped for the YAML dumper
            // NOTE: do NOT call setRouteScoped(false) here — routeScoped already drives runtime behaviour in
            // OnCompletionProcessor.shouldSkip() and OnCompletionReifier per-configuration dedup. Named route
            // configurations intentionally keep routeScoped=true (see CAMEL-25135). Instead, track them on the
            // route via a separate transient list that the YAML dumper can read without touching the runtime flag.
            for (OnCompletionDefinition global : completions) {
                route.addContextScopedOnCompletion(global);
                initParent(global);
            }
        } else if (onCompletions != null) {
            // the global onCompletions that an earlier prepare merged are kept, and still context-scoped
            for (OnCompletionDefinition completion : completions) {
                if (containsInstance(onCompletions, completion)) {
                    route.addContextScopedOnCompletion(completion);
                }
            }
        }

        // are there any completions to init at all?
        if (completions.isEmpty()) {
            return;
        }

        upper.addAll(completions);
    }

    private static boolean containsInstance(List<?> list, Object element) {
        for (Object o : list) {
            if (o == element) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds a copy of the transacted of a route configuration as the first output of the route, unless the route already
     * has one of its own, or from an earlier prepare (adviceWith). A copy, as the definition gets the steps of the
     * route as its outputs.
     * <p>
     * Routes created from the Rest DSL and from Kamelets are skipped: they are called from other routes (a rest route
     * calls its direct route, which gets the transacted, a Kamelet route is called by the route that uses the Kamelet),
     * so the transacted would otherwise be applied twice to one exchange. A rest route that inlines its direct route
     * (the default) gets it with the steps of that route, and the routes that use the same Kamelet can share one
     * Kamelet route.
     */
    private static void addRouteConfigurationTransacted(RouteDefinition route, TransactedDefinition definition) {
        if (definition == null) {
            return;
        }
        if (definition.getOutputs() != null && !definition.getOutputs().isEmpty()) {
            RouteConfigurationDefinition config = definition.getRouteConfiguration();
            String id = config != null && config.getId() != null ? config.getId() : "<default>";
            throw new IllegalArgumentException(
                    "The " + definition.getShortName() + " of route configuration " + id
                                               + " cannot have steps, as it wraps the steps of the routes it applies to");
        }
        if (Boolean.TRUE.equals(route.isRest()) || Boolean.TRUE.equals(route.isKamelet())) {
            return;
        }
        if (containsTransacted(route.getOutputs())) {
            return;
        }
        ProcessorDefinition<?> copy = definition.copyDefinition();
        // each route gets its own copy, so a custom id of the definition would be the same node id in every route
        copy.setGeneratedId(null);
        copy.setParent(route);
        route.getOutputs().add(0, copy);
    }

    /**
     * Whether the outputs have a transacted. Other top-level only definitions (such as onCompletion or onException) are
     * not looked into, as a transacted there does not wrap the route.
     */
    private static boolean containsTransacted(List<ProcessorDefinition<?>> outputs) {
        for (ProcessorDefinition<?> output : outputs) {
            if (output instanceof TransactedDefinition) {
                return true;
            }
        }
        return false;
    }

    private static void initTransacted(
            List<ProcessorDefinition<?>> outputs, List<ProcessorDefinition<?>> abstracts,
            List<ProcessorDefinition<?>> lower) {
        TransactedDefinition transacted = null;

        for (ProcessorDefinition<?> type : abstracts) {
            if (type instanceof TransactedDefinition transactedDefinition) {
                if (transacted == null) {
                    transacted = transactedDefinition;
                } else {
                    throw new IllegalArgumentException("The route can only have one transacted defined");
                }
            }
        }

        if (transacted == null) {
            return;
        }

        // the transacted wraps the entire route, so the regular outputs are moved into it, and they keep the order
        // they are written in: the outputs before the transacted, then its own nested outputs (the XML and YAML DSL
        // can have nested steps), then the outputs after it
        List<ProcessorDefinition<?>> steps = new ArrayList<>();
        for (ProcessorDefinition<?> output : outputs) {
            if (output == transacted) {
                steps.addAll(output.getOutputs());
            } else if (!output.isAbstract()) {
                steps.add(output);
            }
        }

        // the moved steps get their new parent, as adviceWith follows the parent of a step to find the outputs it
        // belongs to
        transacted.getOutputs().clear();
        transacted.getOutputs().addAll(steps);
        for (ProcessorDefinition<?> step : steps) {
            step.setParent(transacted);
        }

        // and add it as the single output
        lower.clear();
        lower.add(transacted);
    }

    /**
     * Force assigning ids to the given node and all its children (recursively).
     * <p>
     * This is needed when doing tracing or the likes, where each node should have its id assigned so the tracing can
     * pinpoint exactly.
     *
     * @param context   the camel context
     * @param processor the node
     */
    public static void forceAssignIds(CamelContext context, final ProcessorDefinition processor) {
        // force id on the child
        processor.idOrCreate(context.getCamelContextExtension().getContextPlugin(NodeIdFactory.class));

        // if there was a custom id assigned, then make sure to support property
        // placeholders
        if (processor.hasCustomIdAssigned()) {
            try {
                final String originalId = processor.getId();
                String id = context.resolvePropertyPlaceholders(originalId);
                // only set id if its changed, such as we did property
                // placeholder
                if (!originalId.equals(id)) {
                    processor.setId(id);
                }
            } catch (Exception e) {
                throw RuntimeCamelException.wrapRuntimeCamelException(e);
            }
        }

        for (NamedNode child : ((NamedNode) processor).getChildren()) {
            if (child instanceof ProcessorDefinition<?> pd) {
                forceAssignIds(context, pd);
            } else if (child instanceof OptionalIdentifiedDefinition<?> oid) {
                oid.idOrCreate(context.getCamelContextExtension().getContextPlugin(NodeIdFactory.class));
                for (NamedNode grandchild : child.getChildren()) {
                    if (grandchild instanceof ProcessorDefinition<?> gpd) {
                        forceAssignIds(context, gpd);
                    }
                }
            }
        }
    }

    public static void forceAssignIds(CamelContext context, final FromDefinition input) {
        // force id on input
        if (input != null) {
            input.idOrCreate(context.getCamelContextExtension().getContextPlugin(NodeIdFactory.class));
        }
    }

    public static String getRouteMessage(String route) {
        // cut the route after 60 chars, so it won't be too big in the message
        // users just need to be able to identify the route, so they know where to look
        if (route.length() > 60) {
            route = route.substring(0, 60) + "...";
        }

        // ensure to sanitize uri's in the route, so we do not show sensitive information such as passwords
        route = URISupport.sanitizeUri(route);
        return route;
    }

    public static Predicate<RouteConfigurationDefinition> routesByIdOrPattern(
            RouteDefinition route, String id) {
        return g -> {
            if (route.getRouteConfigurationId() != null) {
                // if the route has a route configuration assigned then use pattern matching
                return PatternHelper.matchPattern(g.getId(), id);
            } else {
                // global configurations have no id assigned or is a wildcard
                return g.getId() == null || g.getId().equals(id);
            }
        };
    }

    /**
     * Gathers the definitions of the route configurations that match the route, without their transacted.
     *
     * @param route          the route the configurations apply to
     * @param gcErrorHandler receives the last error handler found in the matching route configurations
     * @param oe             receives the onException definitions of the matching route configurations
     * @param icp            receives the intercept definitions of the matching route configurations
     * @param ifrom          receives the interceptFrom definitions of the matching route configurations
     * @param ito            receives the interceptSendToEndpoint definitions of the matching route configurations
     * @param oc             receives the onCompletion definitions of the matching route configurations
     * @see                  #getRouteConfigurationDefinitionConsumer(RouteDefinition, AtomicReference, List, List,
     *                       List, List, List, AtomicReference)
     */
    public static Consumer<RouteConfigurationDefinition> getRouteConfigurationDefinitionConsumer(
            RouteDefinition route, AtomicReference<ErrorHandlerDefinition> gcErrorHandler, List<OnExceptionDefinition> oe,
            List<InterceptDefinition> icp, List<InterceptFromDefinition> ifrom, List<InterceptSendToEndpointDefinition> ito,
            List<OnCompletionDefinition> oc) {
        return getRouteConfigurationDefinitionConsumer(route, gcErrorHandler, oe, icp, ifrom, ito, oc, new AtomicReference<>());
    }

    /**
     * Gathers the definitions of the route configurations that match the route.
     *
     * @param route          the route the configurations apply to
     * @param gcErrorHandler receives the last error handler found in the matching route configurations
     * @param oe             receives the onException definitions of the matching route configurations
     * @param icp            receives the intercept definitions of the matching route configurations
     * @param ifrom          receives the interceptFrom definitions of the matching route configurations
     * @param ito            receives the interceptSendToEndpoint definitions of the matching route configurations
     * @param oc             receives the onCompletion definitions of the matching route configurations
     * @param transacted     receives the last transacted found in the matching route configurations, to be applied to
     *                       the route after all configurations have been visited
     */
    public static Consumer<RouteConfigurationDefinition> getRouteConfigurationDefinitionConsumer(
            RouteDefinition route, AtomicReference<ErrorHandlerDefinition> gcErrorHandler, List<OnExceptionDefinition> oe,
            List<InterceptDefinition> icp, List<InterceptFromDefinition> ifrom, List<InterceptSendToEndpointDefinition> ito,
            List<OnCompletionDefinition> oc, AtomicReference<TransactedDefinition> transacted) {
        return g -> {
            // there can only be one global error handler, so override previous, meaning
            // that we will pick the last in the sort (take precedence)
            if (g.getErrorHandler() != null) {
                gcErrorHandler.set(g.getErrorHandler());
            }
            // the same for the transacted: the last one takes precedence
            if (g.getTransacted() != null) {
                linkRouteConfiguration(g, List.of(g.getTransacted()));
                transacted.set(g.getTransacted());
            }

            String aid = g.getId() == null ? "<default>" : g.getId();
            // remember the id that was used on the route
            route.addAppliedRouteConfigurationId(aid);
            // the YAML and XML DSLs set these definitions as a list instead of using the fluent
            // RouteConfigurationDefinition methods, so link them to the route configuration here, which lets the
            // dumpers tell them apart from top-level ones, also after the configuration is replaced (CAMEL-28098)
            linkRouteConfiguration(g, g.getOnExceptions());
            linkRouteConfiguration(g, g.getIntercepts());
            linkRouteConfiguration(g, g.getInterceptFroms());
            linkRouteConfiguration(g, g.getInterceptSendTos());
            oe.addAll(g.getOnExceptions());
            icp.addAll(g.getIntercepts());
            ifrom.addAll(g.getInterceptFroms());
            ito.addAll(g.getInterceptSendTos());
            for (OnCompletionDefinition def : g.getOnCompletions()) {
                if (def.getRouteConfiguration() == null) {
                    // the YAML and XML DSLs set the onCompletions as a list instead of using the fluent
                    // RouteConfigurationDefinition.onCompletion(), so link them here the same way (CAMEL-25420)
                    def.setRouteConfiguration(g);
                    if (g.getId() == null || "*".equals(g.getId())) {
                        def.setRouteScoped(false);
                    }
                }
            }
            oc.addAll(g.getOnCompletions());
        };
    }

    private static void linkRouteConfiguration(
            RouteConfigurationDefinition config, List<? extends ProcessorDefinition<?>> definitions) {
        if (definitions != null) {
            for (ProcessorDefinition<?> def : definitions) {
                if (def.getRouteConfiguration() == null) {
                    def.setRouteConfiguration(config);
                }
            }
        }
    }
}
