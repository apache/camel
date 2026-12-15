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
package org.apache.camel.component.dataset;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class DataSetConstants {

    /**
     * The index of the message in the DataSet, starting at 0. The consumer sets it on each message it sends (unless
     * dataSetIndex is off). The producer checks it against the number of messages received before, depending on
     * dataSetIndex.
     */
    @Metadata(description = "The index of the message in the DataSet, starting at 0. The consumer sets it on each message"
                            + " it sends (unless dataSetIndex is off). The producer checks it against the number of"
                            + " messages received before, depending on dataSetIndex.",
              javaType = "Long")
    public static final String DATASET_INDEX = Exchange.DATASET_INDEX;

    private DataSetConstants() {
    }
}
