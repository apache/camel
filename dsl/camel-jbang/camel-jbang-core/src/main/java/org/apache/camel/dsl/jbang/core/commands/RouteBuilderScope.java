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
package org.apache.camel.dsl.jbang.core.commands;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.java.in.JavaParseResult;
import org.apache.camel.model.ErrorHandlerDefinition;
import org.apache.camel.model.InterceptFromDefinition;
import org.apache.camel.model.ModelCamelContext;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.RouteTemplateDefinition;
import org.apache.camel.model.RoutesDefinition;
import org.apache.camel.model.errorhandler.ErrorHandlerHelper;
import org.apache.camel.model.rest.RestDefinition;
import org.apache.camel.spi.Resource;

/**
 * What a Java route builder declares for all its routes in {@code configure()} (onException, errorHandler, onCompletion
 * and the intercepts), for routes read without running them: a running Camel merges them into each route when the route
 * is prepared, so adding only the routes to a CamelContext loses them (CAMEL-28953).
 */
final class RouteBuilderScope {

    private RouteBuilderScope() {
    }

    /**
     * Merges what the route builder declares for all its routes into each of them, as when they run. To be called
     * before any route configuration is added to the context, as those are dumped on their own.
     */
    static void prepare(ModelCamelContext context, JavaParseResult result, Resource resource) {
        // a property placeholder is kept as it is, as there are no properties
        context.getPropertiesComponent().setIgnoreMissingProperty(true);
        for (RoutesDefinition routes : result.routeBuilders()) {
            routes.setCamelContext(context);
            routes.setResource(resource);
            routes.getRoutes().forEach(routes::prepareRoute);
        }
    }

    /**
     * The routes a running Camel makes of the Rest DSL, one for each operation, with what the route builder declares
     * for all its routes merged into them. To be called after {@link #prepare}, and also before any route configuration
     * is added to the context.
     *
     * @param unread gets each rest that has no routes, as it fails when it runs too (such as the same operation twice)
     */
    static List<RouteDefinition> restRoutes(
            ModelCamelContext context, JavaParseResult result, Resource resource, List<String> unread) {
        // an operation calls its direct route: when they run that route may be inlined, and only one operation can
        // then call it
        context.getRestConfiguration().setInlineRoutes(false);
        List<RouteDefinition> answer = new ArrayList<>();
        for (int i = 0; i < result.restBuilders().size(); i++) {
            RoutesDefinition builder = result.routeBuilders().get(i);
            for (RestDefinition rest : result.restBuilders().get(i).getRests()) {
                try {
                    List<RouteDefinition> routes = rest.asRouteDefinition(context);
                    routes.forEach(builder::prepareRoute);
                    answer.addAll(routes);
                } catch (IllegalArgumentException e) {
                    String path = rest.getPath() != null ? rest.getPath() : "";
                    unread.add(resource.getLocation() + ":" + rest.getLineNumber()
                               + " rest(" + path + ") ("
                               + e.getMessage() + ")");
                }
            }
        }
        return answer;
    }

    /**
     * Puts the error handler of the route builder (or the top-level one of a YAML file) on each route, for XML and
     * Java, which have it there. The YAML writer does this itself: it writes a top-level error handler when all the
     * routes have the same.
     */
    static void errorHandlerOnEachRoute(CamelContext context, List<RouteDefinition> routes) {
        for (RouteDefinition route : routes) {
            ErrorHandlerDefinition inherited = ErrorHandlerHelper.inheritedErrorHandler(context, route);
            if (inherited != null) {
                route.setErrorHandler(inherited);
            }
        }
    }

    /** As {@link #errorHandlerOnEachRoute}, for the routes of the route templates. */
    static void errorHandlerOnEachTemplate(CamelContext context, List<RouteTemplateDefinition> templates) {
        errorHandlerOnEachRoute(context, templates.stream().map(RouteTemplateDefinition::getRoute).toList());
    }

    /**
     * Why it is not known which routes an interceptFrom is for, or null when it is: its pattern, or the uri of a route,
     * has a property placeholder, and there are no properties when the routes are not run.
     */
    static String unknownInterceptFrom(JavaParseResult result) {
        for (RoutesDefinition routes : result.routeBuilders()) {
            for (InterceptFromDefinition intercept : routes.getInterceptFroms()) {
                String pattern = intercept.getUri();
                if (pattern == null) {
                    continue;
                }
                if (pattern.contains("{{")) {
                    return "interceptFrom(\"" + pattern + "\") has a property placeholder";
                }
                for (RouteDefinition route : routes.getRoutes()) {
                    String uri = route.getInput() != null ? route.getInput().getEndpointUri() : null;
                    if (uri != null && uri.contains("{{")) {
                        return "interceptFrom(\"" + pattern + "\") may be for from(\"" + uri
                               + "\"), which has a property placeholder";
                    }
                }
            }
        }
        return null;
    }

    /**
     * What to know about the routes written: the statements of the route builders which are no route and were not read,
     * such as {@code super.configure()}, as they may declare something for all the routes; and in YAML, where what is
     * declared for all routes is for the whole file, that it was of one of several route builders.
     */
    static List<String> notes(JavaParseResult result, String fileName, String format) {
        List<String> notes = new ArrayList<>();
        for (JavaParseResult.Unresolved u : result.ignored()) {
            String note = fileName + ":" + u.line() + " was not read, and may have error handling or other settings for all"
                          + " the routes: " + u.text();
            if (!notes.contains(note)) {
                notes.add(note);
            }
        }
        long withRoutes = result.routeBuilders().stream().filter(r -> !r.getRoutes().isEmpty()).count();
        if ("yaml".equals(format) && withRoutes > 1
                && result.routeBuilders().stream().anyMatch(RouteBuilderScope::declaresForAllRoutes)) {
            notes.add(fileName + " has several route builders: the onException, onCompletion and intercepts of one of them"
                      + " apply to all the routes of the YAML file");
        }
        return notes;
    }

    private static boolean declaresForAllRoutes(RoutesDefinition routes) {
        return !routes.getOnExceptions().isEmpty() || !routes.getOnCompletions().isEmpty()
                || !routes.getIntercepts().isEmpty() || !routes.getInterceptFroms().isEmpty()
                || !routes.getInterceptSendTos().isEmpty();
    }
}
