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
package org.apache.camel.component.jcache;

import org.apache.camel.spi.Metadata;

public interface JCacheConstants {
    /**
     * The cache operation to perform, such as PUT or GET (case insensitive). Takes precedence over the action option.
     */
    @Metadata(label = "producer",
              description = "The cache operation to perform, such as PUT or GET (case insensitive). Takes precedence "
                            + "over the action option.",
              javaType = "String")
    String ACTION = "CamelJCacheAction";
    /**
     * Whether the PUTIFABSENT, REPLACE or REMOVE operation changed the cache.
     */
    @Metadata(label = "producer", description = "Whether the PUTIFABSENT, REPLACE or REMOVE operation changed the cache.",
              javaType = "boolean")
    String RESULT = "CamelJCacheResult";
    /**
     * The type of the cache entry event: CREATED, UPDATED, REMOVED or EXPIRED.
     */
    @Metadata(label = "consumer", description = "The type of the cache entry event: CREATED, UPDATED, REMOVED or EXPIRED.",
              javaType = "String")
    String EVENT_TYPE = "CamelJCacheEventType";
    /**
     * The key of the cache entry: for the producer, the entry to operate on; for the consumer, the entry of the event.
     */
    @Metadata(description = "The key of the cache entry: for the producer, the entry to operate on; for the consumer, "
                            + "the entry of the event.",
              javaType = "Object")
    String KEY = "CamelJCacheKey";
    /**
     * The set of keys of the GETALL, REMOVEALL and INVOKE operations. REMOVEALL without it removes all the entries, and
     * INVOKE with it invokes the EntryProcessor on these keys instead of the CamelJCacheKey header.
     */
    @Metadata(label = "producer",
              description = "The set of keys of the GETALL, REMOVEALL and INVOKE operations. REMOVEALL without it "
                            + "removes all the entries, and INVOKE with it invokes the EntryProcessor on these keys "
                            + "instead of the CamelJCacheKey header.",
              javaType = "Set<Object>")
    String KEYS = "CamelJCacheKeys";
    /**
     * For the consumer, the previous value of the entry of an UPDATED, REMOVED or EXPIRED event, when the provider
     * gives it (see oldValueRequired). For the producer, the value that the entry must have for REPLACE and REMOVE to
     * change it.
     */
    @Metadata(label = "consumer",
              description = "For the consumer, the previous value of the entry of an UPDATED, REMOVED or EXPIRED event, "
                            + "when the provider gives it (see oldValueRequired). For the producer, the value that the "
                            + "entry must have for REPLACE and REMOVE to change it.",
              javaType = "Object")
    String OLD_VALUE = "CamelJCacheOldValue";
    /**
     * The EntryProcessor that the INVOKE operation invokes on the entry of the CamelJCacheKey header, or on the entries
     * of the CamelJCacheKeys header.
     */
    @Metadata(label = "producer",
              description = "The EntryProcessor that the INVOKE operation invokes on the entry of the CamelJCacheKey "
                            + "header, or on the entries of the CamelJCacheKeys header.",
              javaType = "javax.cache.processor.EntryProcessor<Object, Object, Object>")
    String ENTRY_PROCESSOR = "CamelJCacheEntryProcessor";
    /**
     * The arguments for the EntryProcessor of the INVOKE operation, as a Collection. The EntryProcessor gets the
     * elements of the Collection as its arguments, in their order. Without it, the EntryProcessor gets no arguments.
     */
    @Metadata(label = "producer",
              description = "The arguments for the EntryProcessor of the INVOKE operation, as a Collection. The "
                            + "EntryProcessor gets the elements of the Collection as its arguments, in their order. "
                            + "Without it, the EntryProcessor gets no arguments.",
              javaType = "Collection<Object>")
    String ARGUMENTS = "CamelJCacheEntryArgs";
}
