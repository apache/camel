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
package org.apache.camel.spi;

/**
 * @since 3.0
 */
public interface CircuitBreakerConstants {

    /**
     * Whether the exchange was processed successfully by the circuit breaker
     */
    @Metadata(label = "circuitBreaker", description = "Whether the exchange was processed successfully by the circuit breaker",
              javaType = "boolean")
    String RESPONSE_SUCCESSFUL_EXECUTION = "CamelCircuitBreakerSuccessfulExecution";
    /**
     * Whether the exchange was processed by the onFallback by the circuit breaker
     */
    @Metadata(label = "circuitBreaker",
              description = "Whether the exchange was processed by the onFallback by the circuit breaker", javaType = "boolean")
    String RESPONSE_FROM_FALLBACK = "CamelCircuitBreakerResponseFromFallback";
    /**
     * Whether the call did not complete normally and the circuit breaker short circuited the exchange, to the
     * onFallback if there is one. This is true for a failed call, a timeout and a rejected call alike; use
     * CamelCircuitBreakerResponseRejected to know whether the call was attempted.
     */
    @Metadata(label = "circuitBreaker",
              description = "Whether the call did not complete normally and the circuit breaker short circuited the exchange, to the onFallback if there is one."
                            + " This is true for a failed call, a timeout and a rejected call alike; use CamelCircuitBreakerResponseRejected to know whether the call was attempted.",
              javaType = "boolean")
    String RESPONSE_SHORT_CIRCUITED = "CamelCircuitBreakerResponseShortCircuited";
    /**
     * Whether the exchange timed out during processing by the circuit breaker
     */
    @Metadata(label = "circuitBreaker", description = "Whether the exchange timed out during processing by the circuit breaker",
              javaType = "boolean")
    String RESPONSE_TIMED_OUT = "CamelCircuitBreakerResponseTimedOut";
    /**
     * Whether the circuit breaker rejected the call without attempting it, because the breaker is open or the bulkhead
     * is full. Also set inside the onFallback, where it tells a dead service apart from a single failed call.
     */
    @Metadata(label = "circuitBreaker",
              description = "Whether the circuit breaker rejected the call without attempting it, because the breaker is open or the bulkhead is full."
                            + " Also set inside the onFallback, where it tells a dead service apart from a single failed call.",
              javaType = "boolean")
    String RESPONSE_REJECTED = "CamelCircuitBreakerResponseRejected";
    /**
     * Whether the circuit breaker ignored an exception during processing
     */
    @Metadata(label = "circuitBreaker", description = "Whether the circuit breaker ignored an exception during processing",
              javaType = "boolean")
    String RESPONSE_IGNORED = "CamelCircuitBreakerResponseIgnored";
    /**
     * The state of the circuit breaker
     */
    @Metadata(label = "circuitBreaker", description = "The state of the circuit breaker",
              javaType = "String", enums = "CLOSED,OPEN,FORCED_OPEN,HALF_OPEN")
    String RESPONSE_STATE = "CamelCircuitBreakerState";

}
