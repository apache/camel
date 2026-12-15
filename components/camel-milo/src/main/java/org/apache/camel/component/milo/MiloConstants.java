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
package org.apache.camel.component.milo;

import org.apache.camel.spi.Metadata;

public final class MiloConstants {

    // The schemes
    public static final String SCHEME_BROWSE = "milo-browse";
    public static final String SCHEME_CLIENT = "milo-client";
    public static final String SCHEME_SERVER = "milo-server";

    /**
     * A List of node IDs. The milo-client producer reads the values of these nodes instead of writing the body. The
     * milo-browse producer browses from these nodes instead of the node option, and sets the header to the List of the
     * node IDs that it found.
     */
    @Metadata(label = "producer",
              description = "A List of node IDs. The milo-client producer reads the values of these nodes instead of"
                            + " writing the body. The milo-browse producer browses from these nodes instead of the node"
                            + " option, and sets the header to the List of the node IDs that it found.",
              javaType = "List")
    public static final String HEADER_NODE_IDS = "CamelMiloNodeIds";
    /**
     * Whether the producer waits for the outcome of a write or method call, and sets it as the body. It replaces the
     * defaultAwaitWrites option. Reads always wait.
     */
    @Metadata(label = "producer",
              description = "Whether the producer waits for the outcome of a write or method call, and sets it as"
                            + " the body. It replaces the defaultAwaitWrites option. Reads always wait.",
              javaType = "Boolean",
              applicableFor = SCHEME_CLIENT)
    public static final String HEADER_AWAIT = "CamelMiloAwait";
    /**
     * The node ID of the value, as configured in the node or nodes option. Not to be confused with CamelMiloNodeIds,
     * the list of nodes that the producer reads.
     */
    @Metadata(label = "consumer",
              description = "The node ID of the value, as configured in the node or nodes option. Not to be confused with"
                            + " CamelMiloNodeIds, the list of nodes that the producer reads.",
              javaType = "String", applicableFor = SCHEME_CLIENT)
    public static final String HEADER_NODE_ID = "CamelMiloNodeId";

    private MiloConstants() {

    }
}
