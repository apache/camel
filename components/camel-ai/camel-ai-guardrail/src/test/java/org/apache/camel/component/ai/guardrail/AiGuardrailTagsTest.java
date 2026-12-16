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
package org.apache.camel.component.ai.guardrail;

import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The tags option: blank and duplicate tags are dropped, and a guardrail without a tag fails to start.
 */
class AiGuardrailTagsTest {

    @Test
    void tagsAreTrimmedWithoutBlanksAndDuplicates() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("ai-guardrail:tags?type=input&tags= a , ,a,b ,").log("x");
                }
            });
            context.start();

            assertThat(context.getEndpoint("ai-guardrail:tags?type=input&tags= a , ,a,b ,", AiGuardrailEndpoint.class)
                    .parseTags()).containsExactly("a", "b");
            assertThat(AiGuardrailRegistry.getOrCreate(context).getGuardrails(List.of("a", "b"), AiGuardrailType.input))
                    .hasSize(1);
        }
    }

    @Test
    void blankTagsFailToStart() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("ai-guardrail:blank?type=input&tags= , ").log("x");
                }
            });

            assertThatThrownBy(context::start).rootCause()
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Guardrail 'blank' needs at least one tag");
        }
    }
}
