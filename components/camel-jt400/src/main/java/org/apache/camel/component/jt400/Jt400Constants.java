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
package org.apache.camel.component.jt400;

import org.apache.camel.spi.Metadata;

public interface Jt400Constants {

    //header names
    /**
     * For a data queue, the sender information of the entry, or an empty string when the data queue does not save
     * sender information. For a message queue, the job that sent the message, as job number/user/job name.
     */
    @Metadata(label = "consumer",
              description = "For a data queue, the sender information of the entry, or an empty string when the data queue"
                            + " does not save sender information. For a message queue, the job that sent the message, as"
                            + " job number/user/job name.",
              javaType = "String")
    String SENDER_INFORMATION = "CamelJt400SenderInformation";

    // Used only for keyed data queue support
    /**
     * The key of a keyed data queue entry: a String, or a byte array with format binary. The consumer sets it to the
     * key of the entry it read, and the producer writes the entry with this key (required for a keyed data queue).
     */
    @Metadata(description = "The key of a keyed data queue entry: a String, or a byte array with format binary. The consumer"
                            + " sets it to the key of the entry it read, and the producer writes the entry with this key"
                            + " (required for a keyed data queue).",
              javaType = "String or byte[]")
    String KEY = "CamelJt400Key";

    // Used only for message queue support
    /**
     * The received message, as an IBM Toolbox for Java QueuedMessage.
     */
    @Metadata(label = "consumer", description = "The received message, as an IBM Toolbox for Java QueuedMessage.",
              javaType = "com.ibm.as400.access.QueuedMessage")
    String MESSAGE = "CamelJt400Message";
    /**
     * The message identifier, such as CPF9898, when the message has one.
     */
    @Metadata(label = "consumer", description = "The message identifier, such as CPF9898, when the message has one.",
              javaType = "String")
    String MESSAGE_ID = "CamelJt400MessageID";
    /**
     * The name of the message file of the message, when the message has one.
     */
    @Metadata(label = "consumer", description = "The name of the message file of the message, when the message has one.",
              javaType = "String")
    String MESSAGE_FILE = "CamelJt400MessageFile";
    /**
     * The message type, as one of the message type constants of the AS400Message class, such as AS400Message.INQUIRY.
     */
    @Metadata(label = "consumer",
              description = "The message type, as one of the message type constants of the AS400Message class, such as"
                            + " AS400Message.INQUIRY.",
              javaType = "Integer")
    String MESSAGE_TYPE = "CamelJt400MessageType";
    /**
     * The message severity, from 0 to 99, or -1 when it is not set.
     */
    @Metadata(label = "consumer",
              description = "The message severity, from 0 to 99, or -1 when it is not set.",
              javaType = "Integer")
    String MESSAGE_SEVERITY = "CamelJt400MessageSeverity";
    /**
     * The default reply of an inquiry message, when it has one.
     */
    @Metadata(label = "consumer", description = "The default reply of an inquiry message, when it has one.",
              javaType = "String")
    String MESSAGE_DFT_RPY = "CamelJt400MessageDefaultReply";
    /**
     * The key of an inquiry message to reply to. The consumer sets it for each inquiry message it receives when
     * sendingReply is true. When the producer gets this header and the message body is not empty, it replies to the
     * inquiry message with this key, with the body as reply text, instead of sending a new informational message.
     */
    @Metadata(description = "The key of an inquiry message to reply to. The consumer sets it for each inquiry message it"
                            + " receives when sendingReply is true. When the producer gets this header and the message body"
                            + " is not empty, it replies to the inquiry message with this key, with the body as reply text,"
                            + " instead of sending a new informational message.",
              javaType = "byte[]")
    String MESSAGE_REPLYTO_KEY = "CamelJt400MessageReplyToKey";

}
