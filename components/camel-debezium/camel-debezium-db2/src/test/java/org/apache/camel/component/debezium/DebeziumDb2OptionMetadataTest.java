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
package org.apache.camel.component.debezium;

import org.apache.camel.CamelContext;
import org.apache.camel.CatalogCamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The catalog metadata of the engine options must match the configuration class.
 */
public class DebeziumDb2OptionMetadataTest {

    @ParameterizedTest
    @ValueSource(strings = { "componentProperties", "properties" })
    void engineOptionsHaveDefaultAndConsumerLabel(String kind) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            JsonObject schema = (JsonObject) Jsoner.deserialize(
                    ((CatalogCamelContext) context).getComponentParameterJsonSchema("debezium-db2"));
            JsonObject options = schema.getMap(kind);

            JsonObject offsetCommitPolicy = options.getMap("offsetCommitPolicy");
            assertEquals("io.debezium.engine.spi.OffsetCommitPolicy$PeriodicCommitOffsetPolicy",
                    offsetCommitPolicy.getString("defaultValue"));

            JsonObject additionalProperties = options.getMap("additionalProperties");
            assertEquals("consumer", additionalProperties.getString("label"));
            assertEquals("consumer", additionalProperties.getString("group"));
        }
    }
}
