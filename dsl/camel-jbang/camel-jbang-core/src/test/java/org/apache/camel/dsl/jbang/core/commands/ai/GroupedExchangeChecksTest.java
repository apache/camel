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
package org.apache.camel.dsl.jbang.core.commands.ai;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A header read after a split that aggregates with GroupedExchangeAggregationStrategy is empty: route-batch-file step 3
 * of the local-model benchmark (qwen4, Dec 2026) logged "Settlement done: 5000 lines", without the file name.
 */
class GroupedExchangeChecksTest {

    /** The route of the benchmark run, shortened: the strategy is a bean of the file. */
    private static final String BATCH = """
            - route:
                id: settlement
                from:
                  uri: file
                  parameters:
                    directoryName: inbox
                  steps:
                    - log:
                        message: "Settlement ${file:name} received"
                    - split:
                        tokenize:
                          token: "\\n"
                        streaming: true
                        aggregationStrategy: lineCounter
                        steps:
                          - log:
                              message: "Line of ${file:name}: ${body}"
                    - log:
                        message: "Settlement ${file:name} done: ${body.size} lines"
            - beans:
                - name: lineCounter
                  type: "#class:org.apache.camel.processor.aggregate.GroupedExchangeAggregationStrategy"
            """;

    @Test
    void aFileHeaderAfterTheSplitIsEmpty() {
        assertThat(GroupedExchangeChecks.validateYaml(BATCH)).singleElement().satisfies(e -> assertThat(e)
                .startsWith("Line 19: `${file:name}` is empty here: the split at line 10 aggregates with"
                            + " GroupedExchangeAggregationStrategy, which puts the exchanges into a new message")
                .contains("(${file:name} reads the CamelFileName header)", "Save the value in a variable before the"
                                                                           + " split",
                        "${exchangeProperty.CamelSplitComplete} is true"));
        // through the validator of a YAML source
        assertThat(SourceValidator.validateYamlCatalog(BATCH, new org.apache.camel.catalog.DefaultCamelCatalog()))
                .anySatisfy(e -> assertThat(e).startsWith("Line 19: `${file:name}` is empty here"));
    }

    @Test
    void theStrategyNamedInTheOptionAndAHeader() {
        String yaml = """
                - from:
                    uri: direct:orders
                    steps:
                      - multicast:
                          aggregationStrategy: "#class:org.apache.camel.processor.aggregate.GroupedExchangeAggregationStrategy"
                          steps:
                            - to: direct:a
                            - to: direct:b
                      - setBody:
                          simple: "${header.orderId}: ${body.size} answers"
                """;
        assertThat(GroupedExchangeChecks.validateYaml(yaml)).singleElement().satisfies(e -> assertThat(e)
                .startsWith("Line 10: `${header.orderId}` is empty here: the multicast at line 4")
                .doesNotContain("CamelSplitComplete"));
    }

    @Test
    void whatKeepsTheHeadersIsLeftAlone() {
        // a variable saved before the split
        assertThat(GroupedExchangeChecks.validateYaml(BATCH.replace(
                "Settlement ${file:name} done", "Settlement ${variable.fileName} done"))).isEmpty();
        // a grouped strategy that keeps the message of the first part
        assertThat(GroupedExchangeChecks.validateYaml(BATCH.replace(
                "GroupedExchangeAggregationStrategy", "GroupedBodyAggregationStrategy"))).isEmpty();
        // another bean is the strategy
        assertThat(GroupedExchangeChecks.validateYaml(BATCH.replace(
                "aggregationStrategy: lineCounter", "aggregationStrategy: myCounter"))).isEmpty();
        // no aggregationStrategy: the split goes on with the message it began with
        assertThat(GroupedExchangeChecks.validateYaml(BATCH.replace(
                "aggregationStrategy: lineCounter\n", ""))).isEmpty();
    }
}
