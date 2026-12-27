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

import java.util.List;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.engine.DefaultClassResolver;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-26807: the summary of an exploration in its journal, the facts to compare explorations by: the experiments by
 * verdict and the inconclusive ones by why, the passes on loose expectations only, the distinct gaps of the failures,
 * the experiments that were refused, the time used, and the share of the experiments that told something.
 */
@Isolated
class ChaosExplorationSummaryTest extends ChaosTestSupport {

    private FakeClock clock;

    @Override
    protected void setupResources() throws Exception {
        super.setupResources();
        clock = FakeClock.install();
    }

    @Override
    protected void cleanupResources() throws Exception {
        clock.close();
        super.cleanupResources();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:orders").routeId("orders").to("mock:shipped");
                from("direct:billing").routeId("billing")
                        .errorHandler(deadLetterChannel("direct:parked"))
                        .to("mock:charged");
                from("direct:parked").routeId("parked").to("mock:parked");
            }
        };
    }

    private void send(int count) {
        for (int i = 0; i < count; i++) {
            template.send("direct:orders", e -> e.getMessage().setBody("order"));
        }
    }

    private JsonObject exploration() {
        return (JsonObject) chaos().report().toJson().get("exploration");
    }

    private JsonObject summary() {
        return (JsonObject) exploration().get("summary");
    }

    private JsonObject experiment(int number) {
        return (JsonObject) list(exploration(), "experiments").get(number - 1);
    }

    private static List<Object> list(JsonObject jo, String key) {
        return jo.getCollection(key);
    }

    @Test
    void theSummaryOfAnExploration() {
        chaos().startExploration("10m", null);
        String fails = "endpoint=mock:shipped error rate=every:2 expect=orders:failed<=0 within=1m";

        // 1 and 2 find the same gap: it counts once
        chaos().beginExperiment("an order never fails", fails);
        send(4);
        clock.advance(5_000);
        chaos().endExperiment(null);
        clock.advance(10_000);
        chaos().beginExperiment("an order never fails, again", fails);
        send(2);
        clock.advance(5_000);
        chaos().endExperiment(null);
        clock.advance(10_000);

        // 3 holds only by a loose bound: one order in four failed, and failed<=5 let it pass
        chaos().beginExperiment("orders mostly go through",
                "endpoint=mock:shipped error rate=every:4 expect=orders:failed<=5 within=1m");
        send(4);
        clock.advance(61_000);
        chaos().endExperiment(null);

        // 4: the fault is where the orders do not go
        chaos().beginExperiment("orders keep going when parking fails",
                "endpoint=mock:parked error expect=orders:2 within=1m");
        send(2);
        chaos().endExperiment(null);

        // refused: it did not begin, but the journal keeps it
        assertThatThrownBy(() -> chaos().beginExperiment("no expectation", "endpoint=mock:shipped error"))
                .isInstanceOf(IllegalArgumentException.class);
        chaos().finishExploration();

        assertThat(list(experiment(1), "gaps")).containsExactly("orders:failed");
        JsonObject loose = experiment(3);
        assertThat(loose.getString("verdict")).isEqualTo("PASS");
        assertThat(loose.getBooleanOrDefault("loosePass", false)).isTrue();
        assertThat(((JsonObject) list(loose, "expectations").get(0)).getBooleanOrDefault("loose", false))
                .isTrue();
        assertThat(experiment(4).getString("reasonKind")).isEqualTo("neverFired");
        JsonObject refused = (JsonObject) list(exploration(), "refused").get(0);
        assertThat(refused.getString("hypothesis")).isEqualTo("no expectation");
        assertThat(refused.getString("rules")).isEqualTo("endpoint=mock:shipped error");
        assertThat(refused.getString("reason")).startsWith("An experiment needs an expectation (expect=)");
        assertThat(refused.getLong("at")).isEqualTo(91_000);

        JsonObject summary = summary();
        assertThat(summary.getInteger("experiments")).isEqualTo(4);
        assertThat(summary.getInteger("pass")).isEqualTo(1);
        assertThat(summary.getInteger("fail")).isEqualTo(2);
        assertThat(summary.getInteger("inconclusive")).isEqualTo(1);
        assertThat(((JsonObject) summary.get("inconclusiveBy")).getInteger("neverFired")).isEqualTo(1);
        assertThat(summary.getInteger("loosePass")).isEqualTo(1);
        JsonObject gap = (JsonObject) list(summary, "gaps").get(0);
        assertThat(list(summary, "gaps")).hasSize(1);
        assertThat(gap.getString("gap")).isEqualTo("orders:failed");
        assertThat(list(gap, "experiments")).containsExactly(1, 2);
        assertThat(summary.getInteger("refused")).isEqualTo(1);
        assertThat(summary.getLong("budgetUsed")).isEqualTo(91_000);
        assertThat(summary.getLong("inExperiments")).isEqualTo(71_000);
        // the failures, and the pass that is not loose (none): 2 of 4 told something
        assertThat(summary.getDouble("telling")).isEqualTo(0.5d);

        assertThat(chaos().report().toText()).contains(
                "expect orders:failed<=5: met, 1 failed (loose: the counts start with the"
                                                       + " experiment, so 0 is the bound)",
                "loose pass: it held only by loose expectations",
                "refused at +1m31s: An experiment needs an expectation (expect=)",
                "summary: 4 experiments: 1 PASS (1 loose), 2 FAIL, 1 INCONCLUSIVE (1 never fired); 1 gap, 1 refused;"
                                                                                   + " telling 50%; 1m31s used, 78% of it"
                                                                                   + " in experiments",
                "gaps: orders:failed (experiments 1, 2)");
    }

    @Test
    void aStrictPassIsNotLooseAndALossAtTheDeadLetterChannelIsAGap() {
        chaos().startExploration("10m", null);
        // failed<=0 and a count: strict
        chaos().beginExperiment("orders go through a slow shipping",
                "endpoint=mock:shipped delay duration=1ms expect=orders:failed<=0 within=1m;"
                                                                     + " endpoint=mock:shipped delay duration=1ms"
                                                                     + " expect=orders:2 within=1m");
        send(2);
        clock.advance(61_000);
        chaos().endExperiment(null);
        chaos().beginExperiment("nothing is lost when billing and parking fail",
                "endpoint=mock:charged error expect=billing:failed<=0 within=1m; endpoint=direct:parked error at=dlq");
        template.send("direct:billing", e -> e.getMessage().setBody("bill"));
        chaos().endExperiment(null);

        assertThat(experiment(1).getString("verdict")).isEqualTo("PASS");
        assertThat(experiment(1).containsKey("loosePass")).isFalse();
        assertThat(list(experiment(2), "gaps")).containsExactly("lost at the dead letter channel direct:parked");
        JsonObject summary = summary();
        assertThat(summary.getInteger("loosePass")).isZero();
        assertThat(summary.getDouble("telling")).isEqualTo(1d);
        // while it runs, the time used so far (each delay of 1ms takes its time on the clock of the test too)
        assertThat(summary.getLong("budgetUsed")).isBetween(61_000L, 62_000L);
    }

    @Test
    void anExplorationWithoutExperimentsSaysSo() {
        chaos().startExploration("10m", null);

        JsonObject summary = summary();
        assertThat(summary.getInteger("experiments")).isZero();
        assertThat(summary.containsKey("telling")).isFalse();
        assertThat(chaos().report().toText()).doesNotContain("summary:");
    }

    @Test
    void anExpectationThatIsNotLoose() {
        assertThat(loose("orders:failed<=5")).isTrue();
        assertThat(loose("orders->shipping:lost<=2")).isTrue();
        assertThat(loose("orders:duplicates=1")).isTrue();
        assertThat(loose("orders:failed<=0")).isFalse();
        assertThat(loose("orders:failed>=1")).isFalse();
        assertThat(loose("orders:handled<=5")).isFalse();
        assertThat(loose("orders:redeliveries<=3")).isFalse();
        assertThat(loose("orders:10")).isFalse();
    }

    private static boolean loose(String expect) {
        ChaosRule.Builder b = ChaosRuleParser.parse("route=orders error expect=" + expect, new DefaultClassResolver(),
                600_000L);
        return ChaosExperiment.loose(new ChaosRule.Expectation(
                b.expectRoute, b.expectToRoute, b.expectKind, b.expectOp, b.expectCount, Long.MAX_VALUE));
    }
}
