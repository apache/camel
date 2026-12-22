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
package org.apache.camel.component.aws2.bedrock.runtime;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class BedrockComponentCredentialsTest {

    private final BedrockRuntimeAsyncClient asyncClient = mock(BedrockRuntimeAsyncClient.class);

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
        BedrockEndpoint endpoint = (BedrockEndpoint) camelContext.getEndpoint(
                "aws-bedrock://label?bedrockRuntimeAsyncClient=#asyncClient&operation=converseStream"
                                                                              + "&modelId=amazon.nova-lite-v1:0&region=us-east-1");

        assertThat(endpoint.getConfiguration().getBedrockRuntimeAsyncClient()).isSameAs(asyncClient);
    }

    @Test
    void noClientAndNoCredentialsNamesTheClientOptions() {
        assertThatThrownBy(() -> camelContext.getEndpoint(
                "aws-bedrock://label?operation=converse&modelId=amazon.nova-lite-v1:0&region=us-east-1"))
                .rootCause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageEndingWith(
                        "bedrockRuntimeClient, bedrockRuntimeAsyncClient or accessKey and secretKey must be specified");
    }
}
