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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.List;

import org.apache.camel.dsl.jbang.core.commands.ai.About;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The systems an integration sent to that its routes do not name, as the http-client example has them: check-stock
 * calls the stock service with a toD per SKU, and stock-service answers its REST calls.
 */
class ObservedOutsTest {

    @Test
    void theUrisAToDBuiltForOneServiceAreOneLine() {
        IntegrationInfo info = new IntegrationInfo();
        info.endpoints.add(endpoint("check-stock", "in", "file://orders?noop=true", "remote", 3));
        info.endpoints.add(endpoint("check-stock", "out",
                "http://localhost:8080/stock/CAMEL-MUG?throwExceptionOnFailure=false", "remote", 3));
        info.endpoints.add(endpoint("check-stock", "out",
                "http://localhost:8080/stock/CAMEL-TSHIRT?throwExceptionOnFailure=false", "remote", 2));
        info.endpoints.add(endpoint("check-stock", "out",
                "http://localhost:8080/stock/CAMEL-CAP?throwExceptionOnFailure=false", "remote", 1));
        // the reply of the REST route is no system it sends to
        info.endpoints.add(endpoint("stock-service", "in", "platform-http:///stock/%7Bsku%7D", "remote", 6));
        info.endpoints.add(endpoint("stock-service", "out", "platform-http:///stock/%7Bsku%7D", "remote", 6));
        // nor a call to another route, or a log
        info.endpoints.add(endpoint("check-stock", "out", "direct://picking", "internal", 3));

        List<About.Out> outs = ObservedOuts.of(info, List.of());

        assertThat(outs).extracting(About.Out::category, About.Out::uri, About.Out::route)
                .containsExactly(tuple("http", "http://localhost:8080/stock/…", "check-stock"));
        // the line has the calls of the three URIs
        assertThat(AboutView.outHits(info, outs.get(0).uri(), "check-stock")).isEqualTo(6);
    }

    @Test
    void anOutTheRoutesNameIsNotTwice() {
        IntegrationInfo info = new IntegrationInfo();
        info.endpoints.add(endpoint("audit", "out", "kafka:audit?brokers=localhost:9092", "remote", 4));

        assertThat(ObservedOuts.of(info, List.of(new About.Out("messaging", "kafka:audit", "out", "audit")))).isEmpty();
        // one URI of a service is its own line
        assertThat(ObservedOuts.of(info, List.of())).extracting(About.Out::uri).containsExactly("kafka:audit");
    }

    @Test
    void anOutTheRuntimeHasEncodedIsTheOneOfTheRoutes() {
        // contracts/openapi-client: the route names rest-openapi:stock-api.json#reserveStock, the runtime counts it
        // as rest-openapi://stock-api.json%23reserveStock
        IntegrationInfo info = new IntegrationInfo();
        info.endpoints.add(endpoint("reserve-order-lines", "out", "rest-openapi://stock-api.json%23reserveStock",
                "remote", 6));
        List<About.Out> known = List.of(new About.Out(
                "http", "rest-openapi:stock-api.json#reserveStock", "out",
                "reserve-order-lines"));

        assertThat(ObservedOuts.of(info, known)).isEmpty();
        assertThat(AboutView.outHits(info, "rest-openapi:stock-api.json#reserveStock", "reserve-order-lines"))
                .isEqualTo(6);
    }

    @Test
    void anOutWithAPlaceholderIsTheOneTheRuntimeResolved() {
        // fail-well/chaos: the route names http:localhost:{{camel.server.port}}/payment, the runtime counts it as
        // http://localhost:8080/payment
        IntegrationInfo info = new IntegrationInfo();
        info.endpoints.add(endpoint("orders", "out", "http://localhost:8080/payment", "remote", 68));
        List<About.Out> known = List.of(new About.Out("http", "http:localhost:{{camel.server.port}}/payment", "out", "orders"));

        assertThat(ObservedOuts.of(info, known)).isEmpty();
        assertThat(AboutView.outHits(info, "http:localhost:{{camel.server.port}}/payment", "orders")).isEqualTo(68);
        // the placeholder is the port, not the rest of the URI
        assertThat(ObservedOuts.matches("http:localhost:{{camel.server.port}}/payment", "http:localhost:8080/refund"))
                .isFalse();
    }

    @Test
    void anHttpCallWithAPathOfItsOwnIsCountedByTheHost() {
        // CAMEL-29093: the toD and the enrich send to the host, and have the path in a header
        IntegrationInfo info = new IntegrationInfo();
        info.endpoints.add(endpoint("order", "out", "http://localhost:8080", "remote", 9));
        info.endpoints.add(endpoint("other", "out", "http://localhost:8080", "remote", 1));
        info.endpoints.add(endpoint("order", "out", "jms://audit-EU", "remote", 4));
        RouteInfo route = new RouteInfo();
        route.routeId = "order";
        route.processors.add(step("http://localhost:8080/stock/${header.id}?throwExceptionOnFailure=false", 5));
        route.processors.add(step("http://localhost:8080/customers", 4));
        info.routes.add(route);
        List<About.Out> known = List.of(
                new About.Out("http", "http:localhost:8080/stock/${header.id}", "out", "order"),
                new About.Out("http", "http:localhost:8080/customers", "out", "order"),
                new About.Out("messaging", "jms:audit-${header.country}", "out", "order"));

        // the other route does not name it
        assertThat(ObservedOuts.of(info, known)).extracting(About.Out::route).containsExactly("other");
        assertThat(AboutView.outHits(info, "http:localhost:8080/stock/${header.id}", "order")).isEqualTo(5);
        assertThat(AboutView.outHits(info, "http:localhost:8080/customers", "order")).isEqualTo(4);
        assertThat(AboutView.outHits(info, "jms:audit-${header.country}", "order")).isEqualTo(4);
    }

    private static ProcessorInfo step(String uri, long total) {
        ProcessorInfo p = new ProcessorInfo();
        p.uri = uri;
        p.total = total;
        return p;
    }

    @Test
    void theServiceOfAUriIsAllButItsLastSegment() {
        assertThat(ObservedOuts.group("http://localhost:8080/stock/CAMEL-MUG")).isEqualTo("http://localhost:8080/stock/");
        assertThat(ObservedOuts.group("http://localhost:8080")).isEqualTo("http://localhost:8080");
        assertThat(ObservedOuts.group("kafka:audit")).isEqualTo("kafka:audit");
    }

    private static EndpointInfo endpoint(String routeId, String direction, String uri, String scope, long hits) {
        EndpointInfo ep = new EndpointInfo();
        ep.routeId = routeId;
        ep.direction = direction;
        ep.uri = uri;
        ep.scope = scope;
        ep.hits = hits;
        return ep;
    }
}
