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
package org.apache.camel.dsl.jbang.verify;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The reports of {@code camel verify}: the text with only the properties asked, the JSON data, and a step that no model
 * covers.
 */
class ReportTest {

    private static final VerifyRoute ROUTE = VerifyRoute.of(new FileConsumerModel("in"), LocalStep.log(),
            new RemoteSend("http:api"));
    private static final Bounds BOUNDS = Bounds.of(new VerifyMessage("f1", "A"));

    @Test
    void showsOnlyThePropertiesAsked() {
        String all = TextReport.render(ROUTE, BOUNDS);
        String one = TextReport.render(VerifyIntegration.of(ROUTE), BOUNDS, EnumSet.of(Property.NO_LOSS));
        assertThat(all).contains("NoDuplicateEffect   FAILED");
        assertThat(one).contains("NoLoss              ok").doesNotContain("NoDuplicateEffect")
                .doesNotContain("How it happens");
        // a story that starts with a URI keeps it as written
        assertThat(all).contains("  So f1 calls http:api twice.").doesNotContain("Http:api");
    }

    @Test
    @SuppressWarnings("unchecked")
    void givesTheReportAsData() {
        Map<String, Object> json = JsonReport.render(VerifyIntegration.of(ROUTE), BOUNDS, EnumSet.allOf(Property.class));
        assertThat(json.get("routes")).isEqualTo(List.of("file:in -> log -> http:api"));
        assertThat(json.get("guarantee")).isEqualTo("at least once");
        Map<String, Object> bounds = (Map<String, Object>) json.get("bounds");
        assertThat(bounds).containsEntry("crashes", 1).containsEntry("stateLimit", Bounds.DEFAULT_STATE_LIMIT);
        List<Map<String, Object>> properties = (List<Map<String, Object>>) json.get("properties");
        assertThat(properties).extracting(p -> p.get("property")).containsExactly("NoLoss", "NoDuplicateEffect");
        assertThat(properties.get(1)).containsEntry("verdict", "FAILED");
        assertThat((List<String>) properties.get(1).get("steps")).last().asString().startsWith("So f1 calls http:api");
    }

    @Test
    void joinsTheLinesOfEachStep() {
        assertThat(JsonReport.steps(List.of(
                "  1. f1 (body A) is read. The call",
                "     fails.",
                "  10. f1 is read",
                "      again.",
                "  http:api never got A, and no step",
                "  meant to drop it.")))
                .containsExactly("1. f1 (body A) is read. The call fails.", "10. f1 is read again.",
                        "http:api never got A, and no step meant to drop it.");
    }

    @Test
    void aStepOutsideTheModelsIsALimitation() {
        VerifyRoute route = VerifyRoute.of(new FileConsumerModel("in"),
                LocalStep.outside("choice", "no model of verify covers it yet"), new RemoteSend("http:api"));
        Result result = Verifier.check(VerifyIntegration.of(route), BOUNDS);
        assertThat(result.limitations()).containsExactly("choice: no model of verify covers it yet");
        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Result.Verdict.NOT_CHECKED);
    }

    @Test
    void aRuleOfTheRouteIsNotAStepOfIt() {
        VerifyIntegration routes = VerifyIntegration.of(
                VerifyRoute.of(new FileConsumerModel("in"), LocalStep.rule("onException of the route builder: not yet"),
                        new SedaProducerModel("a")),
                VerifyRoute.of(new SedaConsumerModel("a"), LocalStep.rule("onException of the route builder: not yet"),
                        new RemoteSend("http:api")));
        String text = TextReport.render(routes, BOUNDS);
        assertThat(text).contains("Routes   file:in -> seda:a\n         seda:a -> http:api\n")
                .contains("Models   file, seda (Camel");
        // once, though two routes have it
        assertThat(Verifier.check(routes, BOUNDS).limitations())
                .containsExactly("onException of the route builder: not yet");
    }

    @Test
    void theGuaranteeAndTheOtherSettingsNeedBothOfTheirProperties() {
        VerifyIntegration route = VerifyIntegration.of(ROUTE);
        assertThat(TextReport.render(route, BOUNDS, EnumSet.of(Property.NO_DUPLICATE_EFFECT)))
                .doesNotContain("Guarantee");
        assertThat(JsonReport.render(route, BOUNDS, EnumSet.of(Property.NO_LOSS))).doesNotContainKey("guarantee")
                .containsEntry("otherSettings", List.of());
    }

    @Test
    void namesWhatIsLostByTheInput() {
        VerifyRoute request = VerifyRoute.of(new ExternalConsumerModel("timer:t"), new RemoteSend("http:api"));
        String text = TextReport.render(request, Bounds.of(new VerifyMessage("m1", "A")));
        assertThat(text).contains("Models   http:api is a remote send\n")
                .contains("Guarantee: at most once. A message can be lost before http:api gets its body.");
    }
}
