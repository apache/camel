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

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.grpc.CallCredentials;
import io.grpc.Channel;
import io.grpc.Metadata;
import io.grpc.stub.AbstractStub;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.util.ReflectionHelper;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * GrpcUtils helpers are working with dynamic methods via Camel and Java reflection utilities
 */
public final class GrpcUtils {

    private static final Logger LOG = LoggerFactory.getLogger(GrpcUtils.class);

    private GrpcUtils() {
    }

    public static String extractServiceName(String service) {
        return service.contains(".") ? service.substring(service.lastIndexOf('.') + 1) : service;
    }

    public static String extractServicePackage(String service) {
        return service.contains(".") ? service.substring(0, service.lastIndexOf('.')) : "";
    }

    public static Object constructGrpcAsyncStub(
            String packageName, String serviceName, Channel channel, final CallCredentials creds, final CamelContext context) {
        return constructGrpcStubClass(packageName, serviceName, GrpcConstants.GRPC_SERVICE_ASYNC_STUB_METHOD, channel, creds,
                context);
    }

    public static Object constructGrpcBlockingStub(
            String packageName, String serviceName, Channel channel, final CallCredentials creds, final CamelContext context) {
        return constructGrpcStubClass(packageName, serviceName, GrpcConstants.GRPC_SERVICE_SYNC_STUB_METHOD, channel, creds,
                context);
    }

    /**
     * Get gRPC stub class instance depends on the invocation style newBlockingStub - for sync style newStub - for async
     * style newFutureStub - for ListenableFuture-style (not implemented yet)
     */
    @SuppressWarnings({ "rawtypes" })
    private static Object constructGrpcStubClass(
            String packageName, String serviceName, String stubMethod, Channel channel, final CallCredentials creds,
            final CamelContext context) {
        Class[] paramChannel = { Channel.class };
        Object grpcStub = null;

        String serviceClassName = constructFullClassName(packageName, serviceName + GrpcConstants.GRPC_SERVICE_CLASS_POSTFIX);
        try {
            Class grpcServiceClass = context.getClassResolver().resolveMandatoryClass(serviceClassName);
            Method grpcMethod = ReflectionHelper.findMethod(grpcServiceClass, stubMethod, paramChannel);
            if (grpcMethod == null) {
                throw new IllegalArgumentException("gRPC service method not found: " + serviceClassName + "." + stubMethod);
            }
            grpcStub = ObjectHelper.invokeMethod(grpcMethod, grpcServiceClass, channel);

            if (creds != null) {
                return addClientCallCredentials(grpcStub, creds);
            }

        } catch (ClassNotFoundException e) {
            throw new IllegalArgumentException("gRPC service class not found: " + serviceClassName);
        }
        return grpcStub;
    }

    @SuppressWarnings("rawtypes")
    public static Object addClientCallCredentials(Object grpcStub, final CallCredentials creds) {
        Class[] paramCallCreds = { CallCredentials.class };
        Object grpcStubWithCreds = null;

        Method callCredsMethod = ReflectionHelper.findMethod(grpcStub.getClass(),
                GrpcConstants.GRPC_SERVICE_STUB_CALL_CREDS_METHOD, paramCallCreds);
        grpcStubWithCreds = ObjectHelper.invokeMethod(callCredsMethod, grpcStub, creds);

        return grpcStubWithCreds;
    }

    /**
     * The stub that sends the headers of the exchange as the metadata of its calls: a header whose name ends with -bin
     * as binary metadata and the others as text, each element of a Collection or an array as a value.
     */
    public static Object addClientHeaders(Object grpcStub, Exchange exchange, HeaderFilterStrategy headerFilterStrategy) {
        Metadata metadata = new Metadata();
        for (Map.Entry<String, Object> header : exchange.getIn().getHeaders().entrySet()) {
            String name = header.getKey();
            Object value = header.getValue();
            if (headerFilterStrategy.applyFilterToCamelHeaders(name, value, exchange)) {
                continue;
            }
            String key = name.toLowerCase(Locale.ROOT);
            try {
                if (key.endsWith(Metadata.BINARY_HEADER_SUFFIX)) {
                    putValues(metadata, Metadata.Key.of(key, Metadata.BINARY_BYTE_MARSHALLER), byte[].class, value, exchange);
                } else {
                    putValues(metadata, Metadata.Key.of(key, Metadata.ASCII_STRING_MARSHALLER), String.class, value,
                            exchange);
                }
            } catch (IllegalArgumentException e) {
                // a message header can have any name, a metadata key only lower case letters, digits, '-', '_' and '.'
                LOG.debug("Not sending header {} as gRPC metadata, as its name is not a valid metadata key",
                        StringHelper.removeCRLF(name));
            }
        }
        if (metadata.keys().isEmpty()) {
            return grpcStub;
        }
        return ((AbstractStub<?>) grpcStub).withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata));
    }

    private static <T> void putValues(Metadata metadata, Metadata.Key<T> key, Class<T> type, Object value, Exchange exchange) {
        Collection<?> values = value instanceof Collection<?> collection
                ? collection : value instanceof Object[] array ? Arrays.asList(array) : Collections.singletonList(value);
        for (Object element : values) {
            T converted = exchange.getContext().getTypeConverter().convertTo(type, exchange, element);
            if (converted != null) {
                metadata.put(key, converted);
            }
        }
    }

    /**
     * Sets the metadata of a call as headers of the exchange: binary (-bin) metadata as byte[] and the others as
     * String, and a List for metadata with several values.
     */
    public static void setHeadersFromMetadata(Metadata metadata, Exchange exchange, HeaderFilterStrategy headerFilterStrategy) {
        if (metadata == null) {
            // outside the gRPC context of a call, such as on a thread of a custom BindableServiceFactory
            return;
        }
        for (String name : metadata.keys()) {
            Iterable<?> values;
            try {
                values = name.endsWith(Metadata.BINARY_HEADER_SUFFIX)
                        ? metadata.getAll(Metadata.Key.of(name, Metadata.BINARY_BYTE_MARSHALLER))
                        : metadata.getAll(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER));
            } catch (IllegalArgumentException e) {
                // the server only rejects names with upper case, a client can send other invalid ones
                LOG.debug("Not setting gRPC metadata {} as header, as its name is not a valid metadata key",
                        StringHelper.removeCRLF(name));
                continue;
            }
            List<Object> list = new ArrayList<>();
            values.forEach(list::add);
            Object value = list.size() == 1 ? list.get(0) : list;
            if (!headerFilterStrategy.applyFilterToExternalHeaders(name, value, exchange)) {
                exchange.getIn().setHeader(name, value);
            }
        }
    }

    @SuppressWarnings("rawtypes")
    public static Class constructGrpcImplBaseClass(String packageName, String serviceName, final CamelContext context) {
        Class grpcServerImpl;

        String serverBaseImpl = constructFullClassName(packageName, serviceName + GrpcConstants.GRPC_SERVICE_CLASS_POSTFIX + "$"
                                                                    + serviceName + GrpcConstants.GRPC_SERVER_IMPL_POSTFIX);
        try {
            grpcServerImpl = context.getClassResolver().resolveMandatoryClass(serverBaseImpl);

        } catch (ClassNotFoundException e) {
            throw new IllegalArgumentException("gRPC server base class not found: " + serverBaseImpl);
        }
        return grpcServerImpl;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static void invokeAsyncMethod(
            Object asyncStubClass, String invokeMethod, Object request, StreamObserver responseObserver) {
        Class[] paramMethod = null;

        Method method = ReflectionHelper.findMethod(asyncStubClass.getClass(), invokeMethod, paramMethod);
        if (method == null) {
            throw new IllegalArgumentException(
                    "gRPC service method not found: " + asyncStubClass.getClass().getName() + "." + invokeMethod);
        }
        if (method.getReturnType().equals(StreamObserver.class)) {
            StreamObserver<Object> requestObserver
                    = (StreamObserver<Object>) ObjectHelper.invokeMethod(method, asyncStubClass, responseObserver);
            if (request instanceof List) {
                List<Object> requestList = (List<Object>) request;
                requestList.forEach(requestObserver::onNext);
            } else {
                requestObserver.onNext(request);
            }
            requestObserver.onCompleted();
        } else {
            ObjectHelper.invokeMethod(method, asyncStubClass, request, responseObserver);
        }
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static StreamObserver<Object> invokeAsyncMethodStreaming(
            Object asyncStubClass, String invokeMethod, StreamObserver<?> responseObserver) {
        Class[] paramMethod = null;
        Method method = ReflectionHelper.findMethod(asyncStubClass.getClass(), invokeMethod, paramMethod);
        if (method == null) {
            throw new IllegalArgumentException(
                    "gRPC service method not found: " + asyncStubClass.getClass().getName() + "." + invokeMethod);
        }
        if (!StreamObserver.class.isAssignableFrom(method.getReturnType())) {
            throw new IllegalArgumentException(
                    "gRPC service method does not declare an input of type stream (cannot be used in streaming mode): "
                                               + asyncStubClass.getClass().getName() + "." + invokeMethod);
        }

        return (StreamObserver<Object>) ObjectHelper.invokeMethod(method, asyncStubClass, responseObserver);
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static Object invokeSyncMethod(Object blockingStubClass, String invokeMethod, Object request) {
        Class[] paramMethod = null;

        Method method = ReflectionHelper.findMethod(blockingStubClass.getClass(), invokeMethod, paramMethod);
        if (method == null) {
            throw new IllegalArgumentException(
                    "gRPC service method not found: " + blockingStubClass.getClass().getName() + "." + invokeMethod);
        }
        if (method.getReturnType().equals(Iterator.class)) {
            Iterator<Object> responseObjects = (Iterator<Object>) ObjectHelper.invokeMethod(method, blockingStubClass, request);
            List<Object> objectList = new ArrayList<>();
            while (responseObjects.hasNext()) {
                objectList.add(responseObjects.next());
            }
            return objectList;
        } else {
            return ObjectHelper.invokeMethod(method, blockingStubClass, request);
        }
    }

    /**
     * Migrated MixedLower function from the gRPC converting plugin source code
     * (https://github.com/grpc/grpc-java/blob/master/compiler/src/java_plugin/cpp/java_generator.cpp)
     *
     * - decapitalize the first letter - remove embedded underscores & capitalize the following letter
     */
    public static String convertMethod2CamelCase(final String method) {
        StringBuilder sb = new StringBuilder(method.length());
        sb.append(method.substring(0, 1).toLowerCase());
        boolean afterUnderscore = false;
        for (int i = 1; i < method.length(); i++) {
            if (method.charAt(i) == '_') {
                afterUnderscore = true;
            } else {
                sb.append(afterUnderscore ? Character.toUpperCase(method.charAt(i)) : method.charAt(i));
                afterUnderscore = false;
            }
        }
        return sb.toString();
    }

    private static String constructFullClassName(String packageName, String className) {
        if (org.apache.camel.util.ObjectHelper.isEmpty(packageName)) {
            return className;
        } else {
            return packageName + "." + className;
        }
    }
}
