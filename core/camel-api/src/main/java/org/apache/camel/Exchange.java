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

import java.util.Map;

import org.apache.camel.clock.Clock;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UnitOfWork;
import org.apache.camel.spi.annotations.ConstantProvider;
import org.jspecify.annotations.Nullable;

/**
 * An Exchange is the message container holding the information during the entire routing of a {@link Message} received
 * by a {@link Consumer}.
 * <p>
 * During processing down the {@link Processor} chain, the {@link Exchange} provides access to the current
 * {@link Message} via {@link #getMessage()}. The {@link Exchange} also holds meta-data during its entire lifetime
 * stored as properties accessible using the various {@link #getProperty(String)} methods. The
 * {@link #setProperty(String, Object)} is used to store a property. For example, you can use this to store security,
 * SLA related data or any other information deemed useful throughout processing. If an {@link Exchange} failed during
 * routing the {@link Exception} that caused the failure is stored and accessible via the {@link #getException()}
 * method.
 * <p>
 * An Exchange is created when a {@link Consumer} receives a request. A new {@link Message} is created, the request is
 * set as the body of the {@link Message} and depending on the {@link Consumer} other {@link Endpoint} and protocol
 * related information is added as headers on the {@link Message}. Then an Exchange is created and the newly created
 * {@link Message} is set on the Exchange. Therefore, an Exchange starts its life in a {@link Consumer}. The Exchange is
 * then sent down the {@link Route} for processing along a {@link Processor} chain. The {@link Processor} as the name
 * suggests is what processes the {@link Message} in the Exchange. Camel provides a large number of useful processors
 * out-of-the-box, and it also allows you to create your own.
 * <p>
 * To access or modify the current message, use the {@link #getMessage()} method. Camel uses {@link #getMessage()} to
 * obtain the current message during routing. If a {@link Processor} modifies the message, those changes are visible to
 * subsequent processors. The {@link ExchangePattern} determines whether a reply is expected (InOut) or not (InOnly).
 *
 * @see Message
 * @see ExchangePattern
 * @see ExchangeExtension
 * @see Processor
 */
@ConstantProvider("org.apache.camel.ExchangeConstantProvider")
@Metadata(label = "api",
          description = "The container that flows through a route: the current Message (the body and headers are on the "
                        + "message, not on the exchange), the exchange properties, the variables, the exception when a "
                        + "step failed, and the CamelContext. Camel 4 for code written against older Camel: getMessage() "
                        + "is the current message and getIn() its alias; getOut() is deprecated, set a reply on "
                        + "getMessage() instead; the exchange has no getHeader/setHeader, use "
                        + "exchange.getMessage().getHeader(name) and .setHeader(name, value); header names are plain "
                        + "strings such as \"CamelFileName\" (constants on Exchange or on the component's constants "
                        + "class).")
public interface Exchange extends VariableAware {

    String AUTHENTICATION = "CamelAuthentication";
    String AUTHENTICATION_FAILURE_POLICY_ID = "CamelAuthenticationFailurePolicyId";

    /**
     * Number of exchanges that was grouped together.
     */
    @Metadata(label = "aggregate", description = "Number of exchanges that was grouped together.", javaType = "int",
              important = true)
    String AGGREGATED_SIZE = "CamelAggregatedSize";
    /**
     * The time in millis this group will timeout
     */
    @Metadata(label = "aggregate", description = "The time in millis this group will timeout", javaType = "long")
    String AGGREGATED_TIMEOUT = "CamelAggregatedTimeout";
    /**
     * Enum that tell how this group was completed
     */
    @Metadata(label = "aggregate", description = "Enum that tell how this group was completed",
              enums = "consumer,force,interval,predicate,size,strategy,timeout", javaType = "String")
    String AGGREGATED_COMPLETED_BY = "CamelAggregatedCompletedBy";
    /**
     * The correlation key for this aggregation group
     */
    @Metadata(label = "aggregate", description = "The correlation key for this aggregation group", javaType = "String",
              important = true)
    String AGGREGATED_CORRELATION_KEY = "CamelAggregatedCorrelationKey";
    String AGGREGATED_COLLECTION_GUARD = "CamelAggregatedCollectionGuard";
    String AGGREGATION_STRATEGY = "CamelAggregationStrategy";
    /**
     * Input property. Set to true to force completing the current group. This allows to overrule any existing
     * completion predicates, sizes, timeouts etc, and complete the group.
     */
    @Metadata(label = "consumer,aggregate",
              description = "Input property. Set to true to force completing the current group. This allows to overrule any existing completion predicates, sizes, timeouts etc, and complete the group.",
              javaType = "boolean")
    String AGGREGATION_COMPLETE_CURRENT_GROUP = "CamelAggregationCompleteCurrentGroup";
    /**
     * Input property. Set to true to force completing all the groups (excluding this message). This allows to overrule
     * any existing completion predicates, sizes, timeouts etc, and complete the group. This message is considered a
     * signal message only, the message headers/contents will not be processed otherwise. Instead use
     * CamelAggregationCompleteAllGroupsInclusive if this message should be included in the aggregator.
     */
    @Metadata(label = "consumer,aggregate",
              description = "Input property. Set to true to force completing all the groups (excluding this message). This allows to overrule any existing completion predicates, sizes, timeouts etc, and complete the group."
                            + " This message is considered a signal message only, the message headers/contents will not be processed otherwise. Instead use CamelAggregationCompleteAllGroupsInclusive if this message should be included in the aggregator.",
              javaType = "boolean")
    String AGGREGATION_COMPLETE_ALL_GROUPS = "CamelAggregationCompleteAllGroups";
    /**
     * Input property. Set to true to force completing all the groups (including this message). This allows to overrule
     * any existing completion predicates, sizes, timeouts etc, and complete the group.
     */
    @Metadata(label = "consumer,aggregate",
              description = "Input property. Set to true to force completing all the groups (including this message). This allows to overrule any existing completion predicates, sizes, timeouts etc, and complete the group.",
              javaType = "boolean")
    String AGGREGATION_COMPLETE_ALL_GROUPS_INCLUSIVE = "CamelAggregationCompleteAllGroupsInclusive";
    String ASYNC_WAIT = "CamelAsyncWait";
    /**
     * The number of Multipart files uploaded with a single request
     */
    @Metadata(description = "The number of Multipart files uploaded with a single request")
    String ATTACHMENTS_SIZE = "CamelAttachmentsSize";

    String BATCH_INDEX = "CamelBatchIndex";
    String BATCH_SIZE = "CamelBatchSize";
    String BATCH_COMPLETE = "CamelBatchComplete";
    String BINDING = "CamelBinding";
    // do not prefix with Camel and use a lower-case starting letter as it's a shared key
    // used across other Apache products such as AMQ, SMX etc.
    String BREADCRUMB_ID = "breadcrumbId";
    /**
     * The exchange property that keeps the breadcrumb when breadcrumbs are enabled, as the {@link #BREADCRUMB_ID}
     * header is lost when the headers are removed or the message is replaced. The header takes precedence.
     *
     * @since 4.25
     */
    String BREADCRUMB_ID_PROPERTY = "CamelBreadcrumbId";

    String CHARSET_NAME = "CamelCharsetName";
    @Deprecated(since = "4.5.0")
    String CIRCUIT_BREAKER_STATE = "CamelCircuitBreakerState";
    String CLAIM_CHECK_REPOSITORY = "CamelClaimCheckRepository";
    String CONTENT_ENCODING = "Content-Encoding";
    String CONTENT_LENGTH = "Content-Length";
    @Metadata(important = true)
    String CONTENT_TYPE = "Content-Type";
    String COOKIE_HANDLER = "CamelCookieHandler";
    String CORRELATION_ID = "CamelCorrelationId";

    // The schema of the message payload
    String CONTENT_SCHEMA = "CamelContentSchema";
    // The schema type of the message payload (json schema, avro, etc)
    String CONTENT_SCHEMA_TYPE = "CamelContentSchemaType";

    String DATASET_INDEX = "CamelDataSetIndex";
    String DEFAULT_CHARSET_PROPERTY = "org.apache.camel.default.charset";
    String DEBUGGER_SELF_TIME = "CamelDebuggerSelfTime";
    String DESTINATION_OVERRIDE_URL = "CamelDestinationOverrideUrl";
    String DISABLE_HTTP_STREAM_CACHE = "CamelDisableHttpStreamCache";
    /**
     * Whether this exchange is a duplicate detected by the Idempotent Consumer EIP
     */
    @Metadata(label = "idempotentConsumer",
              description = "Whether this exchange is a duplicate detected by the Idempotent Consumer EIP",
              javaType = "boolean")
    String DUPLICATE_MESSAGE = "CamelDuplicateMessage";
    String DOCUMENT_BUILDER_FACTORY = "CamelDocumentBuilderFactory";

    /**
     * Stores the caught exception due to a processing error of the current Exchange
     */
    @Metadata(label = "doCatch,doFinally,errorHandler,onException",
              description = "Stores the caught exception due to a processing error of the current Exchange",
              javaType = "java.lang.Exception")
    String EXCEPTION_CAUGHT = "CamelExceptionCaught";
    String EXCEPTION_HANDLED = "CamelExceptionHandled";
    String EVALUATE_EXPRESSION_RESULT = "CamelEvaluateExpressionResult";
    String ERRORHANDLER_BRIDGE = "CamelErrorHandlerBridge";
    String ERRORHANDLER_CIRCUIT_DETECTED = "CamelErrorHandlerCircuitDetected";
    @Deprecated(since = "4.0.0")
    String FAILURE_HANDLED = "CamelFailureHandled";
    /**
     * Endpoint URI where the Exchange failed during processing
     */
    @Metadata(label = "doCatch,doFinally,errorHandler,onException",
              description = "Endpoint URI where the Exchange failed during processing",
              javaType = "String")
    String FAILURE_ENDPOINT = "CamelFailureEndpoint";
    /**
     * Route ID where the Exchange failed during processing
     */
    @Metadata(label = "doCatch,doFinally,errorHandler,onException",
              description = "Route ID where the Exchange failed during processing",
              javaType = "String")
    String FAILURE_ROUTE_ID = "CamelFailureRouteId";
    /**
     * Node ID where the Exchange failed during processing
     */
    @Metadata(label = "doCatch,doFinally,errorHandler,onException",
              description = "Node ID where the Exchange failed during processing",
              javaType = "String")
    String FAILURE_NODE_ID = "CamelFailureNodeId";
    /**
     * Source code location where the Exchange failed during processing
     */
    @Metadata(label = "doCatch,doFinally,errorHandler,onException",
              description = "Source code location where the Exchange failed during processing",
              javaType = "String")
    String FAILURE_LOCATION = "CamelFailureLocation";
    String FATAL_FALLBACK_ERROR_HANDLER = "CamelFatalFallbackErrorHandler";
    String FILE_CONTENT_TYPE = "CamelFileContentType";
    String FILE_LOCAL_WORK_PATH = "CamelFileLocalWorkPath";
    @Metadata(important = true)
    String FILE_NAME = "CamelFileName";
    String FILE_NAME_ONLY = "CamelFileNameOnly";
    String FILE_NAME_PRODUCED = "CamelFileNameProduced";
    String FILE_NAME_CONSUMED = "CamelFileNameConsumed";
    String FILE_PATH = "CamelFilePath";
    String FILE_PARENT = "CamelFileParent";
    String FILE_LAST_MODIFIED = "CamelFileLastModified";
    String FILE_LENGTH = "CamelFileLength";
    String FILE_LOCK_FILE_ACQUIRED = "CamelFileLockFileAcquired";
    String FILE_LOCK_FILE_NAME = "CamelFileLockFileName";
    String FILE_LOCK_IDEMPOTENT_ACQUIRED = "CamelFileLockIdempotentAcquired";
    String FILE_LOCK_EXCLUSIVE_LOCK = "CamelFileLockExclusiveLock";
    String FILE_LOCK_RANDOM_ACCESS_FILE = "CamelFileLockRandomAccessFile";
    String FILE_LOCK_CHANNEL_FILE = "CamelFileLockChannelFile";
    String FILE_EXCHANGE_FILE = "CamelFileExchangeFile";
    String FILE_IDEMPOTENT_KEY = "CamelFileIdempotentKey";
    String FILTER_NON_XML_CHARS = "CamelFilterNonXmlChars";

    String GROUPED_EXCHANGE = "CamelGroupedExchange";

    String HTTP_SCHEME = "CamelHttpScheme";
    String HTTP_HOST = "CamelHttpHost";
    String HTTP_PORT = "CamelHttpPort";
    String HTTP_BASE_URI = "CamelHttpBaseUri";
    String HTTP_CHARACTER_ENCODING = "CamelHttpCharacterEncoding";
    String HTTP_METHOD = "CamelHttpMethod";
    String HTTP_PATH = "CamelHttpPath";
    String HTTP_PROTOCOL_VERSION = "CamelHttpProtocolVersion";
    String HTTP_QUERY = "CamelHttpQuery";
    String HTTP_RAW_QUERY = "CamelHttpRawQuery";
    @Metadata(important = true)
    String HTTP_RESPONSE_CODE = "CamelHttpResponseCode";
    String HTTP_RESPONSE_TEXT = "CamelHttpResponseText";
    String HTTP_URI = "CamelHttpUri";
    String HTTP_URL = "CamelHttpUrl";
    String HTTP_CHUNKED = "CamelHttpChunked";
    @Deprecated(since = "4.7.0")
    String HTTP_SERVLET_REQUEST = "CamelHttpServletRequest";
    @Deprecated(since = "4.7.0")
    String HTTP_SERVLET_RESPONSE = "CamelHttpServletResponse";

    /**
     * The endpoint URI that was intercepted
     */
    @Metadata(label = "interceptFrom,interceptSendToEndpoint", description = "The endpoint URI that was intercepted",
              javaType = "String")
    String INTERCEPTED_ENDPOINT = "CamelInterceptedEndpoint";
    /**
     * The intercepted route's node ID
     */
    @Metadata(label = "intercept,interceptFrom,interceptSendToEndpoint", description = "The intercepted route's node ID",
              javaType = "String")
    String INTERCEPTED_NODE_ID = "CamelInterceptedNodeId";
    /**
     * The route's endpoint URI that was intercepted
     */
    @Metadata(label = "intercept,interceptFrom,interceptSendToEndpoint",
              description = "The route's endpoint URI that was intercepted",
              javaType = "String")
    String INTERCEPTED_ROUTE_ENDPOINT_URI = "CamelInterceptedParentEndpointUri";
    /**
     * The intercepted route's ID
     */
    @Metadata(label = "intercept,interceptFrom,interceptSendToEndpoint", description = "The intercepted route's ID",
              javaType = "String")
    String INTERCEPTED_ROUTE_ID = "CamelInterceptedRouteId";
    String INTERCEPT_SEND_TO_ENDPOINT_WHEN_MATCHED = "CamelInterceptSendToEndpointWhenMatched";

    String JPA_ENTITY_MANAGER = "CamelEntityManager";

    String LANGUAGE_SCRIPT = "CamelLanguageScript";
    String LOG_DEBUG_BODY_MAX_CHARS = "CamelLogDebugBodyMaxChars";
    String LOG_DEBUG_BODY_STREAMS = "CamelLogDebugStreams";
    String LOG_EIP_NAME = "CamelLogEipName";
    String LOG_EIP_LANGUAGE = "CamelLogEipLanguage";
    /**
     * Index of the current iteration (0 based).
     */
    @Metadata(label = "loop", description = "Index of the current iteration (0 based).", javaType = "int")
    String LOOP_INDEX = "CamelLoopIndex";
    /**
     * Total number of loops. This is not available if running the loop in while loop mode.
     */
    @Metadata(label = "loop",
              description = "Total number of loops. This is not available if running the loop in while loop mode.",
              javaType = "int")
    String LOOP_SIZE = "CamelLoopSize";

    String MAXIMUM_CACHE_POOL_SIZE = "CamelMaximumCachePoolSize";
    String MAXIMUM_ENDPOINT_CACHE_SIZE = "CamelMaximumEndpointCacheSize";
    String MAXIMUM_SIMPLE_CACHE_SIZE = "CamelMaximumSimpleCacheSize";
    String MAXIMUM_TRANSFORMER_CACHE_SIZE = "CamelMaximumTransformerCacheSize";
    String MAXIMUM_VALIDATOR_CACHE_SIZE = "CamelMaximumValidatorCacheSize";
    String MESSAGE_HISTORY = "CamelMessageHistory";
    String MESSAGE_HISTORY_HEADER_FORMAT = "CamelMessageHistoryHeaderFormat";
    String MESSAGE_HISTORY_OUTPUT_FORMAT = "CamelMessageHistoryOutputFormat";
    String MESSAGE_TIMESTAMP = "CamelMessageTimestamp";
    String MESSAGE_BODY_SIZE = "CamelMessageBodySize";
    String MESSAGE_HEADERS_SIZE = "CamelMessageHeadersSize";
    /**
     * An index counter that increases for each Exchange being multicasted. The counter starts from 0.
     */
    @Metadata(label = "multicast",
              description = "An index counter that increases for each Exchange being multicasted. The counter starts from 0.",
              javaType = "int")
    String MULTICAST_INDEX = "CamelMulticastIndex";
    /**
     * Whether this Exchange is the last.
     */
    @Metadata(label = "multicast", description = "Whether this Exchange is the last.", javaType = "boolean")
    String MULTICAST_COMPLETE = "CamelMulticastComplete";

    /**
     * Flag to mark that this exchange is currently being executed as onCompletion
     */
    @Metadata(label = "onCompletion",
              description = "Flag to mark that this exchange is currently being executed as onCompletion", javaType = "boolean")
    String ON_COMPLETION = "CamelOnCompletion";
    String ON_COMPLETION_ROUTE_IDS = "CamelOnCompletionRouteIds";
    /**
     * Exchange property key for tracking which OnCompletionProcessor instances (by processor id) have already fired
     * their onCompletion handler for this exchange. Used to ensure a named route configuration's onCompletion fires at
     * most once per exchange, even when multiple opted-in routes are traversed in the same exchange.
     */
    String ON_COMPLETION_FIRED_IDS = "CamelOnCompletionFiredIds";
    /**
     * Exchange property key for tracking which routes have registered a synchronization for each named route
     * configuration ID. Used to defer BeforeConsumer firing from an inner route when the consumer route also opted in.
     */
    String ON_COMPLETION_CONFIG_REGISTERED_ROUTES = "CamelOnCompletionConfigRegisteredRoutes";
    String OFFSET = "CamelOffset";
    String OVERRULE_FILE_NAME = "CamelOverruleFileName";

    @Deprecated(since = "4.14.0")
    String PARENT_UNIT_OF_WORK = "CamelParentUnitOfWork";
    String STREAM_CACHE_UNIT_OF_WORK = "CamelStreamCacheUnitOfWork";

    /**
     * The endpoint uri of this recipient list
     */
    @Metadata(label = "recipientList", description = "The endpoint uri of this recipient list", javaType = "String")
    String RECIPIENT_LIST_ENDPOINT = "CamelRecipientListEndpoint";
    String RECEIVED_TIMESTAMP = "CamelReceivedTimestamp";
    String REDELIVERED = "CamelRedelivered";
    String REDELIVERY_COUNTER = "CamelRedeliveryCounter";
    String REDELIVERY_MAX_COUNTER = "CamelRedeliveryMaxCounter";
    String REDELIVERY_DELAY = "CamelRedeliveryDelay";
    String REST_HTTP_URI = "CamelRestHttpUri";
    String REST_HTTP_QUERY = "CamelRestHttpQuery";
    String REST_OPENAPI = "CamelRestOpenAPI";

    // Long running action (saga): using "Long-Running-Action" as header value allows sagas
    // to be propagated to any remote system supporting the LRA framework
    String SAGA_LONG_RUNNING_ACTION = "Long-Running-Action";
    String SCHEDULER_POLLED_MESSAGES = "CamelSchedulerPolledMessages";
    String SKIP_GZIP_ENCODING = "CamelSkipGzipEncoding";
    String SKIP_OVER = "CamelSkipOver";
    String SKIP_WWW_FORM_URLENCODED = "CamelSkipWwwFormUrlEncoding";
    /**
     * The uri of the endpoint the Routing Slip or Dynamic Router sent the message to last. It is not set before the
     * first endpoint: a Dynamic Router expression that sends to its endpoints once can return them when this property
     * is null, and null to stop otherwise.
     */
    @Metadata(label = "routingSlip,dynamicRouter",
              description = "The uri of the endpoint the Routing Slip or Dynamic Router sent the message to last. It is"
                            + " not set before the first endpoint: a Dynamic Router expression that sends to its"
                            + " endpoints once can return them when this property is null, and null to stop otherwise.",
              javaType = "String")
    String SLIP_ENDPOINT = "CamelSlipEndpoint";
    String SLIP_PRODUCER = "CamelSlipProducer";
    /**
     * A split counter that increases for each Exchange being split. The counter starts from 0.
     */
    @Metadata(label = "split",
              description = "A split counter that increases for each Exchange being split. The counter starts from 0.",
              javaType = "int",
              important = true)
    String SPLIT_INDEX = "CamelSplitIndex";
    /**
     * Whether this Exchange is the last.
     */
    @Metadata(label = "split", description = "Whether this Exchange is the last.", javaType = "boolean")
    String SPLIT_COMPLETE = "CamelSplitComplete";
    /**
     * The total number of Exchanges that was split. This property is not applied for stream based splitting, except for
     * the very last message because then Camel knows the total size.
     */
    @Metadata(label = "split",
              description = "The total number of Exchanges that was split. This property is not applied for stream based splitting, except for the very last message because then Camel knows the total size.",
              javaType = "int",
              important = true)
    String SPLIT_SIZE = "CamelSplitSize";
    /**
     * The result of a Splitter EIP operation with error thresholds, providing structured failure details.
     *
     * @since 4.22
     */
    @Metadata(label = "split",
              description = "The result of a Splitter EIP operation with error thresholds, providing structured failure details.",
              javaType = "org.apache.camel.SplitResult")
    String SPLIT_RESULT = "CamelSplitResult";
    /**
     * The current watermark value from the watermark store, set before split processing begins.
     *
     * @since 4.22
     */
    @Metadata(label = "split",
              description = "The current watermark value from the watermark store, set before split processing begins.",
              javaType = "String")
    String SPLIT_WATERMARK = "CamelSplitWatermark";
    /**
     * The id of the Step EIP
     */
    @Metadata(label = "step", description = "The id of the Step EIP", javaType = "String")
    String STEP_ID = "CamelStepId";

    /**
     * The exchange property that keeps the trace id of the telemetry span that is current on the exchange, when the
     * tracer is configured to include the trace headers. The {@code CAMEL_TRACE_ID} header is lost when the headers are
     * removed or the message is replaced; this property follows the current span instead, and is removed when no span
     * is current.
     *
     * @since 4.25
     */
    String TELEMETRY_TRACE_ID = "CamelTelemetryTraceId";
    /**
     * The exchange property that keeps the span id of the telemetry span that is current on the exchange, when the
     * tracer is configured to include the trace headers. It is set together with {@link #TELEMETRY_TRACE_ID}.
     *
     * @since 4.25
     */
    String TELEMETRY_SPAN_ID = "CamelTelemetrySpanId";

    @Metadata(important = true)
    String TIMER_COUNTER = "CamelTimerCounter";
    String TIMER_FIRED_TIME = "CamelTimerFiredTime";
    String TIMER_NAME = "CamelTimerName";
    String TIMER_PERIOD = "CamelTimerPeriod";
    String TIMER_TIME = "CamelTimerTime";

    /**
     * Endpoint URI where this Exchange is being sent to
     */
    @Metadata(label = "enrich,multicast,pollEnrich,recipientList,routingSlip,toD,to,wireTap",
              description = "Endpoint URI where this Exchange is being sent to", javaType = "String")
    String TO_ENDPOINT = "CamelToEndpoint";
    @Deprecated(since = "4.0.0")
    String TRACE_EVENT = "CamelTraceEvent";
    @Deprecated(since = "4.0.0")
    String TRACE_EVENT_NODE_ID = "CamelTraceEventNodeId";
    @Deprecated(since = "4.0.0")
    String TRACE_EVENT_TIMESTAMP = "CamelTraceEventTimestamp";
    @Deprecated(since = "4.0.0")
    String TRACE_EVENT_EXCHANGE = "CamelTraceEventExchange";
    String TRANSACTION_CONTEXT_DATA = "CamelTransactionContextData";
    String TRY_ROUTE_BLOCK = "TryRouteBlock";
    String TRANSFER_ENCODING = "Transfer-Encoding";

    String UNIT_OF_WORK_EXHAUSTED = "CamelUnitOfWorkExhausted";

    String XSLT_FILE_NAME = "CamelXsltFileName";
    String XSLT_ERROR = "CamelXsltError";
    String XSLT_FATAL_ERROR = "CamelXsltFatalError";
    String XSLT_WARNING = "CamelXsltWarning";

    // special for camel-tracing/open-telemetry
    @Deprecated(since = "4.19.0")
    String OTEL_ACTIVE_SPAN = "OpenTracing.activeSpan";
    @Deprecated(since = "4.19.0")
    String OTEL_CLOSE_CLIENT_SCOPE = "OpenTracing.closeClientScope";

    /**
     * Returns the {@link ExchangePattern} (MEP) of this exchange.
     *
     * @return the message exchange pattern of this exchange
     */
    @Metadata(label = "api",
              description = "InOnly or InOut: whether the caller waits for a reply (the body of getMessage() at the end of "
                            + "the route).")
    ExchangePattern getPattern();

    /**
     * Allows the {@link ExchangePattern} (MEP) of this exchange to be customized.
     *
     * This typically won't be required as an exchange can be created with a specific MEP by calling
     * {@link Endpoint#createExchange(ExchangePattern)} but it is here just in case it is needed.
     *
     * @param pattern the pattern
     */
    void setPattern(ExchangePattern pattern);

    /**
     * Returns a property associated with this exchange by the key
     *
     * @param  key the exchange key
     * @return     the value of the given property or <code>null</code> if there is no property for the given key
     * @since      3.9
     */
    @Nullable
    Object getProperty(ExchangePropertyKey key);

    /**
     * Returns a property associated with this exchange by the key and specifying the type required
     *
     * @param  key  the exchange key
     * @param  type the type of the property
     * @return      the value of the given property or <code>null</code> if there is no property for the given name or
     *              <code>null</code> if it cannot be converted to the given type
     *
     * @since       3.9
     */
    <T> @Nullable T getProperty(ExchangePropertyKey key, Class<T> type);

    /**
     * Returns a property associated with this exchange by name and specifying the type required
     *
     * @param  key          the exchange key
     * @param  defaultValue the default value to return if property was absent
     * @param  type         the type of the property
     * @return              the value of the given property or <code>defaultValue</code> if there is no property for the
     *                      given name or <code>null</code> if it cannot be converted to the given type
     *
     * @since               3.9
     */
    <T> @Nullable T getProperty(ExchangePropertyKey key, Object defaultValue, Class<T> type);

    /**
     * Sets a property on the exchange
     *
     * @param key   the exchange key
     * @param value to associate with the name
     * @since       3.9
     */
    void setProperty(ExchangePropertyKey key, @Nullable Object value);

    /**
     * Removes the given property on the exchange
     *
     * @param  key the exchange key
     * @return     the old value of the property
     * @since      3.9
     */
    @Nullable
    Object removeProperty(ExchangePropertyKey key);

    /**
     * Returns a property associated with this exchange by name
     *
     * @param  name the name of the property
     * @return      the value of the given property or <code>null</code> if there is no property for the given name
     */
    @Nullable
    @Metadata(label = "api",
              description = "An exchange property: data Camel and the route keep for the whole routing next to the message "
                            + "(not sent to endpoints), e.g. Exchange.EXCEPTION_CAUGHT in an onException block, "
                            + "Exchange.AGGREGATED_SIZE after aggregate.",
              examples = {
                      "exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class)",
                      "exchange.getProperty(\"orderId\", String.class)" })
    Object getProperty(String name);

    /**
     * Returns a property associated with this exchange by name and specifying the type required
     *
     * @param  name the name of the property
     * @param  type the type of the property
     * @return      the value of the given property or <code>null</code> if there is no property for the given name or
     *              <code>null</code> if it cannot be converted to the given type
     */
    <T> @Nullable T getProperty(String name, Class<T> type);

    /**
     * Returns a property associated with this exchange by name and specifying the type required
     *
     * @param  name         the name of the property
     * @param  defaultValue the default value to return if property was absent
     * @param  type         the type of the property
     * @return              the value of the given property or <code>defaultValue</code> if there is no property for the
     *                      given name or <code>null</code> if it cannot be converted to the given type
     */
    <T> @Nullable T getProperty(String name, Object defaultValue, Class<T> type);

    /**
     * Sets a property on the exchange
     *
     * @param name  of the property
     * @param value to associate with the name
     */
    @Metadata(label = "api",
              description = "Sets an exchange property for the rest of the routing; removeProperty(name) removes it.",
              examples = { "exchange.setProperty(\"orderId\", id)" })
    void setProperty(String name, @Nullable Object value);

    /**
     * Removes the given property on the exchange
     *
     * @param  name of the property
     * @return      the old value of the property
     */
    @Nullable
    Object removeProperty(String name);

    /**
     * Remove all the properties associated with the exchange matching a specific pattern
     *
     * @param  pattern pattern of names
     * @return         boolean whether any properties matched
     */
    boolean removeProperties(String pattern);

    /**
     * Removes the properties from this exchange that match the given <code>pattern</code>, except for the ones matching
     * one or more <code>excludePatterns</code>
     *
     * @param  pattern         pattern of names that should be removed
     * @param  excludePatterns one or more pattern of properties names that should be excluded (= preserved)
     * @return                 boolean whether any properties matched
     */
    boolean removeProperties(String pattern, String... excludePatterns);

    /**
     * Returns the custom properties associated with the exchange.
     * <p/>
     * The internal properties, the ones that {@link ExchangePropertyKey} lists (such as {@link #SPLIT_INDEX},
     * {@link #SPLIT_SIZE} and {@link #SPLIT_COMPLETE}), are not in this map, also when they were set by name. Read them
     * with {@link #getProperty(ExchangePropertyKey)} or {@link #getProperty(String)}, or use
     * {@link #getAllProperties()} for a map with both the internal and the custom properties.
     *
     * @return the custom properties in a Map
     * @see    #getAllProperties()
     */
    Map<String, Object> getProperties();

    /**
     * Returns all (both internal and custom) properties associated with the exchange
     *
     * @return all (both internal and custom) properties in a Map
     * @see    #getProperties()
     */
    Map<String, Object> getAllProperties();

    /**
     * Returns whether any properties have been set
     *
     * @return <code>true</code> if any property has been set
     */
    boolean hasProperties();

    /**
     * Returns a variable by name
     *
     * @param  name the variable name. Can be prefixed with repo-id:name to lookup the variable from a specific
     *              repository. If no repo-id is provided, then variables will be from the current exchange.
     * @return      the value of the given variable or <code>null</code> if there is no variable for the given name
     * @since       4.4
     */
    @Nullable
    @Metadata(label = "api",
              description = "A variable of this exchange (setVariable or the setVariable EIP); global:name reads a global "
                            + "variable, route:routeId:name a route's.",
              examples = { "exchange.getVariable(\"total\", Integer.class)" })
    Object getVariable(String name);

    /**
     * Returns a variable by name and specifying the type required
     *
     * @param  name the variable name. Can be prefixed with repo-id:name to lookup the variable from a specific
     *              repository. If no repo-id is provided, then variables will be from the current exchange.
     * @param  type the type of the variable
     * @return      the value of the given variable or <code>null</code> if there is no variable for the given name or
     *              <code>null</code> if it cannot be converted to the given type
     *
     * @since       4.4
     */
    <T> @Nullable T getVariable(String name, Class<T> type);

    /**
     * Returns a variable by name and specifying the type required
     *
     * @param  name         the variable name. Can be prefixed with repo-id:name to look up the variable from a specific
     *                      repository. If no repo-id is provided, then variables will be from the current exchange.
     * @param  defaultValue the default value to return if variable was absent
     * @param  type         the type of the variable
     * @return              the value of the given variable or <code>defaultValue</code> if there is no variable for the
     *                      given name or <code>null</code> if it cannot be converted to the given type
     *
     * @since               4.4
     */
    <T> @Nullable T getVariable(String name, Object defaultValue, Class<T> type);

    /**
     * Sets a variable on the exchange
     *
     * @param name  the variable name. Can be prefixed with repo-id:name to store the variable in a specific repository.
     *              If no repo-id is provided, then variables will be stored in the current exchange.
     * @param value the value of the variable
     * @since       4.4
     */
    @Metadata(label = "api",
              description = "Sets a variable on this exchange; global:name sets a global variable shared by all exchanges.",
              examples = { "exchange.setVariable(\"total\", sum)" })
    void setVariable(String name, @Nullable Object value);

    /**
     * Removes the given variable.
     *
     * If the name is <code>*</code> then all variables from the current exchange are removed, and null is returned.
     *
     * @param  name the variable name. Can be prefixed with repo-id:name to remove the variable in a specific
     *              repository. If no repo-id is provided, then the variable from the current exchange will be removed
     * @return      the old value of the variable, or <code>null</code> if there was no variable for the given name
     * @since       4.4
     */
    @Nullable
    Object removeVariable(String name);

    /**
     * Returns the variables from the current exchange
     *
     * @return the variables from the current exchange in a Map.
     * @since  4.4
     */
    Map<String, Object> getVariables();

    /**
     * Returns whether any variables have been set on the current exchange
     *
     * @return <code>true</code> if any variables have been set on the current exchange
     * @since  4.4
     */
    boolean hasVariables();

    /**
     * Returns the inbound request message
     *
     * @return the message
     */
    @Metadata(label = "api",
              description = "The message of the exchange: the same as getMessage(), unless the deprecated setOut() or getOut() was"
                            + " used, then getMessage() returns the out message and getIn() the in message.")
    Message getIn();

    /**
     * Returns the current message
     *
     * @return the current message
     * @since  3.0
     */
    @Metadata(label = "api",
              important = true,
              description = "The current message: its body and headers are what a step reads and writes; the result of a "
                            + "step goes here. getIn() is the same message (unless the deprecated setOut() was used).",
              examples = {
                      "exchange.getMessage().getBody(String.class)",
                      "exchange.getMessage().setHeader(\"CamelFileName\", \"out.txt\")" })
    Message getMessage();

    /**
     * Returns the current message itself as the given type, such as the Message class of a component. It does not
     * convert the body: use getMessage().getBody(type) for the body.
     *
     * @param  type the given type
     * @return      the message as the given type or <code>null</code> if not possible to convert to given type, such as
     *              getMessage(String.class)
     * @since       3.0
     */
    <T> @Nullable T getMessage(Class<T> type);

    /**
     * Replace the current message instance.
     *
     * @param message the new message
     * @since         3.0
     */
    void setMessage(Message message);

    /**
     * Returns the inbound request message itself as the given type, such as the Message class of a component. It does
     * not convert the body: use getIn().getBody(type) for the body.
     *
     * @param  type the given type
     * @return      the message as the given type or <code>null</code> if not possible to convert to given type, such as
     *              getIn(String.class)
     */
    <T> @Nullable T getIn(Class<T> type);

    /**
     * Sets the inbound message instance
     *
     * @param in the inbound message
     */
    void setIn(Message in);

    /**
     * Returns the outbound message, lazily creating one if one has not already been associated with this exchange.
     * <p>
     * <br>
     * <b>Important:</b> If you want to change the current message, then use {@link #getIn()} instead as it will ensure
     * headers etc. are kept and propagated when routing continues. Bottom line end users should rarely use this method.
     * <p>
     * <br>
     * If you want to test whether an OUT message has been set or not, use the {@link #hasOut()} method.
     *
     * @return     the response
     * @see        #getIn()
     * @deprecated use {@link #getMessage()}
     */
    @Deprecated(since = "3.0.0")
    Message getOut();

    /**
     * Returns the outbound request message as the given type
     * <p>
     * <br>
     * <b>Important:</b> If you want to change the current message, then use {@link #getIn()} instead as it will ensure
     * headers etc. are kept and propagated when routing continues. Bottom line end users should rarely use this method.
     * <p>
     * <br>
     * If you want to test whether an OUT message has been set or not, use the {@link #hasOut()} method.
     *
     * @param      type the given type
     * @return          the message as the given type or <code>null</code> if not possible to convert to given type
     * @see             #getIn(Class)
     * @deprecated      use {@link #getMessage(Class)}
     */
    @Deprecated(since = "3.0.0")
    <T> @Nullable T getOut(Class<T> type);

    /**
     * Returns whether an OUT message has been set or not.
     *
     * @return     <code>true</code> if an OUT message exists, <code>false</code> otherwise.
     * @deprecated use {@link #getMessage()}
     */
    @Deprecated(since = "3.0.0")
    boolean hasOut();

    /**
     * Sets the outbound message
     *
     * @param      out the outbound message
     * @deprecated     use {@link #setMessage(Message)}
     */
    @Deprecated(since = "3.0.0")
    void setOut(Message out);

    /**
     * Returns the exception associated with this exchange
     *
     * @return the exception (or null if no faults)
     */
    @Nullable
    @Metadata(label = "api",
              description = "The exception that failed the exchange, null when none. Inside onException the exception was "
                            + "moved to the property Exchange.EXCEPTION_CAUGHT and getException() is null.",
              examples = { "exchange.getException(IOException.class)" })
    Exception getException();

    /**
     * Returns the exception associated with this exchange.
     * <p>
     * Is used to get the caused exception that typically has been wrapped in some sort of Camel wrapper exception
     * <p>
     * The strategy is to look in the exception hierarchy to find the first given cause that matches the type. Will
     * start from the bottom (the real cause) and walk upwards.
     *
     * @param  type the exception type
     * @return      the exception (or <code>null</code> if no caused exception matched)
     */
    <T> @Nullable T getException(Class<T> type);

    /**
     * Sets the exception associated with this exchange
     * <p>
     * Camel will wrap {@link Throwable} into {@link Exception} type to accommodate for the {@link #getException()}
     * method returning a plain {@link Exception} type.
     *
     * @param t the caused exception
     */
    @Metadata(label = "api",
              description = "Fails the exchange with the exception so the error handler takes over; setException(null) "
                            + "clears it. A Processor can also just throw.")
    void setException(@Nullable Throwable t);

    /**
     * Returns true if this exchange failed due to an exception
     *
     * @return true if this exchange failed due to an exception
     * @see    Exchange#getException()
     */
    @Metadata(label = "api", description = "Whether an exception is set on the exchange.")
    boolean isFailed();

    /**
     * Returns true if this exchange is transacted
     */
    boolean isTransacted();

    /**
     * Returns true if this exchange is marked to stop and not continue routing.
     */
    boolean isRouteStop();

    /**
     * Sets whether this exchange is marked to stop and not continue routing.
     *
     * @param routeStop <code>true</code> to stop routing
     */
    void setRouteStop(boolean routeStop);

    /**
     * Returns true if this exchange is an external initiated redelivered message (such as a JMS broker).
     * <p>
     * <b>Important: </b> It is not always possible to determine if the message is a redelivery or not, and therefore
     * <code>false</code> is returned. Such an example would be a JDBC message. However JMS brokers provide details if a
     * message is redelivered.
     *
     * @return <code>true</code> if redelivered, <code>false</code> if not or not able to determine
     */
    boolean isExternalRedelivered();

    /**
     * Returns true if this exchange is marked for rollback
     */
    boolean isRollbackOnly();

    /**
     * Sets whether to mark this exchange for rollback
     */
    void setRollbackOnly(boolean rollbackOnly);

    /**
     * Returns true if this exchange is marked for rollback (only last transaction section)
     */
    boolean isRollbackOnlyLast();

    /**
     * Sets whether to mark this exchange for rollback (only last transaction section)
     */
    void setRollbackOnlyLast(boolean rollbackOnlyLast);

    /**
     * Returns the container so that a processor can resolve endpoints from URIs
     *
     * @return the container which owns this exchange
     */
    @Metadata(label = "api",
              description = "The CamelContext: the registry, the type converter, the routes and the templates.",
              examples = { "exchange.getContext().getRegistry().lookupByName(\"myBean\")" })
    CamelContext getContext();

    /**
     * Creates a copy of the current message exchange so that it can be forwarded to another destination
     */
    Exchange copy();

    /**
     * Returns the endpoint which originated this message exchange if a consumer on an endpoint created the message
     * exchange, otherwise this property will be <code>null</code>.
     *
     * Note: In case this message exchange has been cloned through another parent message exchange (which itself has
     * been created through the consumer of its own endpoint), then if desired one could still retrieve the consumer
     * endpoint of such a parent message exchange as the following:
     *
     * <pre>
     * getContext().getRoute(getFromRouteId()).getEndpoint()
     * </pre>
     */
    @Nullable
    Endpoint getFromEndpoint();

    /**
     * Returns the route id which originated this message exchange if a route consumer on an endpoint created the
     * message exchange, otherwise this property will be <code>null</code>.
     *
     * Note: In case this message exchange has been cloned through another parent message exchange then this method
     * would return the <code>fromRouteId</code> property of that exchange.
     */
    @Nullable
    @Metadata(label = "api", description = "The id of the route that created the exchange.")
    String getFromRouteId();

    /**
     * Returns the route group of the route that originated this message exchange, or <code>null</code> if the route has
     * no group or if this exchange was not created by a route consumer.
     */
    @Nullable
    String getFromRouteGroup();

    /**
     * Returns the unit of work that this exchange belongs to; which may map to zero, one or more physical transactions
     */
    @Nullable
    UnitOfWork getUnitOfWork();

    /**
     * Returns the exchange id (unique)
     */
    String getExchangeId();

    /**
     * Set the exchange id
     */
    void setExchangeId(String id);

    /**
     * Gets the timestamp in millis when this exchange was created.
     *
     * @see Clock#getCreated()
     */
    @Deprecated(since = "4.4.0")
    long getCreated();

    /**
     * Gets the {@link ExchangeExtension} that contains the extension points for internal exchange APIs. These APIs are
     * intended for internal usage within Camel and end-users should avoid using them.
     *
     * @return the {@link ExchangeExtension} point for this exchange.
     * @since  4.0
     */
    ExchangeExtension getExchangeExtension();

    /**
     * Gets {@link Clock} that holds time information about the exchange
     *
     * @since 4.4
     */
    Clock getClock();

}
