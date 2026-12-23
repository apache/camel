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

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The parameter.* and outputParameter.* options of an endpoint are added to the parameters of the component, not used
 * instead of them.
 */
class AiToolComponentParametersTest extends CamelTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();
        AiToolConfiguration configuration
                = camelContext.getComponent("ai-tool", AiToolComponent.class).getConfiguration();
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("locale", "string");
        parameters.put("locale.description", "The locale");
        configuration.setParameters(parameters);
        Map<String, String> outputParameters = new LinkedHashMap<>();
        outputParameters.put("status", "string");
        configuration.setOutputParameters(outputParameters);
        return camelContext;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-tool:componentOnly?tags=parameters&description=Component only")
                        .setBody(constant("{\"status\":\"ok\"}"));

                from("ai-tool:withOwnParameters?tags=parameters&description=Own parameters"
                     + "&parameter.accountId=integer&parameter.accountId.required=true"
                     + "&outputParameter.total=number")
                        .setBody(simple("{\"status\":\"${header.locale}\",\"total\":${header.accountId}}"));

                from("ai-tool:requiresLocale?tags=parameters&description=Requires locale"
                     + "&parameter.locale.required=true&outputParameter.status.required=true")
                        .setBody(constant("{\"status\":\"ok\"}"));
            }
        };
    }

    @Test
    void toolWithoutParameterOptionsHasTheComponentParameters() {
        AiToolSpec spec = findSpec("componentOnly");

        assertThat(spec.getParameterDefs()).containsOnlyKeys("locale");
        assertThat(spec.getOutputParameterDefs()).containsOnlyKeys("status");
    }

    @Test
    void parameterOptionsOfTheEndpointAreAddedToTheComponentParameters() {
        AiToolSpec spec = findSpec("withOwnParameters");

        assertThat(spec.getParameterDefs()).containsOnlyKeys("locale", "accountId");
        assertThat(spec.getParameterDefs().get("locale").getDescription()).isEqualTo("The locale");
        assertThat(spec.getParameterDefs().get("accountId").getType()).isEqualTo("integer");
        assertThat(spec.getRequiredArgumentNames()).containsExactly("accountId");
        assertThat(spec.getOutputParameterDefs()).containsOnlyKeys("status", "total");

        AiToolResult result = AiToolExecutor.execute(spec, Map.of("locale", "de", "accountId", 42),
                spec.getConsumer().getEndpoint().createExchange());
        assertThat(result).isInstanceOf(AiToolResult.Success.class);
    }

    @Test
    void parameterOptionOfTheEndpointReplacesTheSameOptionOfTheComponent() {
        AiToolSpec spec = findSpec("requiresLocale");

        assertThat(spec.getParameterDefs()).containsOnlyKeys("locale");
        assertThat(spec.getParameterDefs().get("locale").isRequired()).isTrue();
        assertThat(spec.getParameterDefs().get("locale").getDescription()).isEqualTo("The locale");
        assertThat(spec.getOutputParameterDefs().get("status").isRequired()).isTrue();

        // the component configuration is copied, so the other tools keep the parameters optional
        AiToolSpec other = findSpec("componentOnly");
        assertThat(other.getParameterDefs().get("locale").isRequired()).isFalse();
        assertThat(other.getOutputParameterDefs().get("status").isRequired()).isFalse();
    }

    private AiToolSpec findSpec(String toolName) {
        return AiToolRegistry.getOrCreate(context).getToolsByTag("parameters").stream()
                .filter(tool -> toolName.equals(tool.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Tool not found: " + toolName));
    }
}
