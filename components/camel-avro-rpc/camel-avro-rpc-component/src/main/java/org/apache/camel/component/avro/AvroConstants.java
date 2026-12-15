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
package org.apache.camel.component.avro;

import org.apache.camel.spi.Metadata;

public final class AvroConstants {

    public static final String AVRO_NETTY_TRANSPORT = "netty";
    public static final String AVRO_HTTP_TRANSPORT = "http";
    public static final String AVRO_MESSAGE_NAME_SEPARATOR = "/";

    /**
     * The name of the protocol message to call. The producer reads it, and it takes precedence over the messageName of
     * the endpoint. The consumer sets it to the name of the called message.
     */
    @Metadata(description = "The name of the protocol message to call. The producer reads it, and it takes precedence over the"
                            + " messageName of the endpoint. The consumer sets it to the name of the called message.",
              javaType = "String")
    public static final String AVRO_MESSAGE_NAME = "CamelAvroMessageName";

    private AvroConstants() {
        // Utility class
    }
}
