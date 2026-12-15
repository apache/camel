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
package org.apache.camel.component.ignite;

import org.apache.camel.spi.Metadata;

/**
 * Ignite Component constants.
 */
public final class IgniteConstants {

    // Schemes
    public static final String SCHEME_CACHE = "ignite-cache";
    public static final String SCHEME_COMPUTE = "ignite-compute";
    public static final String SCHEME_MESSAGING = "ignite-messaging";
    public static final String SCHEME_QUEUE = "ignite-queue";
    public static final String SCHEME_SET = "ignite-set";
    public static final String SCHEME_EVENTS = "ignite-events";
    public static final String SCHEME_IDGEN = "ignite-idgen";

    // Ignite Cache.
    /**
     * The key of the cache entry. PUT and REPLACE store the body under this key; GET and REMOVE use it as the key, or
     * else the body (a Set as several keys). The consumer sets it to the key of the entry that changed.
     */
    @Metadata(description = "The key of the cache entry. PUT and REPLACE store the body under this key; GET and REMOVE"
                            + " use it as the key, or else the body (a Set as several keys). The consumer sets it to the key"
                            + " of the entry that changed.",
              javaType = "Object",
              applicableFor = SCHEME_CACHE)
    public static final String IGNITE_CACHE_KEY = "CamelIgniteCacheKey";
    /**
     * The Ignite Query, such as a ScanQuery, that the QUERY operation runs. Without this header, the body must be the
     * query.
     */
    @Metadata(label = "producer",
              description = "The Ignite Query, such as a ScanQuery, that the QUERY operation runs. Without this header, the"
                            + " body must be the query.",
              javaType = "org.apache.ignite.cache.query.Query", applicableFor = SCHEME_CACHE)
    public static final String IGNITE_CACHE_QUERY = "CamelIgniteCacheQuery";
    /**
     * The cache operation to invoke, overriding the operation option.
     */
    @Metadata(label = "producer", description = "The cache operation to invoke, overriding the operation option.",
              javaType = "org.apache.camel.component.ignite.cache.IgniteCacheOperation", applicableFor = SCHEME_CACHE)
    public static final String IGNITE_CACHE_OPERATION = "CamelIgniteCacheOperation";
    /**
     * The CachePeekMode, or a Collection of them, that selects the entries the SIZE operation counts, overriding the
     * cachePeekMode option.
     */
    @Metadata(label = "producer",
              description = "The CachePeekMode, or a Collection of them, that selects the entries the SIZE operation"
                            + " counts, overriding the cachePeekMode option.",
              javaType = "org.apache.ignite.cache.CachePeekMode", applicableFor = SCHEME_CACHE)
    public static final String IGNITE_CACHE_PEEK_MODE = "CamelIgniteCachePeekMode";
    /**
     * The type of the cache entry event the continuous query consumer received: CREATED, UPDATED, REMOVED or EXPIRED.
     * Set only with oneExchangePerUpdate=true.
     */
    @Metadata(label = "consumer",
              description = "The type of the cache entry event the continuous query consumer received: CREATED, UPDATED,"
                            + " REMOVED or EXPIRED. Set only with oneExchangePerUpdate=true.",
              javaType = "javax.cache.event.EventType", applicableFor = SCHEME_CACHE)
    public static final String IGNITE_CACHE_EVENT_TYPE = "CamelIgniteCacheEventType";
    /**
     * The name of the cache the consumer received the entry from. The producer does not read it: to choose the cache
     * per message, use a dynamic endpoint such as toD or the Recipient List EIP.
     */
    @Metadata(label = "consumer",
              description = "The name of the cache the consumer received the entry from. The producer does not read it: to"
                            + " choose the cache per message, use a dynamic endpoint such as toD or the Recipient List EIP.",
              javaType = "String", applicableFor = SCHEME_CACHE)
    public static final String IGNITE_CACHE_NAME = "CamelIgniteCacheName";
    /**
     * With this header, REPLACE replaces the value only when the current value of the key equals this one; without it,
     * REPLACE replaces the value when the key exists. The consumer sets it to the value the entry had before the change
     * (with oneExchangePerUpdate=true).
     */
    @Metadata(description = "With this header, REPLACE replaces the value only when the current value of the key equals this"
                            + " one; without it, REPLACE replaces the value when the key exists. The consumer sets it to the"
                            + " value the entry had before the change (with oneExchangePerUpdate=true).",
              javaType = "Object", applicableFor = SCHEME_CACHE)
    public static final String IGNITE_CACHE_OLD_VALUE = "CamelIgniteCacheOldValue";

    // Ignite Messaging.
    /**
     * The topic the producer sends to, overriding the topic of the endpoint. The consumer sets it to the topic it
     * received the message on; while the header still holds that topic, the producer ignores it and sends to the topic
     * of its endpoint.
     */
    @Metadata(description = "The topic the producer sends to, overriding the topic of the endpoint. The consumer sets it to"
                            + " the topic it received the message on; while the header still holds that topic, the producer"
                            + " ignores it and sends to the topic of its endpoint.",
              javaType = "String", applicableFor = SCHEME_MESSAGING)
    public static final String IGNITE_MESSAGING_TOPIC = "CamelIgniteMessagingTopic";
    // exchange property the consumer sets to the topic a message was received on, so that the producer can tell the topic
    // header the consumer sets apart from a topic chosen by the route. A route that wants to send a received message back
    // to its topic with the header removes the property.
    public static final String IGNITE_MESSAGING_RECEIVED_TOPIC = "CamelIgniteMessagingReceivedTopic";
    /**
     * The ID of the cluster node that sent the message.
     */
    @Metadata(label = "consumer",
              description = "The ID of the cluster node that sent the message.",
              javaType = "java.util.UUID", applicableFor = SCHEME_MESSAGING)
    public static final String IGNITE_MESSAGING_UUID = "CamelIgniteMessagingUUID";

    // Ignite Compute.
    /**
     * The compute operation to perform, overriding the executionType option.
     */
    @Metadata(label = "producer", description = "The compute operation to perform, overriding the executionType option.",
              javaType = "org.apache.camel.component.ignite.compute.IgniteComputeExecutionType", applicableFor = SCHEME_COMPUTE)
    public static final String IGNITE_COMPUTE_EXECUTION_TYPE = "CamelIgniteComputeExecutionType";
    /**
     * The argument of the job. APPLY passes it to the IgniteClosure, once per element when it is a Collection;
     * BROADCAST of an IgniteClosure passes it to the closure on each node; EXECUTE passes it to the ComputeTask (with
     * the taskName option, only when there is no body).
     */
    @Metadata(label = "producer",
              description = "The argument of the job. APPLY passes it to the IgniteClosure, once per element when it is a"
                            + " Collection; BROADCAST of an IgniteClosure passes it to the closure on each node; EXECUTE passes"
                            + " it to the ComputeTask (with the taskName option, only when there is no body).",
              javaType = "Object or java.util.Collection<Object>", applicableFor = SCHEME_COMPUTE)
    public static final String IGNITE_COMPUTE_PARAMS = "CamelIgniteComputeParameters";
    /**
     * An IgniteReducer that reduces the results of the jobs to one result: used by CALL of a Collection of
     * IgniteCallables, and by APPLY with a Collection of parameters.
     */
    @Metadata(label = "producer",
              description = "An IgniteReducer that reduces the results of the jobs to one result: used by CALL of a"
                            + " Collection of IgniteCallables, and by APPLY with a Collection of parameters.",
              javaType = "org.apache.ignite.lang.IgniteReducer", applicableFor = SCHEME_COMPUTE)
    public static final String IGNITE_COMPUTE_REDUCER = "CamelIgniteComputeReducer";
    /**
     * The name of the cache of the affinity key, required by AFFINITY_CALL and AFFINITY_RUN.
     */
    @Metadata(label = "producer",
              description = "The name of the cache of the affinity key, required by AFFINITY_CALL and AFFINITY_RUN.",
              javaType = "String", applicableFor = SCHEME_COMPUTE)
    public static final String IGNITE_COMPUTE_AFFINITY_CACHE_NAME = "CamelIgniteComputeAffinityCacheName";
    /**
     * The affinity key, required by AFFINITY_CALL and AFFINITY_RUN: the job runs on the node that holds the data of
     * this key in the affinity cache.
     */
    @Metadata(label = "producer",
              description = "The affinity key, required by AFFINITY_CALL and AFFINITY_RUN: the job runs on the node that"
                            + " holds the data of this key in the affinity cache.",
              javaType = "Object", applicableFor = SCHEME_COMPUTE)
    public static final String IGNITE_COMPUTE_AFFINITY_KEY = "CamelIgniteComputeAffinityKey";

    // Ignite Sets.
    /**
     * The set operation to invoke, overriding the operation option.
     */
    @Metadata(label = "producer", description = "The set operation to invoke, overriding the operation option.",
              javaType = "org.apache.camel.component.ignite.set.IgniteSetOperation", applicableFor = SCHEME_SET)
    public static final String IGNITE_SETS_OPERATION = "CamelIgniteSetsOperation";

    // Ignite ID Gen.
    /**
     * The ID generator operation to invoke, overriding the operation option.
     */
    @Metadata(label = "producer", description = "The ID generator operation to invoke, overriding the operation option.",
              javaType = "org.apache.camel.component.ignite.idgen.IgniteIdGenOperation", applicableFor = SCHEME_IDGEN)
    public static final String IGNITE_IDGEN_OPERATION = "CamelIgniteIdGenOperation";

    // Ignite Queues.
    /**
     * The queue operation to invoke, overriding the operation option.
     */
    @Metadata(label = "producer", description = "The queue operation to invoke, overriding the operation option.",
              javaType = "org.apache.camel.component.ignite.queue.IgniteQueueOperation", applicableFor = SCHEME_QUEUE)
    public static final String IGNITE_QUEUE_OPERATION = "CamelIgniteQueueOperation";
    /**
     * The maximum number of elements the DRAIN operation removes from the queue. By default it removes all.
     */
    @Metadata(label = "producer",
              description = "The maximum number of elements the DRAIN operation removes from the queue. By default it"
                            + " removes all.",
              javaType = "Integer", applicableFor = SCHEME_QUEUE)
    public static final String IGNITE_QUEUE_MAX_ELEMENTS = "CamelIgniteQueueMaxElements";
    /**
     * The number of elements the DRAIN operation removed from the queue, set on the result.
     */
    @Metadata(label = "producer",
              description = "The number of elements the DRAIN operation removed from the queue, set on the result.",
              javaType = "Integer", applicableFor = SCHEME_QUEUE)
    public static final String IGNITE_QUEUE_TRANSFERRED_COUNT = "CamelIgniteQueueTransferredCount";
    /**
     * The timeout in milliseconds that OFFER and POLL wait for space or an element, overriding the timeoutMillis
     * option.
     */
    @Metadata(label = "producer",
              description = "The timeout in milliseconds that OFFER and POLL wait for space or an element, overriding the"
                            + " timeoutMillis option.",
              javaType = "Long", applicableFor = SCHEME_QUEUE)
    public static final String IGNITE_QUEUE_TIMEOUT_MILLIS = "CamelIgniteQueueTimeoutMillis";

    private IgniteConstants() {
    }

}
