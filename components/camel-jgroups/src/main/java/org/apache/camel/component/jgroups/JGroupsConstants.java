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
package org.apache.camel.component.jgroups;

import org.apache.camel.spi.Metadata;

public final class JGroupsConstants {

    /**
     * The {@code org.jgroups.Address} of the JChannel of the endpoint, that is the address of this member in the
     * cluster. The consumer sets it on each message and each {@code org.jgroups.View} it routes.
     */
    @Metadata(description = """
            The `org.jgroups.Address` of the JChannel of the endpoint, that is the address of this member in the \
            cluster. The consumer sets it on each message and each `org.jgroups.View` it routes.""",
              javaType = "org.jgroups.Address")
    public static final String HEADER_JGROUPS_CHANNEL_ADDRESS = "CamelJGroupsChannelAddress";
    /**
     * *Consumer*: The destination {@code org.jgroups.Address} of the received message ({@code Message.getDest()}): null
     * for a message sent to the whole cluster, the address of this member for a message sent to it only. *Producer*:
     * The {@code org.jgroups.Address} of the one member to send the message to; if not set, the message is sent to all
     * the members of the cluster. A value that is not an {@code org.jgroups.Address} fails the exchange.
     */
    @Metadata(description = """
            *Consumer*: The destination `org.jgroups.Address` of the received message (`Message.getDest()`): null for \
            a message sent to the whole cluster, the address of this member for a message sent to it only. \
            *Producer*: The `org.jgroups.Address` of the one member to send the message to; if not set, the message \
            is sent to all the members of the cluster. A value that is not an `org.jgroups.Address` fails the \
            exchange.""",
              javaType = "org.jgroups.Address")
    public static final String HEADER_JGROUPS_DEST = "CamelJGroupsDest";
    /**
     * *Consumer*: The {@code org.jgroups.Address} of the member that sent the received message ({@code
     * Message.getSrc()}). *Producer*: The source {@code org.jgroups.Address} to set on the message to send; if not set,
     * JGroups sets the address of this member. A value that is not an {@code org.jgroups.Address} fails the exchange.
     */
    @Metadata(description = """
            *Consumer*: The `org.jgroups.Address` of the member that sent the received message \
            (`Message.getSrc()`). *Producer*: The source `org.jgroups.Address` to set on the message to send; if not \
            set, JGroups sets the address of this member. A value that is not an `org.jgroups.Address` fails the \
            exchange.""",
              javaType = "org.jgroups.Address")
    public static final String HEADER_JGROUPS_SRC = "CamelJGroupsSrc";
    /**
     * The original {@code org.jgroups.Message} instance from which the body of the consumed message has been extracted.
     */
    @Metadata(description = """
            The original `org.jgroups.Message` instance from which the body of the
            consumed message has been extracted.""",
              javaType = "org.jgroups.Message")
    public static final String HEADER_JGROUPS_ORIGINAL_MESSAGE = "CamelJGroupsOriginalMessage";

    private JGroupsConstants() {

    }
}
