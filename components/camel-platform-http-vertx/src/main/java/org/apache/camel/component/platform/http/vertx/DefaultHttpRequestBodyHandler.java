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

import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RequestBody;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.RoutingContext;
import org.apache.camel.Message;

/**
 * Default {@link HttpRequestBodyHandler} that will read the entire HTTP request body into memory if useBodyHandler is
 * enabled.
 */
class DefaultHttpRequestBodyHandler extends HttpRequestBodyHandler {
    DefaultHttpRequestBodyHandler(Handler<RoutingContext> delegate) {
        super(delegate);
    }

    @Override
    void configureRoute(Route route, String consumes) {
        if (consumesForm(consumes)) {
            route.handler(delegate);
        } else {
            route.handler(this::handleWithoutFormDecoding);
        }
    }

    /**
     * Reads the body with the body handler, but does not decode a form body: the body handler switches the form decoder
     * of the request on for a form content type and resumes the request, and the decoder is switched off again before
     * the body arrives, so the body is read as it is, like a body of any other content type. This relies on the body
     * handler switching the decoder on before it returns, as it does on the event loop.
     */
    private void handleWithoutFormDecoding(RoutingContext routingContext) {
        delegate.handle(routingContext);
        HttpServerRequest request = routingContext.request();
        // an ended request was read before (by another body handler), and its decoder cannot be changed any more
        if (request.isExpectMultipart() && !request.isEnded()) {
            request.setExpectMultipart(false);
        }
    }

    @Override
    Future<Void> handle(RoutingContext routingContext, Message message) {
        // the form fields of a decoded form are set by the consumer
        if (!routingContext.request().isExpectMultipart()) {
            final RequestBody requestBody = routingContext.body();
            message.setBody(requestBody.buffer());
        }
        return Future.succeededFuture();
    }
}
