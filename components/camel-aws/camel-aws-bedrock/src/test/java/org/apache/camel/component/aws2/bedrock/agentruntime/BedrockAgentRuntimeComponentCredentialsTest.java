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
package org.apache.camel.component.aws2.bedrock.agentruntime;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.bedrockagentruntime.BedrockAgentRuntimeAsyncClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class BedrockAgentRuntimeComponentCredentialsTest {

    private final BedrockAgentRuntimeAsyncClient asyncClient = mock(BedrockAgentRuntimeAsyncClient.class);

    private CamelContext camelContext;

    @BeforeEach
    void setup() {
        camelContext = new DefaultCamelContext();
    }

    @AfterEach
    void tearDown() {
        camelContext.stop();
    }

    @Test
    void asyncClientIsEnoughWithoutCredentials() {
        camelContext.getRegistry().bind("asyncClient", asyncClient);
        BedrockAgentRuntimeEndpoint endpoint = (BedrockAgentRuntimeEndpoint) camelContext.getEndpoint(
                "aws-bedrock-agent-runtime://label?bedrockAgentRuntimeAsyncClient=#asyncClient&operation=invokeAgent"
                                                                                                      + "&agentId=agent-1&agentAliasId=alias-1&region=us-east-1");

        assertThat(endpoint.getConfiguration().getBedrockAgentRuntimeAsyncClient()).isSameAs(asyncClient);
    }

    @Test
    void noClientAndNoCredentialsNamesTheClientOptions() {
        assertThatThrownBy(() -> camelContext.getEndpoint(
                "aws-bedrock-agent-runtime://label?operation=retrieve&knowledgeBaseId=kb-1&region=us-east-1"))
                .rootCause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageEndingWith(
                        "bedrockAgentRuntimeClient, bedrockAgentRuntimeAsyncClient or accessKey and secretKey must be specified");
    }
}
