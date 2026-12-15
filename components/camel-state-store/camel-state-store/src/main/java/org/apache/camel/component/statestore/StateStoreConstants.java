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
package org.apache.camel.component.statestore;

import org.apache.camel.spi.Metadata;

/**
 * Constants for the State Store component.
 *
 * @since 4.23
 */
public final class StateStoreConstants {

    /**
     * The operation to perform, which overrides the operation option. A String value is matched to the operation name
     * ignoring case.
     */
    @Metadata(description = "The operation to perform, which overrides the operation option. A String value is matched to"
                            + " the operation name ignoring case.",
              javaType = "org.apache.camel.component.statestore.StateStoreOperations",
              label = "producer")
    public static final String OPERATION = "CamelStateStoreOperation";

    /**
     * The key of the entry. Required by put, putIfAbsent, get, delete and contains; keys, size and clear do not use it.
     */
    @Metadata(description = "The key of the entry. Required by put, putIfAbsent, get, delete and contains; keys, size and"
                            + " clear do not use it.",
              javaType = "String", label = "producer")
    public static final String KEY = "CamelStateStoreKey";

    /**
     * The time to live in milliseconds of the entry that put or putIfAbsent stores, which overrides the ttl option. 0
     * or a negative value means that the entry does not expire.
     */
    @Metadata(description = "The time to live in milliseconds of the entry that put or putIfAbsent stores, which overrides"
                            + " the ttl option. 0 or a negative value means that the entry does not expire.",
              javaType = "Long", label = "producer")
    public static final String TTL = "CamelStateStoreTtl";

    private StateStoreConstants() {
    }
}
