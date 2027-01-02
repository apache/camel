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
package org.apache.camel.component.chaos;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * CAMEL-26806: chaos suggests a service of camel infra that the routes use, to go down and to hang, for those routes: a
 * route uses it when its input or a send of it is on an address of the service (the brokers of Kafka on
 * localhost:9092).
 */
class ChaosServiceSuggestTest extends ChaosTestSupport {

    @TempDir
    Path camelDir;

    private FakeServices services;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.addComponent("broker", new TestBrokerComponent());
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // orders sends to the kafka of camel infra, and shipping consumes from it
                from("direct:orders").routeId("orders").to("broker:orders");
                from("broker:orders").routeId("shipping").to("mock:shipped");
                // a broker elsewhere, and a route of its own
                from("direct:audit").routeId("audit").to("broker:audit?address=kafka.example.com:9092");
                from("direct:ping").routeId("ping").to("mock:pong");
                // nats of camel infra, consumed only
                from("broker:events?address=nats://localhost:4222").routeId("events").to("mock:events");
            }
        };
    }

    @BeforeEach
    void camelInfraRunsKafkaAndNats() throws Exception {
        services = FakeServices.kafka(camelDir);
        services.write("infra-nats-4343.json", "{\"containerId\": \"nats00000000\", \"servers\": \"nats://localhost:4222\"}");
        services.states.put("nats00000000", FakeServices.RUNNING);
        chaos().lifecycle().services(services);
    }

    private List<ChaosAdvisor.Suggestion> ofService(String service) {
        return ChaosAdvisor.suggest(context, services).stream()
                .filter(s -> s.kind() == ChaosAdvisor.Kind.SERVICE && s.rule().startsWith("service=" + service + " "))
                .toList();
    }

    @Test
    void aServiceTheRoutesUseGoesDownAndHangs() {
        List<ChaosAdvisor.Suggestion> kafka = ofService("kafka");

        assertThat(kafka).extracting(ChaosAdvisor.Suggestion::rule).containsExactly(
                "service=kafka lifecycle action=stop duration=20s expect=orders:failed<=0 within=1m",
                "service=kafka stall duration=10s expect=orders:failed<=0 within=1m");
        ChaosAdvisor.Suggestion down = kafka.get(0);
        assertThat(down.recipe()).isEqualTo("service-down");
        assertThat(down.route()).isEqualTo("orders");
        // the routes that use it, not the one on another broker
        assertThat(down.routes()).containsExactly("orders", "shipping");
        assertThat(down.why()).isEqualTo("routes orders and shipping use the kafka that camel infra runs on this"
                                         + " machine: when it goes down and comes back, do the sends retry and the"
                                         + " consumers reconnect, and is nothing lost meanwhile?");
        // the rules are ones chaos takes
        kafka.forEach(s -> chaos().checkRules(s.rule()));
    }

    @Test
    void aServiceThatIsOnlyConsumedExpectsOfTheConsumer() {
        ChaosAdvisor.Suggestion down = ofService("nats").get(0);

        assertThat(down.rule()).isEqualTo(
                "service=nats lifecycle action=stop duration=20s expect=events:failed<=0 within=1m");
        assertThat(down.why()).contains("route events uses the nats", "do the consumers reconnect");
    }

    @Test
    void noServiceWithoutCamelInfra() {
        assertThat(ChaosAdvisor.suggest(context)).noneMatch(s -> s.kind() == ChaosAdvisor.Kind.SERVICE);
        // camel infra runs nothing the routes use
        services.states.clear();
        chaos().lifecycle().services(new FakeServices(camelDir.resolve("empty"), pid -> true));
        assertThat(chaos().suggest().toString()).doesNotContain("service=");
    }

    @Test
    void theToolsOfChaosGetThem() {
        List<?> suggestions = (List<?>) chaos().suggest().get("suggestions");

        JsonObject down = suggestions.stream().map(o -> new JsonObject((Map<String, Object>) o))
                .filter(s -> "service-down".equals(s.getString("recipe")) && "orders".equals(s.getString("route")))
                .findFirst().orElseThrow();
        assertThat(down.getString("kind")).isEqualTo("service");
        assertThat(down.getString("rule")).startsWith("service=kafka lifecycle action=stop");
    }

    // CAMEL-29182
    @Test
    void aServiceFaultCountsAsTriedForTheRoutesThatUseIt() {
        assertThat((JsonArray) tried("orders").get("notTried")).contains("service");
        assertThat(markedAsTried("kafka")).isFalse();

        String id = chaos().addRule("service=kafka stall duration=100ms");
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> "back".equals(((JsonObject) ruleReport(id).get("lifecycle")).getString("state")));

        for (String route : List.of("orders", "shipping")) {
            JsonObject tried = tried(route);
            JsonObject kind = (JsonObject) ((JsonArray) tried.get("kinds")).get(0);
            assertThat(kind.getString("kind")).isEqualTo("service");
            assertThat((JsonArray) kind.get("rules")).containsExactly(id);
            assertThat(kind.getLong("fired")).isEqualTo(1);
            assertThat((JsonArray) tried.get("notTried")).doesNotContain("service");
        }
        assertThat(markedAsTried("kafka")).isTrue();
        // the route on the other service, which did not go down
        assertThat((JsonArray) tried("events").get("notTried")).contains("service");
        assertThat(markedAsTried("nats")).isFalse();
        // it was one fault, whatever the number of routes
        assertThat(fired(id, "lifecycle")).isEqualTo(1);
    }

    private JsonObject tried(String routeId) {
        return ((JsonArray) chaos().report().toJson().get("tried")).stream().map(JsonObject.class::cast)
                .filter(r -> routeId.equals(r.getString("route"))).findFirst().orElseThrow();
    }

    private boolean markedAsTried(String service) {
        List<JsonObject> suggestions = ((JsonArray) chaos().suggest().get("suggestions")).stream()
                .map(JsonObject.class::cast).filter(s -> s.getString("rule").startsWith("service=" + service + " ")).toList();
        assertThat(suggestions).hasSize(2);
        return suggestions.stream().allMatch(s -> s.getBooleanOrDefault("tried", false));
    }
}
