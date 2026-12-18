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
package org.apache.camel.component.a2a;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.OAuthTokenValidationResult;

/**
 * Constants for the A2A component.
 */
public final class A2AConstants {

    /**
     * The operation that the producer performs, in place of the operation option: the enum name, such as TASK_GET, or
     * the A2A method name, such as GetTask. For an unknown value, the producer logs a warning and uses the operation
     * option.
     */
    @Metadata(label = "producer",
              description = "The operation that the producer performs, in place of the operation option: the enum"
                            + " name, such as TASK_GET, or the A2A method name, such as GetTask. For an unknown value,"
                            + " the producer logs a warning and uses the operation option.",
              javaType = "String")
    public static final String OPERATION = "CamelA2AOperation";
    /**
     * The A2A method of the request that the consumer passes to the route: SendMessage or SendStreamingMessage, as the
     * consumer answers the other methods itself. Also set as an exchange property of the same name.
     */
    @Metadata(label = "consumer",
              description = "The A2A method of the request that the consumer passes to the route: SendMessage or"
                            + " SendStreamingMessage, as the consumer answers the other methods itself. Also set as an"
                            + " exchange property of the same name.",
              javaType = "String")
    public static final String REQUEST_OPERATION = "CamelA2ARequestOperation";
    /**
     * The id of the task that the consumer created or continues for the request. The reply of the consumer uses the
     * exchange property of the same name, not this header.
     */
    @Metadata(label = "consumer",
              description = "The id of the task that the consumer created or continues for the request. The reply of"
                            + " the consumer uses the exchange property of the same name, not this header.",
              javaType = "String")
    public static final String REQUEST_TASK_ID = "CamelA2ARequestTaskId";
    /**
     * The context id of the request: the contextId of the message, else that of the task that it continues, else a new
     * id. The reply of the consumer uses the exchange property of the same name, not this header.
     */
    @Metadata(label = "consumer",
              description = "The context id of the request: the contextId of the message, else that of the task that"
                            + " it continues, else a new id. The reply of the consumer uses the exchange property of"
                            + " the same name, not this header.",
              javaType = "String")
    public static final String REQUEST_CONTEXT_ID = "CamelA2ARequestContextId";
    /**
     * The state to store when the route returns a task for SendMessage or SendStreamingMessage. The stream ends with
     * this status, even for TASK_STATE_INPUT_REQUIRED. Defaults to TASK_STATE_COMPLETED. An unknown value gives
     * TASK_STATE_UNSPECIFIED.
     */
    @Metadata(label = "consumer",
              description = "The state to store when the route returns a task for SendMessage or SendStreamingMessage."
                            + " The stream ends with this status, even for TASK_STATE_INPUT_REQUIRED."
                            + " Defaults to TASK_STATE_COMPLETED. An unknown value gives TASK_STATE_UNSPECIFIED.",
              javaType = "String")
    public static final String REPLY_TASK_STATE = "CamelA2AReplyTaskState";
    /**
     * The kind of route reply: task (default) or message. A message reply completes the tracked task. A blocking
     * SendMessage returns the message directly and keeps no task for a new request.
     */
    @Metadata(label = "consumer",
              description = "The kind of route reply: task (default) or message. A message reply completes the tracked"
                            + " task. A blocking SendMessage returns the message directly and keeps no task for a new request.",
              javaType = "String")
    public static final String REPLY_TYPE = "CamelA2AReplyType";
    // Exchange property only; @Metadata would incorrectly advertise it as a message header.
    public static final String REQUEST_MESSAGE = "CamelA2ARequestMessage";
    /**
     * The id of the task for the producer operations TASK_GET, TASK_CANCEL, TASK_SUBSCRIBE and the PUSH_CONFIG
     * operations. The producer sets it to the id of the task of the response of MESSAGE_SEND, TASK_GET and TASK_CANCEL.
     * MESSAGE_SEND and MESSAGE_STREAM do not read it: to continue a task, send a Message whose taskId is set.
     */
    @Metadata(label = "producer",
              description = "The id of the task for the producer operations TASK_GET, TASK_CANCEL, TASK_SUBSCRIBE and"
                            + " the PUSH_CONFIG operations. The producer sets it to the id of the task of the response"
                            + " of MESSAGE_SEND, TASK_GET and TASK_CANCEL. MESSAGE_SEND and MESSAGE_STREAM do not read"
                            + " it: to continue a task, send a Message whose taskId is set.",
              javaType = "String")
    public static final String TASK_ID = "CamelA2ATaskId";
    /**
     * The id of the push notification config for the producer operations PUSH_CONFIG_GET and PUSH_CONFIG_DELETE, which
     * the producer sets from the response of PUSH_CONFIG_CREATE and PUSH_CONFIG_GET. With protocolBinding HTTP+JSON, a
     * CamelA2ATaskId header written as taskId:configId is also accepted, and then this header is not read.
     */
    @Metadata(label = "producer",
              description = "The id of the push notification config for the producer operations PUSH_CONFIG_GET and"
                            + " PUSH_CONFIG_DELETE, which the producer sets from the response of PUSH_CONFIG_CREATE"
                            + " and PUSH_CONFIG_GET. With protocolBinding HTTP+JSON, a CamelA2ATaskId header written as"
                            + " taskId:configId is also accepted, and then this header is not read.",
              javaType = "String")
    public static final String PUSH_CONFIG_ID = "CamelA2APushConfigId";
    /**
     * The context id that the producer sets on the message that it sends with MESSAGE_SEND or MESSAGE_STREAM, unless
     * the body is a SendMessageRequest. The producer sets it to the context id of the task of the response of
     * MESSAGE_SEND, TASK_GET and TASK_CANCEL.
     */
    @Metadata(label = "producer",
              description = "The context id that the producer sets on the message that it sends with MESSAGE_SEND or"
                            + " MESSAGE_STREAM, unless the body is a SendMessageRequest. The producer sets it to the"
                            + " context id of the task of the response of MESSAGE_SEND, TASK_GET and TASK_CANCEL.",
              javaType = "String")
    public static final String CONTEXT_ID = "CamelA2AContextId";
    /**
     * The id of a message. The consumer sets it to the messageId of the message of the request. The producer sets it to
     * the messageId of a response that is a message, not a task.
     */
    @Metadata(label = "common",
              description = "The id of a message. The consumer sets it to the messageId of the message of the request."
                            + " The producer sets it to the messageId of a response that is a message, not a task.",
              javaType = "String")
    public static final String MESSAGE_ID = "CamelA2AMessageId";
    /**
     * The state of the task of the response of the producer, for MESSAGE_SEND, TASK_GET and TASK_CANCEL, for example
     * TASK_STATE_COMPLETED or TASK_STATE_WORKING.
     */
    @Metadata(label = "producer",
              description = "The state of the task of the response of the producer, for MESSAGE_SEND, TASK_GET and"
                            + " TASK_CANCEL, for example TASK_STATE_COMPLETED or TASK_STATE_WORKING.",
              javaType = "String")
    public static final String TASK_STATE = "CamelA2ATaskState";
    /**
     * The A2A method that the producer called, for example SendMessage or GetTask.
     */
    @Metadata(label = "producer",
              description = "The A2A method that the producer called, for example SendMessage or GetTask.",
              javaType = "String")
    public static final String METHOD = "CamelA2AMethod";
    /**
     * The kind of response that the producer received: task, message, taskList, pushConfigList or stream. Not set for
     * PUSH_CONFIG_CREATE, PUSH_CONFIG_GET and PUSH_CONFIG_DELETE, nor with dataFormat RAW. The CamelA2AReplyType header
     * sets the kind of reply of the consumer instead.
     */
    @Metadata(label = "producer",
              description = "The kind of response that the producer received: task, message, taskList, pushConfigList"
                            + " or stream. Not set for PUSH_CONFIG_CREATE, PUSH_CONFIG_GET and PUSH_CONFIG_DELETE, nor"
                            + " with dataFormat RAW. The CamelA2AReplyType header sets the kind of reply of the"
                            + " consumer instead.",
              javaType = "String")
    public static final String RESPONSE_TYPE = "CamelA2AResponseType";
    /**
     * Not used: the consumer removes every header whose name starts with Camel from the HTTP request, so the
     * configuration of the request and the returnImmediately option apply. The producer does not send it.
     *
     * @deprecated not used: the consumer removes every header whose name starts with Camel from the HTTP request, and
     *             the producer does not send it.
     */
    @Deprecated
    @Metadata(label = "common",
              description = "Not used: the consumer removes every header whose name starts with Camel from the HTTP"
                            + " request, so the configuration of the request and the returnImmediately option apply."
                            + " The producer does not send it.",
              deprecationNote = "Not used. A client sets returnImmediately in the configuration of its SendMessage"
                                + " request; the consumer also has the returnImmediately option.",
              javaType = "Boolean")
    public static final String RETURN_IMMEDIATELY = "CamelA2AReturnImmediately";
    /**
     * The maximum number of the latest messages of the task history that the remote agent returns, for the producer
     * operation TASK_GET. It replaces the historyLength option. The producer also sends it with TASK_SUBSCRIBE, for
     * remote agents that read it: SubscribeToTask of A2A 1.0 has no history length.
     */
    @Metadata(label = "producer",
              description = "The maximum number of the latest messages of the task history that the remote agent"
                            + " returns, for the producer operation TASK_GET. It replaces the historyLength option. The"
                            + " producer also sends it with TASK_SUBSCRIBE, for remote agents that read it:"
                            + " SubscribeToTask of A2A 1.0 has no history length.",
              javaType = "Integer")
    public static final String HISTORY_LENGTH = "CamelA2AHistoryLength";
    /**
     * The emitter of the server-sent event stream of a SendStreamingMessage request, which the route can use to send
     * status updates, artifacts and messages of the task to the client. Only set for SendStreamingMessage.
     */
    @Metadata(label = "consumer",
              description = "The emitter of the server-sent event stream of a SendStreamingMessage request, which the"
                            + " route can use to send status updates, artifacts and messages of the task to the"
                            + " client. Only set for SendStreamingMessage.",
              javaType = "org.apache.camel.component.a2a.streaming.A2AStreamEmitter")
    public static final String STREAM_EMITTER = "CamelA2AStreamEmitter";
    public static final String USER_PROFILE = "CamelA2AUserProfile";
    public static final String OAUTH_TOKEN_VALIDATION_RESULT = OAuthTokenValidationResult.EXCHANGE_PROPERTY;
    public static final String RESPONSE_TASK = "CamelA2AResponseTask";
    /**
     * Only list the tasks of this context id, for the producer operation TASK_LIST.
     */
    @Metadata(label = "producer",
              description = "Only list the tasks of this context id, for the producer operation TASK_LIST.",
              javaType = "String")
    public static final String LIST_CONTEXT_ID = "CamelA2AListContextId";
    /**
     * The maximum number of tasks of the page that the remote agent returns, for the producer operation TASK_LIST.
     */
    @Metadata(label = "producer",
              description = "The maximum number of tasks of the page that the remote agent returns, for the producer"
                            + " operation TASK_LIST.",
              javaType = "Integer")
    public static final String LIST_PAGE_SIZE = "CamelA2AListPageSize";
    /**
     * The token of the page of tasks to return, for the producer operation TASK_LIST: the CamelA2AListNextPageToken
     * header of the previous response.
     */
    @Metadata(label = "producer",
              description = "The token of the page of tasks to return, for the producer operation TASK_LIST: the"
                            + " CamelA2AListNextPageToken header of the previous response.",
              javaType = "String")
    public static final String LIST_PAGE_TOKEN = "CamelA2AListPageToken";
    /**
     * The nextPageToken of the response of the producer operation TASK_LIST, to send as the CamelA2AListPageToken
     * header for the next page. Not set when the response gives no token, nor with dataFormat RAW.
     */
    @Metadata(label = "producer",
              description = "The nextPageToken of the response of the producer operation TASK_LIST, to send as the"
                            + " CamelA2AListPageToken header for the next page. Not set when the response gives no"
                            + " token, nor with dataFormat RAW.",
              javaType = "String")
    public static final String LIST_NEXT_PAGE_TOKEN = "CamelA2AListNextPageToken";
    /**
     * Whether the remote agent includes the artifacts of the tasks, for the producer operation TASK_LIST.
     */
    @Metadata(label = "producer",
              description = "Whether the remote agent includes the artifacts of the tasks, for the producer operation"
                            + " TASK_LIST.",
              javaType = "Boolean")
    public static final String LIST_INCLUDE_ARTIFACTS = "CamelA2AListIncludeArtifacts";
    /**
     * The maximum number of the latest messages of the history of each task that the remote agent returns, for the
     * producer operation TASK_LIST. It replaces the historyLength option.
     */
    @Metadata(label = "producer",
              description = "The maximum number of the latest messages of the history of each task that the remote"
                            + " agent returns, for the producer operation TASK_LIST. It replaces the historyLength"
                            + " option.",
              javaType = "Integer")
    public static final String LIST_HISTORY_LENGTH = "CamelA2AListHistoryLength";
    /**
     * Only list the tasks whose status changed after this time, an ISO-8601 date-time with an offset, for the producer
     * operation TASK_LIST.
     */
    @Metadata(label = "producer",
              description = "Only list the tasks whose status changed after this time, an ISO-8601 date-time with an"
                            + " offset, for the producer operation TASK_LIST.",
              javaType = "String")
    public static final String LIST_STATUS_TIMESTAMP_AFTER = "CamelA2AListStatusTimestampAfter";
    /**
     * Only list the tasks in these states, a comma-separated list such as TASK_STATE_WORKING,TASK_STATE_COMPLETED, for
     * the producer operation TASK_LIST.
     */
    @Metadata(label = "producer",
              description = "Only list the tasks in these states, a comma-separated list such as"
                            + " TASK_STATE_WORKING,TASK_STATE_COMPLETED, for the producer operation TASK_LIST.",
              javaType = "String")
    public static final String LIST_STATUS = "CamelA2AListStatus";
    /**
     * The URIs of the A2A extensions that the client requested in the A2A-Extensions HTTP header and that the agent
     * card of the consumer declares. Also set as an exchange property of the same name.
     */
    @Metadata(label = "consumer",
              description = "The URIs of the A2A extensions that the client requested in the A2A-Extensions HTTP"
                            + " header and that the agent card of the consumer declares. Also set as an exchange"
                            + " property of the same name.",
              javaType = "java.util.List")
    public static final String EXTENSIONS = "CamelA2AExtensions";
    public static final String EXTENSION_DECLARATIONS = "CamelA2AExtensionDeclarations";
    /**
     * The content type of the response, which the producer sets with dataFormat RAW: application/a2a+json with
     * protocolBinding HTTP+JSON, application/json with JSONRPC, or text/event-stream for MESSAGE_STREAM and
     * TASK_SUBSCRIBE.
     */
    @Metadata(label = "producer",
              description = "The content type of the response, which the producer sets with dataFormat RAW:"
                            + " application/a2a+json with protocolBinding HTTP+JSON, application/json with JSONRPC, or"
                            + " text/event-stream for MESSAGE_STREAM and TASK_SUBSCRIBE.",
              javaType = "String")
    public static final String HEADER_CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The HTTP Authorization header that the producer sends to the remote agent when its agent card asks for a security
     * scheme of type http, oauth2 or openIdConnect, or for an apiKey in this header. The producer sets the value from
     * oauthProfile, bearerToken or apiKey for the call only. A value of this header on the message is not sent.
     */
    @Metadata(label = "producer",
              description = "The HTTP Authorization header that the producer sends to the remote agent when its agent"
                            + " card asks for a security scheme of type http, oauth2 or openIdConnect, or for an apiKey"
                            + " in this header. The producer sets the value from oauthProfile, bearerToken or apiKey for"
                            + " the call only. A value of this header on the message is not sent.",
              javaType = "String")
    public static final String HEADER_AUTHORIZATION = "Authorization";
    /**
     * The HTTP Cookie header that the producer sends to the remote agent when its agent card asks for an apiKey in a
     * cookie. The producer sets it from the apiKey option for the call only. A value of this header on the message is
     * not sent.
     */
    @Metadata(label = "producer",
              description = "The HTTP Cookie header that the producer sends to the remote agent when its agent card asks"
                            + " for an apiKey in a cookie. The producer sets it from the apiKey option for the call only."
                            + " A value of this header on the message is not sent.",
              javaType = "String")
    public static final String HEADER_COOKIE = "Cookie";

    public static final String SCHEME = "a2a";
    public static final String A2A_VERSION = "1.0";
    public static final String CONTENT_TYPE = "application/a2a+json";
    public static final String JSONRPC_CONTENT_TYPE = "application/json";
    public static final String SSE_CONTENT_TYPE = "text/event-stream";
    public static final String WELL_KNOWN_PATH = "/.well-known/agent-card.json";
    public static final String HEADER_A2A_VERSION = "A2A-Version";
    public static final String HEADER_A2A_EXTENSIONS = "A2A-Extensions";

    public static final String PROTOCOL_REST = "HTTP+JSON";
    public static final String PROTOCOL_JSONRPC = "JSONRPC";
    public static final String PROTOCOL_REST_ALIAS = "rest";
    public static final String PROTOCOL_JSONRPC_ALIAS = "jsonrpc";

    private A2AConstants() {
        // utility class
    }
}
