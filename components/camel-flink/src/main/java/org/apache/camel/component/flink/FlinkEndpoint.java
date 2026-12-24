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

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.flink.api.common.ExecutionConfig;
import org.apache.flink.api.common.RuntimeExecutionMode;
import org.apache.flink.api.java.DataSet;
import org.apache.flink.core.execution.CheckpointingMode;
import org.apache.flink.streaming.api.datastream.DataStream;

/**
 * Run Apache Flink DataStream and DataSet jobs, passing the message body to a callback that builds the job.
 */
@UriEndpoint(firstVersion = "2.18.0", scheme = "flink", title = "Flink", syntax = "flink:endpointType", producerOnly = true,
             category = { Category.TRANSFORMATION, Category.BIGDATA }, headersClass = FlinkConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The body is handed to the DataSet or DataStream callback as its payload, a List"
                                                + " as one payload per element; the data to compute on is the DataSet or"
                                                + " DataStream of the endpoint or of the CamelFlinkDataSet or CamelFlinkDataStream"
                                                + " header"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   description = "What the callback returns, null for a void callback. A DataSet it returns is"
                                                 + " collected into a List unless collect is false; a DataStream it returns is not"
                                                 + " collected (it fails if collect is explicitly set to true). A DataSet or"
                                                 + " DataStream that is not collected is the body and the CamelFlinkDataSet or"
                                                 + " CamelFlinkDataStream header"))
public class FlinkEndpoint extends DefaultEndpoint {

    // the limits that Flink checks when the options are set on the StreamExecutionEnvironment
    private static final long MINIMAL_CHECKPOINT_TIME = 10;
    private static final int UPPER_BOUND_MAX_PARALLELISM = 32768;

    @UriPath(description = "The type of the endpoint: dataset calls the dataSetCallback with a DataSet (the DataSet API is"
                           + " deprecated in Apache Flink), datastream calls the dataStreamCallback with a DataStream.")
    @Metadata(required = true)
    private EndpointType endpointType;
    @UriParam(description = "The DataSet to compute on, for the dataset endpoint type. The CamelFlinkDataSet header"
                            + " overrides it; when not set, the dataSet of the component is used. The DataSet API is"
                            + " deprecated in Apache Flink.")
    private DataSet dataSet;
    @UriParam(description = "The callback that the dataset endpoint type calls with the DataSet and the message body as"
                            + " payload (a List body gives one payload per element). What it returns is the message body; a"
                            + " DataSet it returns is collected unless collect is false. The CamelFlinkDataSetCallback"
                            + " header overrides it; when not set, the dataSetCallback of the component is used.")
    private DataSetCallback dataSetCallback;
    @UriParam(description = "The DataStream to compute on, for the datastream endpoint type. The CamelFlinkDataStream"
                            + " header overrides it; when not set, the dataStream of the component is used.")
    private DataStream dataStream;
    @UriParam(description = "The callback that the datastream endpoint type calls with the DataStream and the message"
                            + " body as payload (a List body gives one payload per element). The component does not run"
                            + " the job: the callback builds it and calls execute() on the StreamExecutionEnvironment."
                            + " What the callback returns is the message body. The CamelFlinkDataStreamCallback header"
                            + " overrides it; when not set, the dataStreamCallback of the component is used.")
    private DataStreamCallback dataStreamCallback;
    @UriParam(defaultValue = "true",
              description = "Whether a DataSet returned by the dataSetCallback is collected into a List with"
                            + " DataSet.collect(), which executes the job; the List is the message body. When false, the"
                            + " DataSet itself is the message body and the CamelFlinkDataSet header. A DataStream returned"
                            + " by the dataStreamCallback is never collected: it is the message body and the"
                            + " CamelFlinkDataStream header, and setting collect to true explicitly fails the exchange.")
    private boolean collect = true;
    private boolean collectExplicit;
    @UriParam(label = "producer,advanced", enums = "STREAMING,BATCH,AUTOMATIC",
              description = "The runtime execution mode of the job: STREAMING, BATCH (for bounded streams) or AUTOMATIC"
                            + " (BATCH when all sources are bounded). When not set, the environment keeps its own mode,"
                            + " STREAMING by default. An invalid value fails the start of the endpoint. "
                            + "Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the first message with that environment is processed.")
    private String executionMode;
    @UriParam(label = "producer,advanced",
              description = "The interval in milliseconds between checkpoints. A value of 10 or more enables"
                            + " checkpointing, a value from 1 to 9 fails the start of the endpoint, and 0 or a negative value leaves checkpointing"
                            + " as the environment has it. checkpointingMode, checkpointTimeout and"
                            + " minPauseBetweenCheckpoints apply only when checkpointing is enabled by this option. "
                            + "Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the first message with that environment is processed.")
    private Long checkpointInterval;
    @UriParam(label = "producer,advanced", enums = "EXACTLY_ONCE,AT_LEAST_ONCE",
              description = "The checkpointing mode: EXACTLY_ONCE, or AT_LEAST_ONCE (lower latency, but records can be"
                            + " processed more than once after a recovery). When not set, Flink uses EXACTLY_ONCE. An"
                            + " invalid value fails the start of the endpoint. Only applies when checkpointInterval is set. "
                            + "Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the first message with that environment is processed.")
    private String checkpointingMode;
    @UriParam(label = "producer,advanced",
              description = "The default parallelism of the operators of the job: at least 1, or -1 for the default of"
                            + " the Flink configuration; another value fails the start of the endpoint. When not set, the"
                            + " environment keeps its own parallelism. "
                            + "Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the first message with that environment is processed.")
    private Integer parallelism;
    @UriParam(label = "producer,advanced",
              description = "The maximum parallelism of the job, from 1 to 32768 (another value fails the start of the"
                            + " endpoint): the upper limit for rescaling and the"
                            + " number of key groups of keyed state. When not set, Flink derives it from the parallelism"
                            + " (at least 128). "
                            + "Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the first message with that environment is processed.")
    private Integer maxParallelism;
    @UriParam(label = "producer,advanced",
              description = "The name of the Flink job when the dataStreamCallback calls execute() without a name on the"
                            + " StreamExecutionEnvironment (set as its pipeline.name configuration); a name given to"
                            + " execute(jobName) takes precedence. "
                            + "Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the first message with that environment is processed.")
    private String jobName;
    @UriParam(label = "producer,advanced",
              description = "The time in milliseconds after which a checkpoint in progress is discarded, at least 10"
                            + " (a lower value fails the start of the endpoint)."
                            + " When not set, Flink uses 10 minutes. Only applies when checkpointInterval is set. "
                            + "Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the first message with that environment is processed.")
    private Long checkpointTimeout;
    @UriParam(label = "producer,advanced",
              description = "The minimum time in milliseconds between the end of a checkpoint and the start of the next"
                            + " one, 0 or more (a negative value fails the start of the endpoint). When not set, Flink uses 0. Only applies when checkpointInterval is set. "
                            + "Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the first message with that environment is processed.")
    private Long minPauseBetweenCheckpoints;

    public FlinkEndpoint(String endpointUri, FlinkComponent component, EndpointType endpointType) {
        super(endpointUri, component);
        this.endpointType = endpointType;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (dataSet == null) {
            dataSet = getComponent().getDataSet();
        }

        if (dataSetCallback == null) {
            dataSetCallback = getComponent().getDataSetCallback();
        }

        if (dataStream == null) {
            dataStream = getComponent().getDataStream();
        }

        if (dataStreamCallback == null) {
            dataStreamCallback = getComponent().getDataStreamCallback();
        }

        validateDataStreamOptions();
    }

    /**
     * Validates the options that are set on the StreamExecutionEnvironment, so an invalid value fails at startup
     * instead of being ignored or failing every message.
     */
    private void validateDataStreamOptions() {
        if (executionMode != null) {
            try {
                RuntimeExecutionMode.valueOf(executionMode);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Invalid executionMode: " + executionMode + ". Valid values are: STREAMING, BATCH, AUTOMATIC", e);
            }
        }
        if (checkpointingMode != null) {
            try {
                CheckpointingMode.valueOf(checkpointingMode);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Invalid checkpointingMode: " + checkpointingMode + ". Valid values are: EXACTLY_ONCE, AT_LEAST_ONCE",
                        e);
            }
        }
        if (checkpointInterval != null && checkpointInterval > 0 && checkpointInterval < MINIMAL_CHECKPOINT_TIME) {
            throw new IllegalArgumentException(
                    "Invalid checkpointInterval: " + checkpointInterval + ". It must be at least " + MINIMAL_CHECKPOINT_TIME
                                               + " ms to enable checkpointing, or 0 to leave checkpointing as it is");
        }
        if (checkpointTimeout != null && checkpointTimeout < MINIMAL_CHECKPOINT_TIME) {
            throw new IllegalArgumentException(
                    "Invalid checkpointTimeout: " + checkpointTimeout + ". It must be at least " + MINIMAL_CHECKPOINT_TIME
                                               + " ms");
        }
        if (minPauseBetweenCheckpoints != null && minPauseBetweenCheckpoints < 0) {
            throw new IllegalArgumentException(
                    "Invalid minPauseBetweenCheckpoints: " + minPauseBetweenCheckpoints + ". It must be 0 or more");
        }
        if (parallelism != null && parallelism < 1 && parallelism != ExecutionConfig.PARALLELISM_DEFAULT) {
            throw new IllegalArgumentException(
                    "Invalid parallelism: " + parallelism + ". It must be at least 1, or -1 for the default of the Flink"
                                               + " configuration");
        }
        if (maxParallelism != null && (maxParallelism < 1 || maxParallelism > UPPER_BOUND_MAX_PARALLELISM)) {
            throw new IllegalArgumentException(
                    "Invalid maxParallelism: " + maxParallelism + ". It must be from 1 to " + UPPER_BOUND_MAX_PARALLELISM);
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        if (endpointType == EndpointType.dataset) {
            return new DataSetFlinkProducer(this);
        } else if (endpointType == EndpointType.datastream) {
            return new DataStreamFlinkProducer(this);
        } else {
            return null;
        }
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Flink Component supports producer endpoints only.");
    }

    @Override
    public FlinkComponent getComponent() {
        return (FlinkComponent) super.getComponent();
    }

    /**
     * The type of the endpoint: dataset calls the dataSetCallback with a DataSet (the DataSet API is deprecated in
     * Apache Flink), datastream calls the dataStreamCallback with a DataStream.
     */
    public void setEndpointType(EndpointType endpointType) {
        this.endpointType = endpointType;
    }

    public DataSet getDataSet() {
        return dataSet;
    }

    public DataStream getDataStream() {
        return dataStream;
    }

    /**
     * The DataSet to compute on, for the dataset endpoint type. The CamelFlinkDataSet header overrides it; when not
     * set, the dataSet of the component is used. The DataSet API is deprecated in Apache Flink.
     *
     * @deprecated The DataSet API is deprecated since Flink 1.12. Use the DataStream API with bounded streams instead.
     */
    @Deprecated(since = "4.16.0")
    public void setDataSet(DataSet ds) {
        this.dataSet = ds;
    }

    /**
     * The DataStream to compute on, for the datastream endpoint type. The CamelFlinkDataStream header overrides it;
     * when not set, the dataStream of the component is used.
     */
    public void setDataStream(DataStream ds) {
        this.dataStream = ds;
    }

    public DataSetCallback getDataSetCallback() {
        return dataSetCallback;
    }

    public DataStreamCallback getDataStreamCallback() {
        return dataStreamCallback;
    }

    /**
     * The callback that the dataset endpoint type calls with the DataSet and the message body as payload (a List body
     * gives one payload per element). What it returns is the message body; a DataSet it returns is collected unless
     * collect is false. The CamelFlinkDataSetCallback header overrides it; when not set, the dataSetCallback of the
     * component is used.
     *
     * @deprecated The DataSet API is deprecated since Flink 1.12. Use the DataStream API with bounded streams instead.
     */
    @Deprecated(since = "4.16.0")
    public void setDataSetCallback(DataSetCallback dataSetCallback) {
        this.dataSetCallback = dataSetCallback;
    }

    /**
     * The callback that the datastream endpoint type calls with the DataStream and the message body as payload (a List
     * body gives one payload per element). The component does not run the job: the callback builds it and calls
     * execute() on the StreamExecutionEnvironment. What the callback returns is the message body. The
     * CamelFlinkDataStreamCallback header overrides it; when not set, the dataStreamCallback of the component is used.
     */
    public void setDataStreamCallback(DataStreamCallback dataStreamCallback) {
        this.dataStreamCallback = dataStreamCallback;
    }

    public boolean isCollect() {
        return collect;
    }

    /**
     * Whether a DataSet returned by the dataSetCallback is collected into a List with DataSet.collect(), which executes
     * the job; the List is the message body. When false, the DataSet itself is the message body and the
     * CamelFlinkDataSet header. A DataStream returned by the dataStreamCallback is never collected: it is the message
     * body and the CamelFlinkDataStream header, and setting collect to true explicitly fails the exchange.
     */
    public void setCollect(boolean collect) {
        this.collect = collect;
        this.collectExplicit = true;
    }

    /**
     * Whether collect was explicitly set on the endpoint.
     */
    boolean isCollectExplicit() {
        return collectExplicit;
    }

    public String getExecutionMode() {
        return executionMode;
    }

    /**
     * The runtime execution mode of the job: STREAMING, BATCH (for bounded streams) or AUTOMATIC (BATCH when all
     * sources are bounded). When not set, the environment keeps its own mode, STREAMING by default. An invalid value
     * fails the start of the endpoint. Only for the datastream endpoint type; set on the StreamExecutionEnvironment of
     * a DataStream when the first message with that environment is processed.
     */
    public void setExecutionMode(String executionMode) {
        this.executionMode = executionMode;
    }

    public Long getCheckpointInterval() {
        return checkpointInterval;
    }

    /**
     * The interval in milliseconds between checkpoints. A value of 10 or more enables checkpointing, a value from 1 to
     * 9 fails the start of the endpoint, and 0 or a negative value leaves checkpointing as the environment has it.
     * checkpointingMode, checkpointTimeout and minPauseBetweenCheckpoints apply only when checkpointing is enabled by
     * this option. Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when
     * the first message with that environment is processed.
     */
    public void setCheckpointInterval(Long checkpointInterval) {
        this.checkpointInterval = checkpointInterval;
    }

    public String getCheckpointingMode() {
        return checkpointingMode;
    }

    /**
     * The checkpointing mode: EXACTLY_ONCE, or AT_LEAST_ONCE (lower latency, but records can be processed more than
     * once after a recovery). When not set, Flink uses EXACTLY_ONCE. An invalid value fails the start of the endpoint.
     * Only applies when checkpointInterval is set. Only for the datastream endpoint type; set on the
     * StreamExecutionEnvironment of a DataStream when the first message with that environment is processed.
     */
    public void setCheckpointingMode(String checkpointingMode) {
        this.checkpointingMode = checkpointingMode;
    }

    public Integer getParallelism() {
        return parallelism;
    }

    /**
     * The default parallelism of the operators of the job: at least 1, or -1 for the default of the Flink
     * configuration; another value fails the start of the endpoint. When not set, the environment keeps its own
     * parallelism. Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when
     * the first message with that environment is processed.
     */
    public void setParallelism(Integer parallelism) {
        this.parallelism = parallelism;
    }

    public Integer getMaxParallelism() {
        return maxParallelism;
    }

    /**
     * The maximum parallelism of the job, from 1 to 32768 (another value fails the start of the endpoint): the upper
     * limit for rescaling and the number of key groups of keyed state. When not set, Flink derives it from the
     * parallelism (at least 128). Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a
     * DataStream when the first message with that environment is processed.
     */
    public void setMaxParallelism(Integer maxParallelism) {
        this.maxParallelism = maxParallelism;
    }

    public String getJobName() {
        return jobName;
    }

    /**
     * The name of the Flink job when the dataStreamCallback calls execute() without a name on the
     * StreamExecutionEnvironment (set as its pipeline.name configuration); a name given to execute(jobName) takes
     * precedence. Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the
     * first message with that environment is processed.
     */
    public void setJobName(String jobName) {
        this.jobName = jobName;
    }

    public Long getCheckpointTimeout() {
        return checkpointTimeout;
    }

    /**
     * The time in milliseconds after which a checkpoint in progress is discarded, at least 10 (a lower value fails the
     * start of the endpoint). When not set, Flink uses 10 minutes. Only applies when checkpointInterval is set. Only
     * for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the first message
     * with that environment is processed.
     */
    public void setCheckpointTimeout(Long checkpointTimeout) {
        this.checkpointTimeout = checkpointTimeout;
    }

    public Long getMinPauseBetweenCheckpoints() {
        return minPauseBetweenCheckpoints;
    }

    /**
     * The minimum time in milliseconds between the end of a checkpoint and the start of the next one, 0 or more (a
     * negative value fails the start of the endpoint). When not set, Flink uses 0. Only applies when checkpointInterval
     * is set. Only for the datastream endpoint type; set on the StreamExecutionEnvironment of a DataStream when the
     * first message with that environment is processed.
     */
    public void setMinPauseBetweenCheckpoints(Long minPauseBetweenCheckpoints) {
        this.minPauseBetweenCheckpoints = minPauseBetweenCheckpoints;
    }
}
