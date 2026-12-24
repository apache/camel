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

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.flink.api.common.RuntimeExecutionMode;
import org.apache.flink.api.common.eventtime.WatermarkStrategy;
import org.apache.flink.configuration.ExecutionOptions;
import org.apache.flink.connector.file.src.FileSource;
import org.apache.flink.connector.file.src.reader.TextLineInputFormat;
import org.apache.flink.core.execution.CheckpointingMode;
import org.apache.flink.core.fs.Path;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.datastream.DataStreamSource;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataStreamProducerTest extends CamelTestSupport {

    static StreamExecutionEnvironment streamExecutionEnvironment = Flinks.createStreamExecutionEnvironment();

    String flinkDataStreamUri = "flink:dataStream?dataStream=#myDataStream";

    @BindToRegistry("myDataStream")
    private DataStreamSource<String> dss = streamExecutionEnvironment.fromSource(
            createTextFileSource("src/test/resources/testds.txt"),
            WatermarkStrategy.noWatermarks(),
            "stream-text-source");

    private static FileSource<String> createTextFileSource(String path) {
        return FileSource.forRecordStreamFormat(
                new TextLineInputFormat(),
                new Path(path)).build();
    }

    @Test
    void shouldExecuteDataStreamCallback() {
        AtomicBoolean callbackExecuted = new AtomicBoolean(false);
        Exchange result = template.send(flinkDataStreamUri, exchange -> {
            exchange.getIn().setHeader(FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                    new VoidDataStreamCallback() {
                        @Override
                        public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                            ds.print();
                            callbackExecuted.set(true);
                        }
                    });
        });
        assertNull(result.getException(), "DataStream callback should execute without error");
        assertTrue(callbackExecuted.get(), "DataStream callback should have been executed");
    }

    @Test
    void shouldExecuteDataStreamCallbackWithPayload() {
        AtomicBoolean callbackExecuted = new AtomicBoolean(false);
        template.sendBodyAndHeader(flinkDataStreamUri, "test-payload",
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        Assertions.assertThat(payloads).hasSize(1);
                        Assertions.assertThat(payloads[0]).isEqualTo("test-payload");
                        callbackExecuted.set(true);
                    }
                });
        assertTrue(callbackExecuted.get(), "DataStream callback should have been executed");
    }

    @Test
    void shouldUseDataStreamFromHeader() {
        DataStreamSource<String> headerDataStream = Flinks.createStreamExecutionEnvironment().fromData("header");
        AtomicReference<DataStream> receivedDataStream = new AtomicReference<>();

        template.send(flinkDataStreamUri, exchange -> {
            exchange.getIn().setHeader(FlinkConstants.FLINK_DATASTREAM_HEADER, headerDataStream);
            exchange.getIn().setHeader(FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER, new VoidDataStreamCallback() {
                @Override
                public void doOnDataStream(DataStream ds, Object... payloads) {
                    receivedDataStream.set(ds);
                }
            });
        });
        Assertions.assertThat(receivedDataStream.get()).isSameAs(headerDataStream);
    }

    @Test
    void shouldExecuteDataStreamCallbackWithMultiplePayloads() {
        AtomicBoolean callbackExecuted = new AtomicBoolean(false);
        List<String> payloads = Arrays.asList("payload1", "payload2", "payload3");
        template.sendBodyAndHeader(flinkDataStreamUri, payloads, FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        Assertions.assertThat(payloads).hasSize(3);
                        Assertions.assertThat(payloads[0]).isEqualTo("payload1");
                        Assertions.assertThat(payloads[1]).isEqualTo("payload2");
                        Assertions.assertThat(payloads[2]).isEqualTo("payload3");
                        callbackExecuted.set(true);
                    }
                });
        assertTrue(callbackExecuted.get(), "DataStream callback should have been executed");
    }

    @Test
    public void shouldConfigureExecutionMode() {
        StreamExecutionEnvironment env = streamExecutionEnvironment;
        env.setRuntimeMode(RuntimeExecutionMode.BATCH);

        Assertions.assertThat(env.getConfiguration().get(
                ExecutionOptions.RUNTIME_MODE))
                .isEqualTo(RuntimeExecutionMode.BATCH);
    }

    @Test
    public void shouldConfigureCheckpointing() {
        StreamExecutionEnvironment env = Flinks.createStreamExecutionEnvironment();
        env.enableCheckpointing(5000);
        env.getCheckpointConfig().setCheckpointingConsistencyMode(CheckpointingMode.EXACTLY_ONCE);

        Assertions.assertThat(env.getCheckpointConfig().getCheckpointInterval()).isEqualTo(5000);
        Assertions.assertThat(env.getCheckpointConfig().getCheckpointingConsistencyMode())
                .isEqualTo(CheckpointingMode.EXACTLY_ONCE);
    }

    @Test
    public void shouldConfigureParallelism() {
        StreamExecutionEnvironment env = Flinks.createStreamExecutionEnvironment();
        env.setParallelism(4);

        Assertions.assertThat(env.getParallelism()).isEqualTo(4);
    }

    @Test
    public void shouldConfigureMaxParallelism() {
        StreamExecutionEnvironment env = Flinks.createStreamExecutionEnvironment();
        env.setMaxParallelism(128);

        Assertions.assertThat(env.getMaxParallelism()).isEqualTo(128);
    }
}
