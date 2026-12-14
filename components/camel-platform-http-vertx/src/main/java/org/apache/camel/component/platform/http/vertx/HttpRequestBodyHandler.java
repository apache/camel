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

import java.util.Locale;

import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.RoutingContext;
import org.apache.camel.Message;

/**
 * Abstraction to handle HTTP request body processing.
 */
abstract class HttpRequestBodyHandler {
    final Handler<RoutingContext> delegate;

    HttpRequestBodyHandler(Handler<RoutingContext> delegate) {
        this.delegate = delegate;
    }

    /**
     * Performs any required configuration on a {@link Route}.
     *
     * @param route    The route to configure
     * @param consumes The content types that the consumer accepts on this route (the consumes option of the endpoint,
     *                 or of the operation with rest-dsl contract-first), or null when not set
     */
    abstract void configureRoute(Route route, String consumes);

    /**
     * Processes the incoming HTTP request body.
     *
     * @param  routingContext The {@link RoutingContext} for the HTTP request being processed
     * @param  message        The {@link Message} associated with the HTTP request being processed
     * @return                {@link Future} to determine when the HTTP request body has been fully processed
     */
    abstract Future<Void> handle(RoutingContext routingContext, Message message);

    /**
     * Whether a consumer that accepts the given content types (its consumes) accepts a form, so that a form body
     * (application/x-www-form-urlencoded or multipart/form-data) is decoded into form fields and file uploads. This is
     * the case when consumes is not set, when it contains one of the two form content types, compared as a substring
     * without regard to case like the client request validation of rest-dsl does (so also in a list separated by comma
     * or semicolon and with parameters), or when it contains a wildcard, such as {@code application/*}.
     * <p>
     * Otherwise the form body is not decoded, but read as it is: the form decoder of Vert.x fails a request beyond its
     * limits (such as more than 1024 bytes without = and &amp;, more than 256 fields or a field value of more than 8192
     * bytes) with status 400 before the route is called, so such a request would not reach Camel.
     */
    static boolean consumesForm(String consumes) {
        if (consumes == null || consumes.isBlank()) {
            return true;
        }
        String types = consumes.toLowerCase(Locale.ENGLISH);
        return types.contains("application/x-www-form-urlencoded") || types.contains("multipart/form-data")
                || types.contains("*");
    }
}
