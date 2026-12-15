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
package org.apache.camel.component.kamelet;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * The message headers of the Kamelet component.
 */
public final class KameletConstants {

    /**
     * The content type of the message that a Kamelet source with an output data type hands to the route that consumes
     * it. With the binary output data type and a stream body, the component keeps the stream and sets this header to
     * application/octet-stream; otherwise the transformer of the data type may set it when it converts the body.
     */
    @Metadata(label = "consumer",
              description = "The content type of the message that a Kamelet source with an output data type hands to the"
                            + " route that consumes it. With the binary output data type and a stream body, the component"
                            + " keeps the stream and sets this header to application/octet-stream; otherwise the transformer of"
                            + " the data type may set it when it converts the body.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;

    private KameletConstants() {
    }
}
