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
package org.apache.camel.java.in;

import java.util.List;

import org.apache.camel.model.RouteConfigurationsDefinition;
import org.apache.camel.model.RouteTemplatesDefinition;
import org.apache.camel.model.RoutesDefinition;
import org.apache.camel.model.rest.RestConfigurationDefinition;
import org.apache.camel.model.rest.RestsDefinition;

/**
 * The model read from a Java DSL source by {@link LwJavaParser}, and what could not be read. A result with unresolved
 * parts is partial: the model has a marked placeholder ({@link LwJavaParser#UNRESOLVED_PREFIX}) where a value was not
 * known, or lacks a step that could not be built.
 *
 * @param routes              the routes
 * @param rests               the REST services
 * @param routeTemplates      the route templates
 * @param routeConfigurations the route configurations
 * @param unresolved          what was not understood, in source order
 * @param ignored             the statements of a route builder that are not a route and were not read, in source order:
 *                            a helper class given the builder, {@code super.configure()}, a setting of the CamelContext
 *                            ({@link #NOT_A_ROUTE}), and a call of a helper method of the builder, which is in
 *                            {@code unresolved} too, as is a statement with {@code from(} or {@code rest(}, which may
 *                            hold a route that was not read. Otherwise the routes read are as written, so the result
 *                            can be complete all the same; a caller that must know everything a route builder does must
 *                            not pass over them, as running them could change the routes (an error handler for all of
 *                            them).
 * @param routeBuilders       the routes of each route builder of the source on its own, in source order: what a route
 *                            builder declares for all its routes (onException, intercepts, onCompletion) is for its own
 *                            routes only, where {@code routes} has those of all the route builders together. The routes
 *                            are the same objects as in {@code routes}.
 * @param restConfigurations  the rest configuration of each route builder that has one, in source order
 * @param restBuilders        the rests of each route builder of the source on its own, in the order of
 *                            {@code routeBuilders}. The rests are the same objects as in {@code rests}.
 */
public record JavaParseResult(
        RoutesDefinition routes, RestsDefinition rests, RouteTemplatesDefinition routeTemplates,
        RouteConfigurationsDefinition routeConfigurations, List<Unresolved> unresolved, List<Unresolved> ignored,
        List<RoutesDefinition> routeBuilders, List<RestConfigurationDefinition> restConfigurations,
        List<RestsDefinition> restBuilders) {

    /** Why a statement is {@link #ignored()}. */
    public static final String NOT_A_ROUTE = "a statement that is not a route, which the parser does not read";
    /** Why a superclass is {@link #ignored()}: one other than a route builder of Camel. */
    public static final String NOT_A_BUILDER = "a superclass that is not a route builder of Camel, whose constructor,"
                                               + " fields and methods the parser does not read";

    /** A result without ignored statements. */
    public JavaParseResult(RoutesDefinition routes, RestsDefinition rests, RouteTemplatesDefinition routeTemplates,
                           RouteConfigurationsDefinition routeConfigurations, List<Unresolved> unresolved) {
        this(routes, rests, routeTemplates, routeConfigurations, unresolved, List.of());
    }

    /** A result of a source with one route builder. */
    public JavaParseResult(RoutesDefinition routes, RestsDefinition rests, RouteTemplatesDefinition routeTemplates,
                           RouteConfigurationsDefinition routeConfigurations, List<Unresolved> unresolved,
                           List<Unresolved> ignored) {
        this(routes, rests, routeTemplates, routeConfigurations, unresolved, ignored, List.of(routes), List.of(),
             List.of(rests));
    }

    /**
     * A part of the source the parser could not turn into the model.
     *
     * @param line   the line in the source
     * @param text   the source text of the part
     * @param reason why, such as "a lambda" or "no such DSL method"
     */
    public record Unresolved(int line, String text, String reason) {
    }

    /**
     * Whether an unresolved part is a statement that sets up the CamelContext (components, beans) in
     * {@code configure()}: not a route, so no route is partial because of it.
     */
    public static boolean configuresTheContext(Unresolved u) {
        return ChainReplayer.CONFIGURES_THE_CONTEXT.equals(u.reason());
    }

    /** Whether everything was read: no placeholders, no missing steps. */
    public boolean isComplete() {
        return unresolved.isEmpty();
    }
}
