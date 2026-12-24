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
package org.apache.camel.component.flink;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.flink.api.common.RuntimeExecutionMode;
import org.apache.flink.api.common.functions.MapFunction;
import org.apache.flink.configuration.ExecutionOptions;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.datastream.DataStreamSource;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.util.CollectionUtil;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Integration tests for DataStream batch processing with various configurations. Tests end-to-end scenarios with actual
 * data transformations.
 */
public class DataStreamBatchProcessingIT extends CamelTestSupport {

    private final AtomicInteger callbackParallelism = new AtomicInteger();

    // Create separate environments for isolation
    StreamExecutionEnvironment batchEnv = Flinks.createStreamExecutionEnvironment();
    StreamExecutionEnvironment transformEnv = Flinks.createStreamExecutionEnvironment();

    @BindToRegistry("numberStream")
    private DataStreamSource<Integer> numberStream = batchEnv.fromElements(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);

    @BindToRegistry("textStream")
    private DataStreamSource<String> textStream
            = transformEnv.fromElements("apache", "camel", "flink", "integration", "test");

    @BindToRegistry("multiplyCallback")
    public DataStreamCallback<List<?>> multiplyCallback() {
        return new DataStreamCallback<>() {
            @Override
            public List<?> onDataStream(DataStream ds, Object... payloads) throws Exception {
                callbackParallelism.set(ds.getExecutionEnvironment().getParallelism());
                int multiplier = (Integer) payloads[0];
                return CollectionUtil.iteratorToList(
                        ds.map((MapFunction<Integer, Integer>) value -> value * multiplier).executeAndCollect());
            }
        };
    }

    @Test
    public void testBatchProcessingWithTransformation() {
        List<Object> results = new ArrayList<>();
        template.sendBodyAndHeader(
                "direct:batchTransform",
                null,
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        // Verify environment is configured with batch mode and parallelism=2
                        StreamExecutionEnvironment env = ds.getExecutionEnvironment();
                        Assertions.assertThat(env.getParallelism()).isEqualTo(2);
                        Assertions.assertThat(env.getConfiguration().get(ExecutionOptions.RUNTIME_MODE))
                                .isEqualTo(RuntimeExecutionMode.BATCH);

                        results.addAll(CollectionUtil.iteratorToList(
                                ds.map((MapFunction<Integer, Integer>) value -> value * 2).executeAndCollect()));
                    }
                });
        Assertions.assertThat(results).containsExactlyInAnyOrder(2, 4, 6, 8, 10, 12, 14, 16, 18, 20);
    }

    @Test
    public void testBatchProcessingWithPayload() {
        List<Object> results = new ArrayList<>();

        template.sendBodyAndHeader(
                "direct:withPayload",
                3, // multiplier
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        Assertions.assertThat(payloads).hasSize(1);
                        int multiplier = (Integer) payloads[0];
                        Assertions.assertThat(multiplier).isEqualTo(3);

                        results.addAll(CollectionUtil.iteratorToList(
                                ds.map((MapFunction<Integer, Integer>) value -> value * multiplier).executeAndCollect()));
                    }
                });
        Assertions.assertThat(results).containsExactlyInAnyOrder(3, 6, 9, 12, 15, 18, 21, 24, 27, 30);
    }

    @Test
    public void testBatchProcessingWithFilter() {
        List<Object> results = new ArrayList<>();
        template.sendBodyAndHeader(
                "direct:batchFilter",
                null,
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        // Verify environment configuration
                        StreamExecutionEnvironment env = ds.getExecutionEnvironment();
                        Assertions.assertThat(env.getParallelism()).isEqualTo(1);

                        results.addAll(CollectionUtil.iteratorToList(
                                ds.filter(value -> ((Integer) value) % 2 == 0).executeAndCollect()));
                    }
                });
        Assertions.assertThat(results).containsExactlyInAnyOrder(2, 4, 6, 8, 10);
    }

    @Test
    public void testStringProcessingWithBatchMode() {
        List<Object> results = new ArrayList<>();
        template.sendBodyAndHeader(
                "direct:stringTransform",
                null,
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        // Verify environment configuration
                        StreamExecutionEnvironment env = ds.getExecutionEnvironment();
                        Assertions.assertThat(env.getParallelism()).isEqualTo(3);

                        results.addAll(CollectionUtil.iteratorToList(
                                ds.map((MapFunction<String, String>) String::toUpperCase).executeAndCollect()));
                    }
                });
        Assertions.assertThat(results).containsExactlyInAnyOrder("APACHE", "CAMEL", "FLINK", "INTEGRATION", "TEST");
    }

    @Test
    public void testHighParallelismProcessing() {
        List<Object> results = new ArrayList<>();
        template.sendBodyAndHeader(
                "direct:highParallelism",
                null,
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        StreamExecutionEnvironment env = ds.getExecutionEnvironment();

                        // Verify high parallelism was set
                        Assertions.assertThat(env.getParallelism()).isEqualTo(16);
                        Assertions.assertThat(env.getMaxParallelism()).isEqualTo(256);

                        results.addAll(CollectionUtil.iteratorToList(
                                ds.map((MapFunction<Integer, Integer>) value -> value * value).executeAndCollect()));
                    }
                });
        Assertions.assertThat(results).containsExactlyInAnyOrder(1, 4, 9, 16, 25, 36, 49, 64, 81, 100);
    }

    @Test
    public void testCallbackFromRegistry() {
        // Verifies the endpoint resolves its registry callback and returns the callback's executed results.
        List<Integer> results = template.requestBody("direct:registryCallback", 5, List.class);
        Assertions.assertThat(callbackParallelism).hasValue(4);
        Assertions.assertThat(results).containsExactlyInAnyOrder(5, 10, 15, 20, 25, 30, 35, 40, 45, 50);
    }

    @Test
    public void testMultipleOperations() {
        List<Object> results = new ArrayList<>();
        template.sendBodyAndHeader(
                "direct:multipleOps",
                null,
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        // Verify environment configuration
                        StreamExecutionEnvironment env = ds.getExecutionEnvironment();
                        Assertions.assertThat(env.getParallelism()).isEqualTo(4);

                        results.addAll(CollectionUtil.iteratorToList(ds.filter(value -> ((Integer) value) > 3)
                                .map((MapFunction<Integer, Integer>) value -> value * 10)
                                .map((MapFunction<Integer, Integer>) value -> value + 5)
                                .executeAndCollect()));
                    }
                });
        Assertions.assertThat(results).containsExactlyInAnyOrder(45, 55, 65, 75, 85, 95, 105);
    }

    @Test
    public void testConfigurationPersistsAcrossInvocations() {
        // First invocation
        template.sendBodyAndHeader(
                "direct:batchTransform",
                null,
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        StreamExecutionEnvironment env = ds.getExecutionEnvironment();
                        Assertions.assertThat(env.getParallelism()).isEqualTo(2);
                    }
                });

        // Second invocation - should have same configuration
        template.sendBodyAndHeader(
                "direct:batchTransform",
                null,
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        StreamExecutionEnvironment env = ds.getExecutionEnvironment();
                        Assertions.assertThat(env.getParallelism()).isEqualTo(2);
                    }
                });
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:batchTransform")
                        .to("flink:datastream?dataStream=#numberStream"
                            + "&executionMode=BATCH"
                            + "&parallelism=2");

                from("direct:withPayload")
                        .to("flink:datastream?dataStream=#numberStream"
                            + "&executionMode=BATCH");

                from("direct:batchFilter")
                        .to("flink:datastream?dataStream=#numberStream"
                            + "&executionMode=BATCH"
                            + "&parallelism=1");

                from("direct:stringTransform")
                        .to("flink:datastream?dataStream=#textStream"
                            + "&executionMode=BATCH"
                            + "&parallelism=3");

                from("direct:highParallelism")
                        .to("flink:datastream?dataStream=#numberStream"
                            + "&executionMode=BATCH"
                            + "&parallelism=16"
                            + "&maxParallelism=256");

                from("direct:registryCallback")
                        .to("flink:datastream?dataStream=#numberStream"
                            + "&dataStreamCallback=#multiplyCallback"
                            + "&executionMode=BATCH"
                            + "&parallelism=4");

                from("direct:multipleOps")
                        .to("flink:datastream?dataStream=#numberStream"
                            + "&executionMode=BATCH"
                            + "&parallelism=4");
            }
        };
    }
}
