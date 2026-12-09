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
package org.apache.camel.component.ai.tool;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-28207: the enum values of {@code parameter.*} and {@code outputParameter.*} are published in the type of the
 * parameter, and a value of another type fails the start of the route.
 */
class AiToolEnumSchemaTest {

    @Test
    void publishesEnumValuesInTheTypeOfTheParameter() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("ai-tool:setLevel?tags=t&description=Set the level"
                         + "&parameter.level=integer&parameter.level.enum=1,2,3"
                         + "&outputParameter.step=integer&outputParameter.step.enum=10,20")
                            .setBody(constant("{\"step\":10}"));
                }
            });
            context.start();

            AiToolSpec spec = AiToolRegistry.getOrCreate(context).getToolsByTag("t").iterator().next();

            assertThat(spec.getParametersJsonSchema())
                    .as("Input schema")
                    .contains("\"enum\":[1,2,3]");
            assertThat(spec.getOutputJsonSchema())
                    .as("Output schema")
                    .contains("\"enum\":[10,20]");
        }
    }

    @Test
    void routeFailsToStartOnEnumValueOfAnotherType() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("ai-tool:setLevel?tags=t&description=Set the level"
                         + "&parameter.level=integer&parameter.level.enum=1,high")
                            .setBody(constant("ok"));
                }
            });

            assertThatThrownBy(context::start)
                    .hasRootCauseInstanceOf(NumberFormatException.class)
                    .hasStackTraceContaining("Enum value 'high' of parameter 'level' is not a valid integer");
        }
    }
}
