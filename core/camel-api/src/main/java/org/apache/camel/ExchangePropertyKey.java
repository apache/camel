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
package org.apache.camel;

import org.apache.camel.spi.CircuitBreakerConstants;
import org.jspecify.annotations.Nullable;

/**
 * Typed enum of the well-known {@link Exchange} property keys used by camel-core.
 * <p>
 * Each constant wraps the corresponding {@link Exchange} string constant and provides a type-safe alternative for
 * reading and writing internal exchange properties via {@link Exchange#getProperty(ExchangePropertyKey)} and
 * {@link Exchange#setProperty(ExchangePropertyKey, Object)}.
 *
 * @see   Exchange
 * @since 3.9
 */
public enum ExchangePropertyKey {

    AGGREGATED_COMPLETED_BY(Exchange.AGGREGATED_COMPLETED_BY),
    AGGREGATED_CORRELATION_KEY(Exchange.AGGREGATED_CORRELATION_KEY),
    AGGREGATED_SIZE(Exchange.AGGREGATED_SIZE),
    AGGREGATED_TIMEOUT(Exchange.AGGREGATED_TIMEOUT),
    AGGREGATION_COMPLETE_ALL_GROUPS(Exchange.AGGREGATION_COMPLETE_ALL_GROUPS),
    AGGREGATION_COMPLETE_ALL_GROUPS_INCLUSIVE(Exchange.AGGREGATION_COMPLETE_ALL_GROUPS_INCLUSIVE),
    AGGREGATION_COMPLETE_CURRENT_GROUP(Exchange.AGGREGATION_COMPLETE_CURRENT_GROUP),
    AGGREGATION_STRATEGY(Exchange.AGGREGATION_STRATEGY),
    ATTACHMENTS_SIZE(Exchange.ATTACHMENTS_SIZE),
    BATCH_COMPLETE(Exchange.BATCH_COMPLETE),
    BATCH_INDEX(Exchange.BATCH_INDEX),
    BATCH_SIZE(Exchange.BATCH_SIZE),
    BREADCRUMB_ID(Exchange.BREADCRUMB_ID_PROPERTY),
    CHARSET_NAME(Exchange.CHARSET_NAME),
    CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION),
    CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK),
    CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED(CircuitBreakerConstants.RESPONSE_SHORT_CIRCUITED),
    CIRCUIT_BREAKER_RESPONSE_TIMED_OUT(CircuitBreakerConstants.RESPONSE_TIMED_OUT),
    CIRCUIT_BREAKER_RESPONSE_REJECTED(CircuitBreakerConstants.RESPONSE_REJECTED),
    CIRCUIT_BREAKER_RESPONSE_IGNORED(CircuitBreakerConstants.RESPONSE_IGNORED),
    CIRCUIT_BREAKER_RESPONSE_STATE(CircuitBreakerConstants.RESPONSE_STATE),
    CLAIM_CHECK_REPOSITORY(Exchange.CLAIM_CHECK_REPOSITORY),
    CORRELATION_ID(Exchange.CORRELATION_ID),
    DEBUGGER_SELF_TIME(Exchange.DEBUGGER_SELF_TIME),
    DUPLICATE_MESSAGE(Exchange.DUPLICATE_MESSAGE),
    ERRORHANDLER_BRIDGE(Exchange.ERRORHANDLER_BRIDGE),
    ERRORHANDLER_CIRCUIT_DETECTED(Exchange.ERRORHANDLER_CIRCUIT_DETECTED),
    EVALUATE_EXPRESSION_RESULT(Exchange.EVALUATE_EXPRESSION_RESULT),
    EXCEPTION_CAUGHT(Exchange.EXCEPTION_CAUGHT),
    EXCEPTION_HANDLED(Exchange.EXCEPTION_HANDLED),
    FAILURE_ENDPOINT(Exchange.FAILURE_ENDPOINT),
    FAILURE_HANDLED(Exchange.FAILURE_HANDLED),
    FAILURE_ROUTE_ID(Exchange.FAILURE_ROUTE_ID),
    FAILURE_NODE_ID(Exchange.FAILURE_NODE_ID),
    FAILURE_LOCATION(Exchange.FAILURE_LOCATION),
    FATAL_FALLBACK_ERROR_HANDLER(Exchange.FATAL_FALLBACK_ERROR_HANDLER),
    FILE_EXCHANGE_FILE(Exchange.FILE_EXCHANGE_FILE),
    GROUPED_EXCHANGE(Exchange.GROUPED_EXCHANGE),
    INTERCEPTED_ENDPOINT(Exchange.INTERCEPTED_ENDPOINT),
    INTERCEPTED_NODE_ID(Exchange.INTERCEPTED_NODE_ID),
    INTERCEPTED_ROUTE_ENDPOINT_URI(Exchange.INTERCEPTED_ROUTE_ENDPOINT_URI),
    INTERCEPTED_ROUTE_ID(Exchange.INTERCEPTED_ROUTE_ID),
    INTERCEPT_SEND_TO_ENDPOINT_WHEN_MATCHED(Exchange.INTERCEPT_SEND_TO_ENDPOINT_WHEN_MATCHED),
    LOOP_INDEX(Exchange.LOOP_INDEX),
    LOOP_SIZE(Exchange.LOOP_SIZE),
    MESSAGE_BODY_SIZE(Exchange.MESSAGE_BODY_SIZE),
    MESSAGE_HEADERS_SIZE(Exchange.MESSAGE_HEADERS_SIZE),
    MESSAGE_HISTORY(Exchange.MESSAGE_HISTORY),
    MULTICAST_COMPLETE(Exchange.MULTICAST_COMPLETE),
    MULTICAST_INDEX(Exchange.MULTICAST_INDEX),
    ON_COMPLETION(Exchange.ON_COMPLETION),
    ON_COMPLETION_ROUTE_IDS(Exchange.ON_COMPLETION_ROUTE_IDS),
    ON_COMPLETION_FIRED_IDS(Exchange.ON_COMPLETION_FIRED_IDS),
    ON_COMPLETION_CONFIG_REGISTERED_ROUTES(Exchange.ON_COMPLETION_CONFIG_REGISTERED_ROUTES),
    @Deprecated(since = "4.14.0")
    PARENT_UNIT_OF_WORK(Exchange.PARENT_UNIT_OF_WORK),
    RECEIVED_TIMESTAMP(Exchange.RECEIVED_TIMESTAMP),
    RECIPIENT_LIST_ENDPOINT(Exchange.RECIPIENT_LIST_ENDPOINT),
    SKIP_OVER(Exchange.SKIP_OVER),
    SLIP_ENDPOINT(Exchange.SLIP_ENDPOINT),
    SLIP_PRODUCER(Exchange.SLIP_PRODUCER),
    SPLIT_COMPLETE(Exchange.SPLIT_COMPLETE),
    SPLIT_INDEX(Exchange.SPLIT_INDEX),
    SPLIT_RESULT(Exchange.SPLIT_RESULT),
    SPLIT_SIZE(Exchange.SPLIT_SIZE),
    SPLIT_WATERMARK(Exchange.SPLIT_WATERMARK),
    STEP_ID(Exchange.STEP_ID),
    STREAM_CACHE_UNIT_OF_WORK(Exchange.STREAM_CACHE_UNIT_OF_WORK),
    TELEMETRY_SPAN_ID(Exchange.TELEMETRY_SPAN_ID),
    TELEMETRY_TRACE_ID(Exchange.TELEMETRY_TRACE_ID),
    TO_ENDPOINT(Exchange.TO_ENDPOINT),
    TRY_ROUTE_BLOCK(Exchange.TRY_ROUTE_BLOCK),
    UNIT_OF_WORK_EXHAUSTED(Exchange.UNIT_OF_WORK_EXHAUSTED),
    // special for camel-tracing/open-telemetry
    @Deprecated(since = "4.19.0")
    OTEL_ACTIVE_SPAN(Exchange.OTEL_ACTIVE_SPAN),
    @Deprecated(since = "4.19.0")
    OTEL_CLOSE_CLIENT_SCOPE(Exchange.OTEL_CLOSE_CLIENT_SCOPE);

    private final String name;

    ExchangePropertyKey(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public static @Nullable ExchangePropertyKey asExchangePropertyKey(String name) {
        switch (name) {
            case Exchange.AGGREGATED_COMPLETED_BY:
                return AGGREGATED_COMPLETED_BY;
            case Exchange.AGGREGATED_CORRELATION_KEY:
                return AGGREGATED_CORRELATION_KEY;
            case Exchange.AGGREGATED_SIZE:
                return AGGREGATED_SIZE;
            case Exchange.AGGREGATED_TIMEOUT:
                return AGGREGATED_TIMEOUT;
            case Exchange.AGGREGATION_COMPLETE_ALL_GROUPS:
                return AGGREGATION_COMPLETE_ALL_GROUPS;
            case Exchange.AGGREGATION_COMPLETE_ALL_GROUPS_INCLUSIVE:
                return AGGREGATION_COMPLETE_ALL_GROUPS_INCLUSIVE;
            case Exchange.AGGREGATION_COMPLETE_CURRENT_GROUP:
                return AGGREGATION_COMPLETE_CURRENT_GROUP;
            case Exchange.AGGREGATION_STRATEGY:
                return AGGREGATION_STRATEGY;
            case Exchange.ATTACHMENTS_SIZE:
                return ATTACHMENTS_SIZE;
            case Exchange.BATCH_COMPLETE:
                return BATCH_COMPLETE;
            case Exchange.BATCH_INDEX:
                return BATCH_INDEX;
            case Exchange.BATCH_SIZE:
                return BATCH_SIZE;
            case Exchange.BREADCRUMB_ID_PROPERTY:
                return BREADCRUMB_ID;
            case Exchange.CHARSET_NAME:
                return CHARSET_NAME;
            case CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION:
                return CIRCUIT_BREAKER_RESPONSE_SUCCESSFUL_EXECUTION;
            case CircuitBreakerConstants.RESPONSE_FROM_FALLBACK:
                return CIRCUIT_BREAKER_RESPONSE_FROM_FALLBACK;
            case CircuitBreakerConstants.RESPONSE_SHORT_CIRCUITED:
                return CIRCUIT_BREAKER_RESPONSE_SHORT_CIRCUITED;
            case CircuitBreakerConstants.RESPONSE_TIMED_OUT:
                return CIRCUIT_BREAKER_RESPONSE_TIMED_OUT;
            case CircuitBreakerConstants.RESPONSE_REJECTED:
                return CIRCUIT_BREAKER_RESPONSE_REJECTED;
            case CircuitBreakerConstants.RESPONSE_IGNORED:
                return CIRCUIT_BREAKER_RESPONSE_IGNORED;
            case CircuitBreakerConstants.RESPONSE_STATE:
                return CIRCUIT_BREAKER_RESPONSE_STATE;
            case Exchange.CLAIM_CHECK_REPOSITORY:
                return CLAIM_CHECK_REPOSITORY;
            case Exchange.CORRELATION_ID:
                return CORRELATION_ID;
            case Exchange.DEBUGGER_SELF_TIME:
                return DEBUGGER_SELF_TIME;
            case Exchange.DUPLICATE_MESSAGE:
                return DUPLICATE_MESSAGE;
            case Exchange.ERRORHANDLER_BRIDGE:
                return ERRORHANDLER_BRIDGE;
            case Exchange.ERRORHANDLER_CIRCUIT_DETECTED:
                return ERRORHANDLER_CIRCUIT_DETECTED;
            case Exchange.EVALUATE_EXPRESSION_RESULT:
                return EVALUATE_EXPRESSION_RESULT;
            case Exchange.EXCEPTION_CAUGHT:
                return EXCEPTION_CAUGHT;
            case Exchange.EXCEPTION_HANDLED:
                return EXCEPTION_HANDLED;
            case Exchange.FAILURE_ENDPOINT:
                return FAILURE_ENDPOINT;
            case Exchange.FAILURE_ROUTE_ID:
                return FAILURE_ROUTE_ID;
            case Exchange.FAILURE_NODE_ID:
                return FAILURE_NODE_ID;
            case Exchange.FAILURE_LOCATION:
                return FAILURE_LOCATION;
            case Exchange.FATAL_FALLBACK_ERROR_HANDLER:
                return FATAL_FALLBACK_ERROR_HANDLER;
            case Exchange.FILE_EXCHANGE_FILE:
                return FILE_EXCHANGE_FILE;
            case Exchange.GROUPED_EXCHANGE:
                return GROUPED_EXCHANGE;
            case Exchange.INTERCEPTED_ENDPOINT:
                return INTERCEPTED_ENDPOINT;
            case Exchange.INTERCEPTED_NODE_ID:
                return INTERCEPTED_NODE_ID;
            case Exchange.INTERCEPTED_ROUTE_ENDPOINT_URI:
                return INTERCEPTED_ROUTE_ENDPOINT_URI;
            case Exchange.INTERCEPTED_ROUTE_ID:
                return INTERCEPTED_ROUTE_ID;
            case Exchange.INTERCEPT_SEND_TO_ENDPOINT_WHEN_MATCHED:
                return INTERCEPT_SEND_TO_ENDPOINT_WHEN_MATCHED;
            case Exchange.LOOP_INDEX:
                return LOOP_INDEX;
            case Exchange.LOOP_SIZE:
                return LOOP_SIZE;
            case Exchange.MESSAGE_BODY_SIZE:
                return MESSAGE_BODY_SIZE;
            case Exchange.MESSAGE_HEADERS_SIZE:
                return MESSAGE_HEADERS_SIZE;
            case Exchange.MESSAGE_HISTORY:
                return MESSAGE_HISTORY;
            case Exchange.MULTICAST_COMPLETE:
                return MULTICAST_COMPLETE;
            case Exchange.MULTICAST_INDEX:
                return MULTICAST_INDEX;
            case Exchange.ON_COMPLETION:
                return ON_COMPLETION;
            case Exchange.ON_COMPLETION_ROUTE_IDS:
                return ON_COMPLETION_ROUTE_IDS;
            case Exchange.ON_COMPLETION_FIRED_IDS:
                return ON_COMPLETION_FIRED_IDS;
            case Exchange.ON_COMPLETION_CONFIG_REGISTERED_ROUTES:
                return ON_COMPLETION_CONFIG_REGISTERED_ROUTES;
            case Exchange.PARENT_UNIT_OF_WORK:
                return PARENT_UNIT_OF_WORK;
            case Exchange.RECEIVED_TIMESTAMP:
                return RECEIVED_TIMESTAMP;
            case Exchange.RECIPIENT_LIST_ENDPOINT:
                return RECIPIENT_LIST_ENDPOINT;
            case Exchange.SKIP_OVER:
                return SKIP_OVER;
            case Exchange.SLIP_ENDPOINT:
                return SLIP_ENDPOINT;
            case Exchange.SLIP_PRODUCER:
                return SLIP_PRODUCER;
            case Exchange.SPLIT_COMPLETE:
                return SPLIT_COMPLETE;
            case Exchange.SPLIT_INDEX:
                return SPLIT_INDEX;
            case Exchange.SPLIT_RESULT:
                return SPLIT_RESULT;
            case Exchange.SPLIT_SIZE:
                return SPLIT_SIZE;
            case Exchange.SPLIT_WATERMARK:
                return SPLIT_WATERMARK;
            case Exchange.STEP_ID:
                return STEP_ID;
            case Exchange.STREAM_CACHE_UNIT_OF_WORK:
                return STREAM_CACHE_UNIT_OF_WORK;
            case Exchange.TELEMETRY_SPAN_ID:
                return TELEMETRY_SPAN_ID;
            case Exchange.TELEMETRY_TRACE_ID:
                return TELEMETRY_TRACE_ID;
            case Exchange.TO_ENDPOINT:
                return TO_ENDPOINT;
            case Exchange.TRY_ROUTE_BLOCK:
                return TRY_ROUTE_BLOCK;
            case Exchange.UNIT_OF_WORK_EXHAUSTED:
                return UNIT_OF_WORK_EXHAUSTED;
            // Deprecated since 4.19.0
            case Exchange.OTEL_ACTIVE_SPAN:
                return OTEL_ACTIVE_SPAN;
            // Deprecated since 4.19.0
            case Exchange.OTEL_CLOSE_CLIENT_SCOPE:
                return OTEL_CLOSE_CLIENT_SCOPE;
            default:
                return null;
        }
    }
}
