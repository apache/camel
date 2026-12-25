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
import java.util.Arrays;
import java.util.List;

import org.apache.camel.BindToRegistry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.flink.api.common.RuntimeExecutionMode;
import org.apache.flink.api.common.eventtime.WatermarkStrategy;
import org.apache.flink.configuration.ExecutionOptions;
import org.apache.flink.connector.file.src.FileSource;
import org.apache.flink.connector.file.src.reader.TextLineInputFormat;
import org.apache.flink.core.fs.Path;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.datastream.DataStreamSource;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.util.CollectionUtil;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

public class FlinkProducerTest extends CamelTestSupport {

    static StreamExecutionEnvironment streamExecutionEnvironment = Flinks.createStreamExecutionEnvironment();
    static StreamExecutionEnvironment batchExecutionEnvironment = createBatchEnvironment();

    String flinkBatchUri = "flink:dataStream?dataStream=#myBatchStream";
    String flinkDataStreamUri = "flink:dataStream?dataStream=#myDataStream";

    int numberOfLinesInTestFile = 19;

    @BindToRegistry("myBatchStream")
    private DataStreamSource<String> batchStream = batchExecutionEnvironment.fromSource(
            createTextFileSource("src/test/resources/testds.txt"),
            WatermarkStrategy.noWatermarks(),
            "batch-text-source");

    @BindToRegistry("myDataStream")
    private DataStreamSource<String> dss = streamExecutionEnvironment.fromSource(
            createTextFileSource("src/test/resources/testds.txt"),
            WatermarkStrategy.noWatermarks(),
            "stream-text-source");

    @BindToRegistry("countLinesContaining")
    public DataStreamCallback<Object> addDataStreamCallback() {
        return new DataStreamCallback<>() {
            @Override
            public Object onDataStream(DataStream ds, Object... payloads) throws Exception {
                return CollectionUtil.iteratorToList(ds.executeAndCollect()).size();
            }
        };
    }

    private static FileSource<String> createTextFileSource(String path) {
        return FileSource.forRecordStreamFormat(
                new TextLineInputFormat(),
                new Path(path)).build();
    }

    private static StreamExecutionEnvironment createBatchEnvironment() {
        StreamExecutionEnvironment env = Flinks.createStreamExecutionEnvironment();
        env.setRuntimeMode(RuntimeExecutionMode.BATCH);
        return env;
    }

    @Test
    public void shouldExecuteDataStreamCallback() {
        Long linesCount = template.requestBodyAndHeader(flinkBatchUri, null, FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new DataStreamCallback<>() {
                    @Override
                    public Object onDataStream(DataStream ds, Object... payloads) throws Exception {
                        return CollectionUtil.iteratorToList(ds.executeAndCollect()).size();
                    }
                }, Long.class);

        Assertions.assertThat(linesCount).isEqualTo(numberOfLinesInTestFile);
    }

    @Test
    public void shouldExecuteDataStreamCallbackWithSinglePayload() {
        Long linesCount = template.requestBodyAndHeader(flinkBatchUri, 10, FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new DataStreamCallback<>() {
                    @Override
                    public Object onDataStream(DataStream ds, Object... payloads) throws Exception {
                        long count = CollectionUtil.iteratorToList(ds.executeAndCollect()).size();
                        return count * (int) payloads[0];
                    }
                }, Long.class);

        Assertions.assertThat(linesCount).isEqualTo(numberOfLinesInTestFile * 10);
    }

    @Test
    public void shouldExecuteDataStreamCallbackWithPayloads() {
        Long linesCount = template.requestBodyAndHeader(flinkBatchUri, Arrays.asList(10, 10),
                FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER, new DataStreamCallback<>() {
                    @Override
                    public Object onDataStream(DataStream ds, Object... payloads) throws Exception {
                        long count = CollectionUtil.iteratorToList(ds.executeAndCollect()).size();
                        return count * (int) payloads[0] * (int) payloads[1];
                    }
                }, Long.class);

        Assertions.assertThat(linesCount).isEqualTo(numberOfLinesInTestFile * 10 * 10);
    }

    @Test
    public void shouldUseTransformationFromRegistry() {
        Long linesCount = template.requestBody(flinkBatchUri + "&dataStreamCallback=#countLinesContaining", null, Long.class);
        Assertions.assertThat(linesCount).isGreaterThan(0L);
    }

    @Test
    public void shouldExecuteVoidDataStreamCallbackInBatchMode() {
        List<Object> output = new ArrayList<>();
        template.sendBodyAndHeader(flinkBatchUri, null, FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        Assertions
                                .assertThat(ds.getExecutionEnvironment().getConfiguration().get(ExecutionOptions.RUNTIME_MODE))
                                .isEqualTo(RuntimeExecutionMode.BATCH);
                        output.addAll(CollectionUtil.iteratorToList(ds.executeAndCollect()));
                    }
                });

        Assertions.assertThat(output).hasSize(numberOfLinesInTestFile);
    }

    @Test
    public void shouldExecuteVoidDataStreamCallbackInStreamingMode() {
        List<Object> output = new ArrayList<>();
        template.sendBodyAndHeader(flinkDataStreamUri, null, FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) throws Exception {
                        Assertions
                                .assertThat(ds.getExecutionEnvironment().getConfiguration().get(ExecutionOptions.RUNTIME_MODE))
                                .isEqualTo(RuntimeExecutionMode.STREAMING);
                        output.addAll(CollectionUtil.iteratorToList(ds.executeAndCollect()));
                    }
                });

        Assertions.assertThat(output).hasSize(numberOfLinesInTestFile);
    }
}
