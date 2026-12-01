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
package org.apache.camel.impl.engine;

import org.apache.camel.CamelContext;
import org.apache.camel.NamedNode;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RoutePolicy;
import org.apache.camel.spi.RoutePolicyFactory;
import org.apache.camel.support.PatternHelper;

/**
 * {@link org.apache.camel.spi.RoutePolicyFactory} which executes for a duration and then triggers an action.
 * <p>
 * This can be used to stop a set of routes (or CamelContext) after they have processed a number of messages, or have
 * been running for N seconds.
 */
@Metadata(label = "bean",
          description = "Adds a DurationRoutePolicy to each route, or to the routes that fromRouteId selects, which performs"
                        + " an action, such as stopping the route, once the route has completed a number of exchanges or"
                        + " has run for a number of seconds.",
          annotations = { "interfaceName=org.apache.camel.spi.RoutePolicyFactory" })
@Configurer(metadataOnly = true)
public class DurationRoutePolicyFactory implements RoutePolicyFactory {

    @Metadata(description = "A pattern of the ids of the routes to add the policy to: an exact route id, a wildcard such"
                            + " as order* or a regular expression. When not set, all the routes.")
    private String fromRouteId;
    @Metadata(description = "The number of seconds, counted from the initialization of the route at startup, after which"
                            + " the action is performed. 0 (the default) means no time limit; at least one of maxSeconds and"
                            + " maxMessages must be set.")
    private int maxSeconds;
    @Metadata(description = "The number of exchanges the route completes (successfully or not) after which the action is"
                            + " performed. 0 (the default) means no limit; at least one of maxSeconds and maxMessages must be"
                            + " set.")
    private int maxMessages;
    @Metadata(description = "The action to perform: STOP_CAMEL_CONTEXT stops the CamelContext, STOP_ROUTE stops the route,"
                            + " SUSPEND_ROUTE suspends the route, and SUSPEND_ALL_ROUTES suspends the CamelContext with all"
                            + " its routes.",
              enums = "STOP_CAMEL_CONTEXT,STOP_ROUTE,SUSPEND_ROUTE,SUSPEND_ALL_ROUTES",
              defaultValue = "STOP_ROUTE")
    private DurationRoutePolicy.Action action = DurationRoutePolicy.Action.STOP_ROUTE;

    @Override
    public RoutePolicy createRoutePolicy(CamelContext camelContext, String routeId, NamedNode route) {
        DurationRoutePolicy policy = null;

        if (fromRouteId == null || PatternHelper.matchPattern(routeId, fromRouteId)) {
            policy = new DurationRoutePolicy(camelContext, routeId);
            policy.setMaxMessages(maxMessages);
            policy.setMaxSeconds(maxSeconds);
            policy.setAction(action);
        }

        return policy;
    }

    public String getFromRouteId() {
        return fromRouteId;
    }

    /**
     * A pattern of the ids of the routes to add the policy to: an exact route id, a wildcard such as order* or a
     * regular expression. When not set, all the routes.
     *
     * @see PatternHelper#matchPattern(String, String)
     */
    public void setFromRouteId(String fromRouteId) {
        this.fromRouteId = fromRouteId;
    }

    public int getMaxMessages() {
        return maxMessages;
    }

    /**
     * The number of exchanges the route completes (successfully or not) after which the action is performed. 0 (the
     * default) means no limit; at least one of maxSeconds and maxMessages must be set.
     */
    public void setMaxMessages(int maxMessages) {
        this.maxMessages = maxMessages;
    }

    public int getMaxSeconds() {
        return maxSeconds;
    }

    /**
     * The number of seconds, counted from the initialization of the route at startup, after which the action is
     * performed. 0 (the default) means no time limit; at least one of maxSeconds and maxMessages must be set.
     */
    public void setMaxSeconds(int maxSeconds) {
        this.maxSeconds = maxSeconds;
    }

    public DurationRoutePolicy.Action getAction() {
        return action;
    }

    /**
     * The action to perform: STOP_CAMEL_CONTEXT stops the CamelContext, STOP_ROUTE stops the route, SUSPEND_ROUTE
     * suspends the route, and SUSPEND_ALL_ROUTES suspends the CamelContext with all its routes.
     */
    public void setAction(DurationRoutePolicy.Action action) {
        this.action = action;
    }

}
