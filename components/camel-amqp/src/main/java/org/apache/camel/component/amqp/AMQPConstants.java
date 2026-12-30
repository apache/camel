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
package org.apache.camel.component.amqp;

import org.apache.camel.spi.Metadata;

/**
 * AMQP constants
 */
public final class AMQPConstants {

    /**
     * The prefix of the headers that hold the message annotations of the received AMQP message: one header per
     * annotation, named JMS_AMQP_MA_ followed by the annotation name (such as JMS_AMQP_MA_x-opt-jms-dest). Set only
     * when includeAmqpAnnotations is enabled.
     */
    @Metadata(label = "consumer",
              description = "The prefix of the headers that hold the message annotations of the received AMQP message: one"
                            + " header per annotation, named JMS_AMQP_MA_ followed by the annotation name (such as"
                            + " JMS_AMQP_MA_x-opt-jms-dest). Set only when includeAmqpAnnotations is enabled.",
              javaType = "Object")
    public static final String JMS_AMQP_MA_PREFIX = "JMS_AMQP_MA_";

    /**
     * AMQP delivery annotation prefix
     */
    public static final String JMS_AMQP_DA_PREFIX = "JMS_AMQP_DA_";

    /**
     * The AMQP content-type property of the message (such as application/json or text/plain). The consumer sets it from
     * the received AMQP message, and the producer sets the AMQP content-type of the sent message from it when sending a
     * BytesMessage (a data section, such as with jmsMessageType=Bytes).
     */
    @Metadata(description = "The AMQP content-type property of the message (such as application/json or text/plain)."
                            + " The consumer sets it from the received AMQP message, and the producer sets the AMQP"
                            + " content-type of the sent message from it when sending a BytesMessage (a data section,"
                            + " such as with jmsMessageType=Bytes).",
              javaType = "String")
    public static final String CONTENT_TYPE = "CamelAmqpContentType";

    private AMQPConstants() {
        // utility class
    }
}
