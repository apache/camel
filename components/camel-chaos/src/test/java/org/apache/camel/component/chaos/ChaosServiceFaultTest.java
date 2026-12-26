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

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * CAMEL-26806: stall and lifecycle on a service that camel infra runs in a container ({@code service=kafka}) pause or
 * stop the container and bring it back after the duration, with the timing, the report and the expectations of a route
 * lifecycle rule. The docker of the test keeps the states of the containers; no docker runs.
 */
class ChaosServiceFaultTest extends ChaosTestSupport {

    private static final String KAFKA = "abc123def456";

    @TempDir
    Path camelDir;

    private FakeServices services;

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:orders").routeId("orders").to("mock:orders");
            }
        };
    }

    @BeforeEach
    void camelInfraRunsKafka() throws Exception {
        services = FakeServices.kafka(camelDir);
        chaos().lifecycle().services(services);
    }

    private JsonObject lifecycle(String id) {
        return (JsonObject) ruleReport(id).get("lifecycle");
    }

    private void awaitLifecycle(String id, String state) {
        await().atMost(20, TimeUnit.SECONDS).until(() -> state.equals(lifecycle(id).getString("state")));
    }

    @Test
    void stallPausesTheContainerAndUnpausesItAfterTheDuration() {
        String id = chaos().addRule("service=kafka stall duration=300ms");
        awaitLifecycle(id, "back");

        assertThat(services.commands).containsExactly(
                "inspect --format {{.State.Status}} " + KAFKA, "pause " + KAFKA,
                "inspect --format {{.State.Status}} " + KAFKA, "unpause " + KAFKA);
        assertThat(services.states).containsEntry(KAFKA, FakeServices.RUNNING);
        JsonObject lifecycle = lifecycle(id);
        assertThat(lifecycle.getString("service")).isEqualTo("kafka");
        assertThat(lifecycle.containsKey("route")).isFalse();
        assertThat(lifecycle.getString("action")).isEqualTo("suspend");
        assertThat(fired(id, "lifecycle")).isEqualTo(1);
        assertThat(chaos().report().toText()).contains("paused service kafka at +").contains(", unpaused at +");
        assertThat(chaos().describeRule(id)).startsWith("pause service kafka for ");
    }

    @Test
    void stopStopsTheContainerAndStartsItAgain() {
        String id = chaos().addRule("service=kafka lifecycle action=stop duration=300ms");
        awaitLifecycle(id, "back");

        assertThat(services.commands).contains("stop " + KAFKA, "start " + KAFKA);
        assertThat(services.states).containsEntry(KAFKA, FakeServices.RUNNING);
        assertThat(chaos().report().toText()).contains("stopped service kafka at +").contains(", started at +");
    }

    @Test
    void aRuleRemovedEarlyBringsTheServiceBackAtOnce() {
        String id = chaos().addRule("service=kafka stall duration=1m");
        awaitLifecycle(id, "down");
        assertThat(services.states).containsEntry(KAFKA, FakeServices.PAUSED);

        chaos().removeRule(id);
        await().atMost(20, TimeUnit.SECONDS).until(() -> FakeServices.RUNNING.equals(services.states.get(KAFKA)));
        assertThat(services.commands).contains("unpause " + KAFKA);
    }

    @Test
    void theServiceIsNotLeftDownWhenTheContextStops() {
        String id = chaos().addRule("service=kafka lifecycle action=stop duration=1m");
        awaitLifecycle(id, "down");
        assertThat(services.states).containsEntry(KAFKA, FakeServices.EXITED);

        // a route would stay down with the context, but a service is not the integration's
        context.stop();
        assertThat(services.states).containsEntry(KAFKA, FakeServices.RUNNING);
        assertThat(services.commands).contains("start " + KAFKA);
    }

    @Test
    void aContainerThatDoesNotRunIsLeftAlone() {
        services.states.put(KAFKA, FakeServices.PAUSED);
        String id = chaos().addRule("service=kafka stall duration=300ms");
        awaitLifecycle(id, "skipped");

        assertThat(lifecycle(id).getString("reason")).isEqualTo("the container of service kafka was paused");
        assertThat(services.commands).doesNotContain("pause " + KAFKA, "unpause " + KAFKA);
    }

    @Test
    void aContainerChangedMeanwhileIsLeftAsItIs() {
        String id = chaos().addRule("service=kafka stall duration=500ms");
        awaitLifecycle(id, "down");
        // someone unpaused it by hand
        services.states.put(KAFKA, FakeServices.RUNNING);
        awaitLifecycle(id, "left");

        assertThat(lifecycle(id).getString("reason"))
                .isEqualTo("the container of service kafka is running now, so chaos left it");
        assertThat(services.commands).doesNotContain("unpause " + KAFKA);
    }

    @Test
    void aDockerCommandThatFailsFailsTheRule() {
        services.failing = "pause";
        String id = chaos().addRule("service=kafka stall duration=300ms");
        awaitLifecycle(id, "failed");

        assertThat(lifecycle(id).getString("reason")).isEqualTo(
                "could not pause service kafka: docker pause failed with exit code 1: Error response from daemon:"
                                                                + " cannot pause now");
    }

    @Test
    void aServiceThatCamelInfraDoesNotRunIsRefused() throws Exception {
        assertThatThrownBy(() -> chaos().addRule("service=nats stall duration=1s"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid chaos rule [service=nats stall duration=1s]: camel infra runs no service nats"
                            + " (start it with camel infra run nats)");
        // an embedded service has no container
        services.write("infra-artemis-4343.json", "{\"brokerUrl\": \"tcp://localhost:61616\"}");
        assertThatThrownBy(() -> chaos().addRule("service=artemis stall duration=1s"))
                .hasMessageEndingWith("the service artemis of camel infra runs in no container, so chaos cannot pause or"
                                      + " stop it");
        assertThat(services.commands).isEmpty();
    }

    @Test
    void aDryRunSaysWhichContainerTheRuleActsOn() {
        Map<String, Object> checked = chaos().checkRules("service=kafka stall duration=10s");

        JsonObject rule = (JsonObject) ((List<?>) checked.get("rules")).get(0);
        JsonObject hit = (JsonObject) ((JsonArray) ((JsonObject) rule.get("hits")).get("services")).get(0);
        assertThat(hit.getString("service")).isEqualTo("kafka");
        assertThat(hit.getString("container")).isEqualTo(KAFKA);
        assertThat(rule.getString("description")).startsWith("pause service kafka for 10 seconds");
        assertThat(services.commands).isEmpty();
    }

    @Test
    void anExperimentCountsTheServiceFault() {
        chaos().startExploration("10m", null);
        Map<String, Object> begun = chaos().beginExperiment("orders cope while kafka hangs",
                "service=kafka stall duration=200ms expect=orders:failed<=0 within=2s");
        String id = String.valueOf(((List<?>) begun.get("rules")).get(0));
        awaitLifecycle(id, "back");
        template.sendBody("direct:orders", "order");

        // the pause was the fault of the experiment: it did not say "never fired"
        await().atMost(20, TimeUnit.SECONDS).until(() -> !"PENDING".equals(experiment().getString("verdict")));
        JsonObject experiment = experiment();
        assertThat(((JsonObject) experiment.get("faults")).getLong(id)).isEqualTo(1);
        assertThat(experiment.getString("verdict")).isEqualTo("PASS");
    }

    private JsonObject experiment() {
        JsonObject exploration = (JsonObject) chaos().report().toJson().get("exploration");
        List<Object> experiments = exploration.getCollection("experiments");
        return (JsonObject) experiments.get(0);
    }
}
