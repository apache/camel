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
import java.util.List;
import java.util.Map;

import org.apache.camel.Route;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RoutePolicy;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.throttling.ThrottlingExceptionRoutePolicy;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "circuit-breaker",
            description = "The circuit breaker route policies (ThrottlingExceptionRoutePolicy) of the routes, with their state and the number of successful and failed exchanges")
public class CircuitBreakerDevConsole extends AbstractDevConsole {

    public record Entry(
            @Metadata(description = "The route ID") String routeId,
            @Metadata(description = "The state of the circuit: closed, half opened or opened") String state,
            @Metadata(description = "Number of exchanges that completed without failure since the circuit was last closed") int successfulCalls,
            @Metadata(description = "Number of exchanges that failed since the circuit was last closed") int failedCalls) {
    }

    public record Response(
            @Metadata(description = "The circuit breaker route policies, one per route that has one") List<Entry> circuitBreakers) {
    }

    public CircuitBreakerDevConsole() {
        super("camel", "circuit-breaker", "Circuit Breaker",
              "The circuit breaker route policies (ThrottlingExceptionRoutePolicy) of the routes, with their state and the number of successful and failed exchanges");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        for (Route route : getCamelContext().getRoutes()) {
            for (RoutePolicy rp : route.getRoutePolicyList()) {
                if (rp instanceof ThrottlingExceptionRoutePolicy cb) {
                    String rid = route.getRouteId();
                    String state = cb.getStateAsString();
                    int sc = cb.getSuccess();
                    int fc = cb.getFailures();
                    String lastFailure = cb.getLastFailure() > 0 ? TimeUtils.printSince(cb.getLastFailure()) : "n/a";
                    sb.append(String.format("    %s: %s (success: %d failure: %d last-failure: %s)%n", rid, state, sc, fc,
                            lastFailure));
                }
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        List<Entry> entries = new ArrayList<>();
        for (Route route : getCamelContext().getRoutes()) {
            for (RoutePolicy rp : route.getRoutePolicyList()) {
                if (rp instanceof ThrottlingExceptionRoutePolicy cb) {
                    entries.add(new Entry(route.getRouteId(), cb.getStateAsString(), cb.getSuccess(), cb.getFailures()));
                }
            }
        }

        Response response = new Response(entries);
        return JsonRecordSupport.toJsonObject(response);
    }
}
