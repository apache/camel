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
package org.apache.camel.component.drill;

import org.apache.camel.spi.Metadata;

public final class DrillConstants {

    /**
     * The SQL query to run on Drill. The producer takes the query only from this header, not from the message body.
     */
    @Metadata(description = "The SQL query to run on Drill. The producer takes the query only from this header,"
                            + " not from the message body.",
              javaType = "String")
    public static final String DRILL_QUERY = "CamelDrillQuery";

    public static final String DRILL_DRIVER = "org.apache.drill.jdbc.Driver";

    private DrillConstants() {
        // Utility class
    }
}
