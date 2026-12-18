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
package org.apache.camel.dsl.yaml;

import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.apache.camel.ProducerTemplate;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.impl.debugger.DefaultBacklogDebugger;
import org.apache.camel.spi.BacklogDebugger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The debugger steps into a Kamelet of the project, loaded from the classpath as classpath:kamelets/name.kamelet.yaml
 * (CAMEL-21610).
 */
class KameletDebugTest extends YamlTestSupport {

    private BacklogDebugger debugger;

    @Override
    public void doSetup() throws Exception {
        context.setDebugging(true);
        context.setSourceLocationEnabled(true);
        debugger = DefaultBacklogDebugger.createDebugger(context);
        debugger.setDebugTemplates("custom");
        // the exchanges of a failed test continue after this, not after the default 300 seconds
        debugger.setFallbackTimeout(20);
        context.addService(debugger);
        context.start();
        debugger.enableDebugger();
    }

    @AfterEach
    void resume() {
        debugger.resumeAll();
    }

    @Test
    void stepsIntoTheKamelet() throws Exception {
        loadRoutes("""
                - from:
                    uri: "seda:start"
                    steps:
                      - setProperty:
                          id: foo
                          name: num
                          constant: "1"
                      - to:
                          id: call
                          uri: "kamelet:prefix-action?prefix=Hi"
                      - to:
                          id: result
                          uri: "mock:result"
                """);
        MockEndpoint mock = context.getEndpoint("mock:result", MockEndpoint.class);
        mock.expectedBodiesReceived("Hi Camel");

        debugger.addBreakpoint("foo");
        try (ProducerTemplate template = context.createProducerTemplate()) {
            template.sendBody("seda:start", "Camel");
        }
        awaitSuspended(id -> assertThat(id).isEqualTo("foo"));
        debugger.stepBreakpoint("foo");
        awaitSuspended(id -> assertThat(id).isEqualTo("call"));
        debugger.step();

        // inside the Kamelet, at its setBody, whose source is the Kamelet file
        awaitSuspended(id -> assertThat(id).isNotIn("foo", "call", "result"));
        String nodeId = debugger.getSuspendedBreakpointNodeIds().iterator().next();
        assertThat(debugger.dumpTracedMessagesAsXml(nodeId)).contains("<location>prefix-action.kamelet.yaml",
                "<routeId>prefix-action", "<template>true</template>");

        // the kamelet:sink that the Kamelet hands its result back with
        debugger.step();
        awaitSuspended(id -> assertThat(id).isNotEqualTo(nodeId).isNotIn("foo", "call", "result"));
        assertThat(debugger.dumpTracedMessagesAsXml(debugger.getSuspendedBreakpointNodeIds().iterator().next()))
                .contains("<routeId>prefix-action", "<template>true</template>",
                        "<body type=\"java.lang.String\">Hi Camel</body>");

        debugger.step();
        awaitSuspended(id -> assertThat(id).isEqualTo("result"));
        debugger.resumeAll();
        MockEndpoint.assertIsSatisfied(context, 10, TimeUnit.SECONDS);
    }

    private void awaitSuspended(Consumer<String> check) {
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            Set<String> ids = debugger.getSuspendedBreakpointNodeIds();
            assertThat(ids).hasSize(1);
            check.accept(ids.iterator().next());
        });
    }
}
