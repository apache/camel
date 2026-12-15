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
package org.apache.camel.component.mina;

import org.apache.camel.spi.Metadata;

/**
 * Mina constants
 */
public final class MinaConstants {

    /**
     * Whether to close the session when the exchange is complete, overriding the disconnect option. A consumer closes
     * it after it writes the reply, a producer after the exchange is done.
     */
    @Metadata(description = "Whether to close the session when the exchange is complete, overriding the disconnect option."
                            + " A consumer closes it after it writes the reply, a producer after the exchange is done.",
              javaType = "Boolean")
    public static final String MINA_CLOSE_SESSION_WHEN_COMPLETE = "CamelMinaCloseSessionWhenComplete";
    /**
     * The Apache MINA IoSession that received the message.
     */
    @Metadata(label = "consumer", description = "The Apache MINA IoSession that received the message.",
              javaType = "org.apache.mina.core.session.IoSession")
    public static final String MINA_IOSESSION = "CamelMinaIoSession";
    /**
     * The local socket address of the session that received the message.
     */
    @Metadata(label = "consumer", description = "The local socket address of the session that received the message.",
              javaType = "java.net.SocketAddress")
    public static final String MINA_LOCAL_ADDRESS = "CamelMinaLocalAddress";
    /**
     * The socket address of the remote peer that sent the message.
     */
    @Metadata(label = "consumer", description = "The socket address of the remote peer that sent the message.",
              javaType = "java.net.SocketAddress")
    public static final String MINA_REMOTE_ADDRESS = "CamelMinaRemoteAddress";

    private MinaConstants() {
        // Utility class
    }
}
