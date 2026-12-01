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
package org.apache.camel.component.sjms;

import org.apache.camel.component.sjms.jms.JmsConstants;
import org.apache.camel.spi.Metadata;

public interface SjmsConstants {

    String JMS_MESSAGE_TYPE = "CamelJmsMessageType";
    String JMS_SESSION = "CamelJMSSession";
    @Metadata(label = "producer",
              description = "The name of the queue or topic to send the message to, instead of the destinationName of the"
                            + " endpoint. It is a queue or a topic as the endpoint is. The producer removes the header from the"
                            + " message.",
              javaType = "String")
    String JMS_DESTINATION_NAME = "CamelJMSDestinationName";
    @Metadata(label = "producer",
              description = "The time in millis that the producer waits for the reply of this request/reply (InOut) message,"
                            + " instead of the requestTimeout of the endpoint.",
              javaType = "long")
    String JMS_REQUEST_TIMEOUT = "CamelJmsRequestTimeout";
    String JMS_DELIVERY_MODE = "CamelJmsDeliveryMode";
    @Metadata(label = "producer",
              description = "The JMSCorrelationID of the message. The producer sets it on the message it sends; for request/reply"
                            + " (InOut) without this header, Camel generates one, and matches the reply by it. The consumer sets"
                            + " the header from the received message, and gives its reply the JMSCorrelationID of the request (or"
                            + " its JMSMessageID when it has none).",
              javaType = "String")
    String JMS_CORRELATION_ID = JmsConstants.JMS_CORRELATION_ID;
    @Metadata(label = "producer",
              description = "The reply-to destination (a jakarta.jms.Destination, or a name where a queue: or topic: prefix"
                            + " selects the type) to set as JMSReplyTo of a message that the producer sends without expecting a"
                            + " reply (InOnly). It is kept only with preserveMessageQos or explicitQosEnabled, and replyToOverride"
                            + " takes precedence. For request/reply (InOut), Camel sets JMSReplyTo to the queue it receives the"
                            + " reply on. The consumer sets the header to the JMSReplyTo of the received message.",
              javaType = "String")
    String JMS_REPLY_TO = JmsConstants.JMS_REPLY_TO;
    @Metadata(label = "consumer,batch",
              description = "The number of messages in the batch, which is the size of the list in the body, set by the consumer"
                            + " when batching is enabled.",
              javaType = "int")
    String SJMS_BATCH_SIZE_HEADER = "CamelSjmsBatchSize";

}
