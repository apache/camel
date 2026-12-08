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
package org.apache.camel.support;

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.ai.CamelLangchain4jAttributes;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbeddingHelperTest {

    @Test
    void returnsTheEmbeddingOfTheHeader() {
        float[] vector = { 0.1f, 0.2f };
        DefaultMessage message = newMessage();
        message.setHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDING_VECTOR, vector);

        assertThat(EmbeddingHelper.getMandatoryEmbeddingVector(message, float[].class)).isSameAs(vector);
    }

    @Test
    void aMissingHeaderFailsWithItsName() {
        DefaultMessage message = newMessage();

        assertThatThrownBy(() -> EmbeddingHelper.getMandatoryEmbeddingVector(message, float[].class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CamelLangChain4jEmbeddingsVector");
    }

    private static DefaultMessage newMessage() {
        // a message without CamelContext, so it keeps its headers in a plain map
        return new DefaultMessage((Exchange) null) {
            @Override
            protected Map<String, Object> createHeaders() {
                return new HashMap<>();
            }
        };
    }
}
