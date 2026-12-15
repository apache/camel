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
package org.apache.camel.component.flatpack;

import org.apache.camel.spi.Metadata;

public final class FlatpackConstants {

    /**
     * The index of the row, starting at 0, in each message the consumer receives with splitRows=true. With
     * splitRows=false, the number of rows in the DataSet.
     */
    @Metadata(label = "producer",
              description = "The index of the row, starting at 0, in each message the consumer receives with"
                            + " splitRows=true. With splitRows=false, the number of rows in the DataSet.",
              javaType = "int")
    public static final String FLATPACK_COUNTER = "CamelFlatpackCounter";

    private FlatpackConstants() {
        // Utility class
    }
}
