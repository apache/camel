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
package org.apache.camel.component.platform.http.vertx;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.RoutingContext;
import org.apache.camel.Message;
import org.apache.camel.converter.stream.CachedOutputStream;

import static org.apache.camel.component.platform.http.vertx.VertxPlatformHttpSupport.isFormUrlEncoded;
import static org.apache.camel.component.platform.http.vertx.VertxPlatformHttpSupport.isMultiPartFormData;

/**
 * A {@link HttpRequestBodyHandler} that can handle large request bodies via {@link CachedOutputStream}, and that reads
 * the parts of a multipart/form-data request while it arrives ({@link StreamingMultipartBody}).
 */
class StreamingHttpRequestBodyHandler extends HttpRequestBodyHandler {
    private static final String FORM_NOT_CONSUMED = StreamingHttpRequestBodyHandler.class.getName() + ".formNotConsumed";

    private final long maxBodySize;
    private final String fileNameExtWhitelist;

    /**
     * @param maxBodySize          the maximum size in bytes of a multipart/form-data request, or -1 for no limit
     * @param fileNameExtWhitelist the file name extensions of the uploads that are given to the route, or null for all
     */
    StreamingHttpRequestBodyHandler(Handler<RoutingContext> delegate, long maxBodySize, String fileNameExtWhitelist) {
        super(delegate);
        this.maxBodySize = maxBodySize;
        this.fileNameExtWhitelist = fileNameExtWhitelist;
    }

    @Override
    void configureRoute(Route route, String consumes) {
        // The body is read when the request is handled. One handler serves all the routes of a rest-dsl contract-first
        // consumer, so a route whose consumer accepts no form marks its requests, and their form body is streamed
        // as it is, like a body of any other content type, instead of being decoded.
        if (!consumesForm(consumes)) {
            route.handler(routingContext -> {
                routingContext.put(FORM_NOT_CONSUMED, Boolean.TRUE);
                routingContext.next();
            });
        }
    }

    @Override
    Future<Void> handle(RoutingContext routingContext, Message message) {
        boolean decodeForm = !Boolean.TRUE.equals(routingContext.get(FORM_NOT_CONSUMED));
        if (decodeForm && isMultiPartFormData(routingContext)) {
            // the parts are given to the route while they arrive, without the body handler, which would write the
            // uploads to disk and call the route only at the end of the request
            return StreamingMultipartBody.start(routingContext, message, maxBodySize, fileNameExtWhitelist);
        }

        Promise<Void> promise = Promise.promise();
        HttpServerRequest request = routingContext.request();
        if (decodeForm && isFormUrlEncoded(routingContext)) {
            // Delegate body handling to the default body handler
            delegate.handle(routingContext);
            request.endHandler(promise::complete);
        } else {
            // Process each body 'chunk' and write it to CachedOutputStream
            // NOTE: the stream is going to be closed on endHandler event.
            CachedOutputStream stream = new CachedOutputStream(message.getExchange(), true); // NOSONAR
            AtomicReference<Exception> failureCause = new AtomicReference<>();
            request.handler(buffer -> {
                try {
                    stream.write(buffer.getBytes());
                } catch (IOException e) {
                    failureCause.set(e);
                }
            });
            // After the body is read, close the CachedOutputStream and get an InputStream to use as the message body
            request.endHandler(event -> {
                try {
                    stream.close();

                    Exception failure = failureCause.get();
                    if (failure == null) {
                        message.setBody(stream.getInputStream());
                        promise.complete();
                    } else {
                        promise.fail(failure);
                    }
                } catch (IOException e) {
                    promise.fail(e);
                }
            });
        }

        return promise.future();
    }
}
