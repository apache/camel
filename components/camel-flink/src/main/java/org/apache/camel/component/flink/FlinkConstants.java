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

import org.apache.camel.spi.Metadata;

public final class FlinkConstants {

    /**
     * The DataSet to compute on, which overrides the dataSet option. When collect is false and the dataSetCallback
     * returns a DataSet, the producer sets this header to that DataSet.
     */
    @Metadata(description = "The DataSet to compute on, which overrides the dataSet option. When collect is false and the"
                            + " dataSetCallback returns a DataSet, the producer sets this header to that DataSet.",
              javaType = "Object")
    public static final String FLINK_DATASET_HEADER = "CamelFlinkDataSet";
    /**
     * The callback to call with the DataSet, which overrides the dataSetCallback option.
     */
    @Metadata(description = "The callback to call with the DataSet, which overrides the dataSetCallback option.",
              javaType = "org.apache.camel.component.flink.DataSetCallback")
    public static final String FLINK_DATASET_CALLBACK_HEADER = "CamelFlinkDataSetCallback";
    /**
     * The DataStream to compute on, which overrides the dataStream option. When the dataStreamCallback returns a
     * DataStream, the producer sets this header to that DataStream.
     */
    @Metadata(description = "The DataStream to compute on, which overrides the dataStream option. When the dataStreamCallback"
                            + " returns a DataStream, the producer sets this header to that DataStream.",
              javaType = "Object")
    public static final String FLINK_DATASTREAM_HEADER = "CamelFlinkDataStream";
    /**
     * The callback to call with the DataStream, which overrides the dataStreamCallback option.
     */
    @Metadata(description = "The callback to call with the DataStream, which overrides the dataStreamCallback option.",
              javaType = "org.apache.camel.component.flink.DataStreamCallback")
    public static final String FLINK_DATASTREAM_CALLBACK_HEADER = "CamelFlinkDataStreamCallback";

    private FlinkConstants() {
    }
}
