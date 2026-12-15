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
package org.apache.camel.component.kafka.share;

import org.apache.camel.component.kafka.KafkaConstants;
import org.apache.camel.spi.Metadata;

public final class KafkaShareConstants {

    /**
     * The topic from where the message originated
     */
    @Metadata(description = "The topic from where the message originated", javaType = "String", important = true)
    public static final String TOPIC = KafkaConstants.TOPIC;
    /**
     * The partition where the message was stored
     */
    @Metadata(description = "The partition where the message was stored", javaType = "Integer", important = true)
    public static final String PARTITION = KafkaConstants.PARTITION;
    /**
     * The offset of the message
     */
    @Metadata(description = "The offset of the message", javaType = "Long", important = true)
    public static final String OFFSET = KafkaConstants.OFFSET;
    /**
     * The key of the record. The header is not set when the record has no key.
     */
    @Metadata(description = "The key of the record. The header is not set when the record has no key.", javaType = "Object",
              important = true)
    public static final String KEY = KafkaConstants.KEY;
    /**
     * The timestamp of the record, in milliseconds since the epoch: the create time or the log append time, as
     * configured on the topic.
     */
    @Metadata(description = "The timestamp of the record, in milliseconds since the epoch: the create time or the log"
                            + " append time, as configured on the topic.",
              javaType = "Long")
    public static final String TIMESTAMP = KafkaConstants.TIMESTAMP;
    /**
     * The headers of the record, as the Kafka Headers object. The headers are also mapped one by one to message
     * headers, through the headerFilterStrategy and the headerDeserializer.
     */
    @Metadata(description = "The headers of the record, as the Kafka Headers object. The headers are also mapped one by one"
                            + " to message headers, through the headerFilterStrategy and the headerDeserializer.",
              javaType = "org.apache.kafka.common.header.Headers")
    public static final String HEADERS = KafkaConstants.HEADERS;
    /**
     * How many times the share group has delivered the record, this delivery included (1 on the first delivery).
     */
    @Metadata(description = "How many times the share group has delivered the record, this delivery included (1 on the"
                            + " first delivery).",
              javaType = "Short", important = true)
    public static final String DELIVERY_COUNT = "CamelKafkaShareDeliveryCount";
    /**
     * How to acknowledge the record (ACCEPT, RELEASE or REJECT, in any case), instead of deriving it from the outcome
     * of the exchange. Set it in the route, for example to REJECT a record that was delivered too many times. An
     * invalid value is ignored with a WARN log.
     */
    @Metadata(description = "How to acknowledge the record (ACCEPT, RELEASE or REJECT, in any case), instead of deriving"
                            + " it from the outcome of the exchange. Set it in the route, for example to REJECT a record"
                            + " that was delivered too many times. An invalid value is ignored with a WARN log.",
              javaType = "String", enums = "ACCEPT,RELEASE,REJECT")
    public static final String ACKNOWLEDGE = "CamelKafkaShareAcknowledge";

    private KafkaShareConstants() {
        // Utility class
    }
}
