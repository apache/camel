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
package org.apache.camel.component.grpc;

import io.grpc.Context;
import io.grpc.Metadata;
import org.apache.camel.Exchange;

/**
 * gRPC component constants
 */
public interface GrpcConstants {

    String GRPC_SERVICE_CLASS_POSTFIX = "Grpc";
    String GRPC_SERVER_IMPL_POSTFIX = "ImplBase";
    String GRPC_SERVICE_SYNC_STUB_METHOD = "newBlockingStub";
    String GRPC_SERVICE_ASYNC_STUB_METHOD = "newStub";
    String GRPC_SERVICE_FUTURE_STUB_METHOD = "newFutureStub";
    String GRPC_SERVICE_STUB_CALL_CREDS_METHOD = "withCallCredentials";

    /*
     * JSON Web Tokens specific constants
     */
    String GRPC_JWT_TOKEN_KEY = "jwt";
    String GRPC_USER_ID_KEY = "userId";
    Metadata.Key<String> GRPC_JWT_METADATA_KEY = Metadata.Key.of(GRPC_JWT_TOKEN_KEY, Metadata.ASCII_STRING_MARSHALLER);
    Context.Key<String> GRPC_JWT_CTX_KEY = Context.key(GRPC_JWT_TOKEN_KEY);
    Context.Key<String> GRPC_JWT_USER_ID_CTX_KEY = Context.key(GRPC_USER_ID_KEY);

    /*
     * This headers will be set after gRPC consumer method is invoked
     */
    /**
     * The name of the method that the client called, as the Java method name in lowerCamelCase, for example sendPing.
     * The consumer sets it.
     */
    @org.apache.camel.spi.Metadata(label = "consumer",
                                   description = "The name of the method that the client called, as the Java method name in"
                                                 + " lowerCamelCase, for example sendPing. The consumer sets it.",
                                   javaType = "String")
    String GRPC_METHOD_NAME_HEADER = "CamelGrpcMethodName";
    /**
     * The user agent of the client that made the call, from the user-agent header of the request. The consumer sets it.
     */
    @org.apache.camel.spi.Metadata(label = "consumer",
                                   description = "The user agent of the client that made the call, from the user-agent header"
                                                 + " of the request. The consumer sets it.",
                                   javaType = "String")
    String GRPC_USER_AGENT_HEADER = "CamelGrpcUserAgent";
    /**
     * The content type of the call, from the content-type header of the request, such as application/grpc. The consumer
     * sets it.
     */
    @org.apache.camel.spi.Metadata(label = "consumer",
                                   description = "The content type of the call, from the content-type header of the request,"
                                                 + " such as application/grpc. The consumer sets it.",
                                   javaType = "String")
    String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The event of the stream: onNext for a message, onCompleted when the stream completes, or onError when it fails.
     * The consumer sets it for client and bidirectional streaming calls, and the producer on the exchanges that it
     * sends to streamRepliesTo. The STREAMING producer and a producer with toRouteControlledStreamObserver read it to
     * select the event to send.
     */
    @org.apache.camel.spi.Metadata(label = "consumer",
                                   description = "The event of the stream: onNext for a message, onCompleted when the stream"
                                                 + " completes, or onError when it fails. The consumer sets it for client and"
                                                 + " bidirectional streaming calls, and the producer on the exchanges that it"
                                                 + " sends to streamRepliesTo. The STREAMING producer and a producer with"
                                                 + " toRouteControlledStreamObserver read it to select the event to send.",
                                   javaType = "String")
    String GRPC_EVENT_TYPE_HEADER = "CamelGrpcEventType";

    String GRPC_EVENT_TYPE_ON_NEXT = "onNext";
    String GRPC_EVENT_TYPE_ON_ERROR = "onError";
    String GRPC_EVENT_TYPE_ON_COMPLETED = "onCompleted";

    /*
     * The registry key to lookup a custom BindableServiceFactory
     */
    String GRPC_BINDABLE_SERVICE_FACTORY_NAME = "grpcBindableServiceFactory";
    String GRPC_RESPONSE_OBSERVER = "grpcResponseObserver";
    /*
     * The exchange property with the response message type of the called method, set by a consumer with
     * routeControlledStreamObserver=true: the toRouteControlledStreamObserver producer converts each reply to it
     */
    String GRPC_RESPONSE_TYPE = "grpcResponseType";
    /*
     * The exchange property with the muteException option of a consumer with routeControlledStreamObserver=true: the
     * toRouteControlledStreamObserver producer uses it for the description of the errors it sends to the client
     */
    String GRPC_MUTE_EXCEPTION = "grpcMuteException";
    /*
     * The exchange property with an AtomicBoolean, shared by the exchanges of one call of a consumer with
     * routeControlledStreamObserver=true, that the toRouteControlledStreamObserver producer sets once it ended the call
     * with an error: the producer then ignores the later events of the call, as nothing more can be sent to the client
     */
    String GRPC_RESPONSE_OBSERVER_FAILED = "grpcResponseObserverFailed";
}
