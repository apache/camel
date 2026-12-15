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
package org.apache.camel.component.pubnub;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class PubNubConstants {
    /**
     * The operation to perform, instead of the operation option.
     */
    @Metadata(label = "producer", description = "The operation to perform, instead of the operation option.",
              javaType = "String")
    public static final String OPERATION = "CamelPubNubOperation";
    /**
     * The PubNub timetoken of the event.
     */
    @Metadata(description = "The PubNub timetoken of the event.", javaType = "Long")
    public static final String TIMETOKEN = "CamelPubNubTimeToken";
    /**
     * The channel the message belongs to.
     */
    @Metadata(label = "consumer", description = "The channel the message belongs to.", javaType = "String")
    public static final String CHANNEL = "CamelPubNubChannel";
    /**
     * The channel to use instead of the channel configured on the endpoint.
     */
    @Metadata(label = "producer", description = "The channel to use instead of the channel configured on the endpoint.",
              javaType = "String")
    public static final String OVERRIDE_CHANNEL = "CamelPubNubOverrideChannel";
    /**
     * The user ID (UUID) whose presence state GETSTATE and SETSTATE get or set, instead of the uuid option.
     */
    @Metadata(label = "producer",
              description = "The user ID (UUID) whose presence state GETSTATE and SETSTATE get or set, instead of the uuid option.",
              javaType = "String")
    public static final String UUID = "CamelPubNubUUID";
    /**
     * The timestamp of the received message or presence event in milliseconds since the epoch, derived from the PubNub
     * timetoken (CamelPubNubTimeToken) by dividing by 10,000 (timetokens count 100-nanosecond units).
     */
    @Metadata(label = "consumer",
              description = "The timestamp of the received message or presence event in milliseconds since the epoch,"
                            + " derived from the PubNub timetoken (CamelPubNubTimeToken) by dividing by 10,000"
                            + " (timetokens count 100-nanosecond units).",
              javaType = "Long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;

    private PubNubConstants() {

    }
}
