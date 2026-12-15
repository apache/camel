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

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.flink.api.java.DataSet;
import org.apache.flink.streaming.api.datastream.DataStream;

/**
 * The flink component can be used to send DataSet or DataStream jobs to Apache Flink cluster.
 */
@Component("flink")
public class FlinkComponent extends DefaultComponent {

    @Metadata(description = "The DataSet that flink endpoints of the dataset type use when they set no dataSet. The"
                            + " DataSet API is deprecated in Apache Flink.")
    private DataSet ds;
    @Metadata(description = "The callback that flink endpoints of the dataset type use when they set no"
                            + " dataSetCallback. The DataSet API is deprecated in Apache Flink.")
    private DataSetCallback dataSetCallback;
    @Metadata(description = "The DataStream that flink endpoints of the datastream type use when they set no"
                            + " dataStream.")
    private DataStream dataStream;
    @Metadata(description = "The callback that flink endpoints of the datastream type use when they set no"
                            + " dataStreamCallback.")
    private DataStreamCallback dataStreamCallback;

    public FlinkComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        if (remaining == null) {
            throw new IllegalArgumentException("The endpointType must be configured in endpoint uri: " + uri);
        }
        EndpointType type = getCamelContext().getTypeConverter().mandatoryConvertTo(EndpointType.class, remaining);
        return new FlinkEndpoint(uri, this, type);
    }

    public DataSet getDataSet() {
        return ds;
    }

    /**
     * @deprecated The DataSet API is deprecated since Flink 1.12. Use the DataStream API with bounded streams instead.
     */
    @Deprecated(since = "4.16.0")
    public void setDataSet(DataSet ds) {
        this.ds = ds;
    }

    public DataStream getDataStream() {
        return dataStream;
    }

    /**
     * The DataStream that flink endpoints of the datastream type use when they set no dataStream.
     */
    public void setDataStream(DataStream dataStream) {
        this.dataStream = dataStream;
    }

    public DataSetCallback getDataSetCallback() {
        return dataSetCallback;
    }

    /**
     * The callback that flink endpoints of the dataset type use when they set no dataSetCallback. The DataSet API is
     * deprecated in Apache Flink.
     *
     * @deprecated The DataSet API is deprecated since Flink 1.12. Use the DataStream API with bounded streams instead.
     */
    @Deprecated(since = "4.16.0")
    public void setDataSetCallback(DataSetCallback dataSetCallback) {
        this.dataSetCallback = dataSetCallback;
    }

    public DataStreamCallback getDataStreamCallback() {
        return dataStreamCallback;
    }

    /**
     * The callback that flink endpoints of the datastream type use when they set no dataStreamCallback.
     */
    public void setDataStreamCallback(DataStreamCallback dataStreamCallback) {
        this.dataStreamCallback = dataStreamCallback;
    }
}
