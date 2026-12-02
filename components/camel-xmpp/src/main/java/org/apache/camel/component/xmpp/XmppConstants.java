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
package org.apache.camel.component.xmpp;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel XMPP module
 */
public interface XmppConstants {
    @Metadata(label = "consumer",
              description = "The type of the received XMPP message, such as chat, groupchat, normal or headline (a pubsub"
                            + " notification).",
              javaType = "org.jivesoftware.smack.packet.Message.Type")
    String MESSAGE_TYPE = "CamelXmppMessageType";
    @Metadata(label = "consumer", description = "The subject of the received XMPP message, or null when it has none.",
              javaType = "String")
    String SUBJECT = "CamelXmppSubject";
    @Metadata(label = "consumer",
              description = "The thread ID of the received XMPP message, which identifies the conversation it is part of,"
                            + " or null when it has none.",
              javaType = "String")
    String THREAD_ID = "CamelXmppThreadID";
    @Metadata(label = "consumer", description = "The JID of the sender of the received XMPP message.",
              javaType = "org.jxmpp.jid.Jid")
    String FROM = "CamelXmppFrom";

    /**
     * @deprecated use {@link #STANZA_ID} instead.
     */
    @Deprecated
    @Metadata(label = "consumer", description = "The stanza ID of the received XMPP message, the same value as"
                                                + " CamelXmppStanzaID.",
              javaType = "String", deprecationNote = "Use CamelXmppStanzaID instead.")
    String PACKET_ID = "CamelXmppPacketID";

    @Metadata(label = "consumer", description = "The stanza ID of the received XMPP message, or null when it has none.",
              javaType = "String")
    String STANZA_ID = "CamelXmppStanzaID";
    @Metadata(label = "consumer", description = "The JID of the recipient of the received XMPP message.",
              javaType = "org.jxmpp.jid.Jid")
    String TO = "CamelXmppTo";
    @Metadata(label = "producer",
              description = "The subject of the XMPP message that the private chat and group chat producers send. The header"
                            + " name is matched case-insensitively. It is an XMPP message field, so it is not added as a"
                            + " message property like the other headers.",
              javaType = "String")
    String MESSAGE_SUBJECT = "subject";
    @Metadata(label = "producer",
              description = "The language of the XMPP message that the private chat and group chat producers send, such as"
                            + " en (the xml:lang attribute). The header name is matched case-insensitively. It is not added"
                            + " as a message property like the other headers.",
              javaType = "String")
    String MESSAGE_LANGUAGE = "language";
    @Metadata(label = "consumer",
              description = "The received Smack message, set by the consumer when the doc option is true. The pubsub producer"
                            + " sets it to the PubSub packet that it sends.",
              javaType = "org.jivesoftware.smack.packet.Message")
    String DOC_HEADER = "CamelXmppDoc";
}
