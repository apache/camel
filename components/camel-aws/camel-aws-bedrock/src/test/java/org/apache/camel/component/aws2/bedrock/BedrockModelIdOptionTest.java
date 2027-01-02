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
package org.apache.camel.component.aws2.bedrock;

import java.io.InputStream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The modelId option takes any value, as AWS adds models all the time: with a list of values in the catalog, camel
 * validate and the other tools report a newer model as an error (CAMEL-29136).
 */
public class BedrockModelIdOptionTest {

    @ParameterizedTest
    @ValueSource(strings = { "runtime/aws-bedrock", "agentruntime/aws-bedrock-agent-runtime" })
    public void modelIdHasNoListOfValues(String name) throws Exception {
        String file = "/META-INF/org/apache/camel/component/aws2/bedrock/" + name + ".json";
        try (InputStream is = getClass().getResourceAsStream(file)) {
            assertThat(is).as(file).isNotNull();
            JsonNode json = JsonMapper.builder().build().readTree(is);
            for (String kind : new String[] { "componentProperties", "properties" }) {
                JsonNode modelId = json.path(kind).path("modelId");
                assertThat(modelId.path("javaType").asString()).as(kind).isEqualTo("java.lang.String");
                assertThat(modelId.has("enum")).as(kind).isFalse();
            }
        }
    }
}
