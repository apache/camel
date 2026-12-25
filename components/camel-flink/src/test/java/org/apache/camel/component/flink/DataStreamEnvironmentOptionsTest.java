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

import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.flink.api.common.RuntimeExecutionMode;
import org.apache.flink.configuration.ExecutionOptions;
import org.apache.flink.configuration.PipelineOptions;
import org.apache.flink.core.execution.CheckpointingMode;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.datastream.DataStreamSource;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataStreamEnvironmentOptionsTest extends CamelTestSupport {

    private final StreamExecutionEnvironment endpointEnv = Flinks.createStreamExecutionEnvironment();

    @BindToRegistry("myDataStream")
    private final DataStreamSource<String> endpointDataStream = endpointEnv.fromData("a", "b");

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .to("flink:datastream?dataStream=#myDataStream&executionMode=BATCH&parallelism=3"
                            + "&checkpointInterval=1000&checkpointingMode=AT_LEAST_ONCE&jobName=MyJob");
            }
        };
    }

    @Test
    void shouldUseJobNameWhenExecutedWithoutName() {
        AtomicReference<String> jobName = new AtomicReference<>();
        template.sendBodyAndHeader("direct:start", null, FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER,
                new VoidDataStreamCallback() {
                    @Override
                    public void doOnDataStream(DataStream ds, Object... payloads) {
                        ds.print();
                        // the job name that execute() without a name would use
                        jobName.set(ds.getExecutionEnvironment().getStreamGraph().getJobName());
                    }
                });

        assertThat(jobName.get()).isEqualTo("MyJob");
        assertThat(endpointEnv.getConfiguration().get(PipelineOptions.NAME)).isEqualTo("MyJob");
        // setting the job name keeps the other options
        assertThat(endpointEnv.getParallelism()).isEqualTo(3);
        assertThat(endpointEnv.getCheckpointConfig().getCheckpointInterval()).isEqualTo(1000L);
    }

    @Test
    void shouldConfigureEachEnvironment() {
        VoidDataStreamCallback callback = new VoidDataStreamCallback() {
            @Override
            public void doOnDataStream(DataStream ds, Object... payloads) {
                // build nothing
            }
        };
        template.sendBodyAndHeader("direct:start", null, FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER, callback);
        assertThat(endpointEnv.getParallelism()).isEqualTo(3);

        // a DataStream of another environment in the header is configured too
        StreamExecutionEnvironment otherEnv = Flinks.createStreamExecutionEnvironment();
        DataStreamSource<String> otherDataStream = otherEnv.fromData("c");
        template.send("direct:start", exchange -> {
            exchange.getIn().setHeader(FlinkConstants.FLINK_DATASTREAM_HEADER, otherDataStream);
            exchange.getIn().setHeader(FlinkConstants.FLINK_DATASTREAM_CALLBACK_HEADER, callback);
        });

        assertThat(otherEnv.getParallelism()).isEqualTo(3);
        assertThat(otherEnv.getConfiguration().get(ExecutionOptions.RUNTIME_MODE)).isEqualTo(RuntimeExecutionMode.BATCH);
        assertThat(otherEnv.getCheckpointConfig().getCheckpointInterval()).isEqualTo(1000L);
        assertThat(otherEnv.getCheckpointConfig().getCheckpointingConsistencyMode())
                .isEqualTo(CheckpointingMode.AT_LEAST_ONCE);
        assertThat(otherEnv.getConfiguration().get(PipelineOptions.NAME)).isEqualTo("MyJob");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "executionMode=batch", "checkpointingMode=ONCE", "checkpointInterval=5", "checkpointTimeout=9",
            "minPauseBetweenCheckpoints=-1", "parallelism=0", "parallelism=-2", "maxParallelism=0",
            "maxParallelism=32769" })
    void shouldFailOnInvalidValue(String option) {
        String name = option.substring(0, option.indexOf('='));
        assertThatThrownBy(() -> context.getEndpoint("flink:datastream?dataStream=#myDataStream&" + option))
                .hasStackTraceContaining("Invalid " + name);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "checkpointInterval=0", "checkpointInterval=-1", "checkpointInterval=10", "checkpointTimeout=10",
            "minPauseBetweenCheckpoints=0", "parallelism=-1", "maxParallelism=32768", "executionMode=AUTOMATIC" })
    void shouldAcceptValidValue(String option) {
        assertThat(context.getEndpoint("flink:datastream?dataStream=#myDataStream&" + option)).isNotNull();
    }
}
