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
package org.apache.camel.component.aws2.bedrock.agent;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BedrockAgentComponentCredentialsTest {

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
    void noClientAndNoCredentialsNamesTheClientOption() {
        assertThatThrownBy(() -> camelContext.getEndpoint(
                "aws-bedrock-agent://label?operation=listIngestionJobs&knowledgeBaseId=kb-1&region=us-east-1"))
                .rootCause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageEndingWith("bedrockAgentClient or accessKey and secretKey must be specified");
    }

    @Test
    void consumerEndpointDoesNotNeedAnOperation() {
        BedrockAgentEndpoint endpoint = (BedrockAgentEndpoint) camelContext.getEndpoint(
                "aws-bedrock-agent://label?knowledgeBaseId=kb-1&dataSourceId=ds-1&ingestionJobId=job-1"
                                                                                        + "&region=us-east-1&accessKey=unused&secretKey=unused");

        assertThat(endpoint.getConfiguration().getOperation()).isNull();
    }
}
