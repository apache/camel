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
package org.apache.camel.component.ehcache;

import org.apache.camel.spi.Metadata;

public interface EhcacheConstants {
    /**
     * The cache action to perform: CLEAR, PUT, PUT_ALL, PUT_IF_ABSENT, GET, GET_ALL, REMOVE, REMOVE_ALL or REPLACE. It
     * takes precedence over the action option.
     */
    @Metadata(description = "The cache action to perform: CLEAR, PUT, PUT_ALL, PUT_IF_ABSENT, GET, GET_ALL, REMOVE,"
                            + " REMOVE_ALL or REPLACE. It takes precedence over the action option.",
              javaType = "String")
    String ACTION = "CamelEhcacheAction";
    /**
     * Set by the producer: true when the action returned a value, which is the value of the key in the body for GET,
     * the Map in the body for GET_ALL (also when empty), and the previous value of the key in the CamelEhcacheOldValue
     * header for PUT_IF_ABSENT and for REPLACE without that header.
     */
    @Metadata(description = "Set by the producer: true when the action returned a value, which is the value of the key"
                            + " in the body for GET, the Map in the body for GET_ALL (also when empty), and the previous"
                            + " value of the key in the CamelEhcacheOldValue header for PUT_IF_ABSENT and for REPLACE"
                            + " without that header.",
              javaType = "Boolean")
    String ACTION_HAS_RESULT = "CamelEhcacheActionHasResult";
    /**
     * Set by the producer: false when the action left the cache as it was: a REMOVE or REPLACE with the
     * CamelEhcacheOldValue header when the key was not mapped to that value, a REPLACE without that header when the key
     * had no value, and a PUT_IF_ABSENT when the key already had a value; true otherwise, also when GET found no value.
     */
    @Metadata(description = "Set by the producer: false when the action left the cache as it was: a REMOVE or REPLACE with"
                            + " the CamelEhcacheOldValue header when the key was not mapped to that value, a REPLACE without"
                            + " that header when the key had no value, and a PUT_IF_ABSENT when the key already had a"
                            + " value; true otherwise, also when GET found no value.",
              javaType = "Boolean")
    String ACTION_SUCCEEDED = "CamelEhcacheActionSucceeded";
    /**
     * The key of the cache entry. The producer uses it for PUT, PUT_IF_ABSENT, GET, REMOVE and REPLACE, converted to
     * the key type of the cache, and it takes precedence over the key option. The consumer sets it to the key of the
     * entry of the event.
     */
    @Metadata(description = "The key of the cache entry. The producer uses it for PUT, PUT_IF_ABSENT, GET, REMOVE and"
                            + " REPLACE, converted to the key type of the cache, and it takes precedence over the key option."
                            + " The consumer sets it to the key of the entry of the event.",
              javaType = "Object")
    String KEY = "CamelEhcacheKey";
    /**
     * The keys for GET_ALL and REMOVE_ALL, converted to the key type of the cache. When not set, these actions use no
     * key.
     */
    @Metadata(description = "The keys for GET_ALL and REMOVE_ALL, converted to the key type of the cache. When not set,"
                            + " these actions use no key.",
              javaType = "Set<Object>")
    String KEYS = "CamelEhcacheKeys";
    /**
     * The value to store for PUT, PUT_IF_ABSENT and REPLACE, or the Map of the entries for PUT_ALL. It takes precedence
     * over the message body, and is converted to the value type of the cache (the keys and values of the Map to the key
     * and value types).
     */
    @Metadata(description = "The value to store for PUT, PUT_IF_ABSENT and REPLACE, or the Map of the entries for PUT_ALL."
                            + " It takes precedence over the message body, and is converted to the value type of the cache"
                            + " (the keys and values of the Map to the key and value types).",
              javaType = "Object")
    String VALUE = "CamelEhcacheValue";
    /**
     * For REMOVE and REPLACE, the value that the key must be mapped to for the entry to be removed or replaced,
     * converted to the value type of the cache. The producer sets it to the value the key already had for PUT_IF_ABSENT
     * (which then stores nothing), and to the replaced value for REPLACE without this header. The consumer sets it to
     * the value of the entry before the event, null for CREATED.
     */
    @Metadata(description = "For REMOVE and REPLACE, the value that the key must be mapped to for the entry to be removed"
                            + " or replaced, converted to the value type of the cache. The producer sets it to the value the key already had for PUT_IF_ABSENT (which"
                            + " then stores nothing), and to the replaced value for REPLACE without this header. The"
                            + " consumer sets it to the value of the entry before the event, null for CREATED.",
              javaType = "Object")
    String OLD_VALUE = "CamelEhcacheOldValue";
    /**
     * The type of the cache event that the consumer received: CREATED, UPDATED, REMOVED, EXPIRED or EVICTED.
     */
    @Metadata(description = "The type of the cache event that the consumer received: CREATED, UPDATED, REMOVED, EXPIRED or"
                            + " EVICTED.",
              javaType = "org.ehcache.event.EventType")
    String EVENT_TYPE = "CamelEhcacheEventType";

    String ACTION_CLEAR = "CLEAR";
    String ACTION_PUT = "PUT";
    String ACTION_PUT_ALL = "PUT_ALL";
    String ACTION_PUT_IF_ABSENT = "PUT_IF_ABSENT";
    String ACTION_GET = "GET";
    String ACTION_GET_ALL = "GET_ALL";
    String ACTION_REMOVE = "REMOVE";
    String ACTION_REMOVE_ALL = "REMOVE_ALL";
    String ACTION_REPLACE = "REPLACE";
}
