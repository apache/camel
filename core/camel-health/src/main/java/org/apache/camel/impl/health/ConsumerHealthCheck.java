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
package org.apache.camel.impl.health;

import java.util.Map;

import org.apache.camel.Consumer;
import org.apache.camel.Route;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckAware;
import org.apache.camel.health.HealthCheckResultBuilder;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link HealthCheck} for a given consumer.
 */
public class ConsumerHealthCheck extends RouteHealthCheck {

    private static final Logger LOGGER = LoggerFactory.getLogger(ConsumerHealthCheck.class);

    private final Consumer consumer;
    private final String sanitizedUri;

    public ConsumerHealthCheck(Route route, String id) {
        super(route, id);
        this.consumer = route.getConsumer();
        this.sanitizedUri = URISupport.sanitizeUri(consumer.getEndpoint().getEndpointUri());
    }

    @Override
    protected void doCallCheck(HealthCheckResultBuilder builder, Map<String, Object> options) {
        // only need to do consumer check if the route is UP
        boolean up = builder.state().compareTo(State.UP) == 0;
        // if a route is configured to not to automatically start, then skip consumer checks
        boolean external = route.getRouteController() == null && !route.isAutoStartup();
        // a route that is restarting with unhealthyOnRestarting=false, or exhausted with
        // unhealthyOnExhausted=false, is UP, and so is its consumer, which is stopped until the route starts
        // again (CAMEL-29067)
        boolean notUnhealthy = isRestartingButNotUnhealthy() || isExhaustedButNotUnhealthy();
        if (up && !external && !notUnhealthy && consumer instanceof DefaultConsumer defaultConsumer
                && defaultConsumer.getFatalError() != null) {
            // the consumer stopped after a VirtualMachineError, until the route is restarted (CAMEL-27515)
            builder.detail(ENDPOINT_URI, sanitizedUri);
            builder.message("The consumer stopped after a fatal error. Restart the route to start it again.");
            builder.error(defaultConsumer.getFatalError());
            builder.down();
            return;
        }
        if (up && !external && !notUnhealthy && consumer instanceof HealthCheckAware healthCheckAware) {
            // health check is optional
            HealthCheck hc = healthCheckAware.getHealthCheck();
            if (hc != null) {
                if (LOGGER.isTraceEnabled()) {
                    LOGGER.trace("Calling HealthCheck on consumer route: {}", route.getRouteId());
                }
                Result result = hc.call(options);
                if (LOGGER.isDebugEnabled()) {
                    LOGGER.debug("HealthCheck consumer route: {} -> {}", route.getRouteId(), result.getState());
                }

                // ensure to sanitize uri, so we do not show sensitive information such as passwords
                builder.detail(ENDPOINT_URI, sanitizedUri);

                builder.state(result.getState());
                if (result.getMessage().isPresent()) {
                    builder.message(result.getMessage().get());
                }
                if (result.getError().isPresent()) {
                    Throwable cause = result.getError().get();
                    builder.error(cause);
                    // if the caused exception is HTTP response aware then include the response status code
                    Integer code = ExceptionHelper.getHttpResponseCode(cause);
                    if (code != null) {
                        builder.detail(HealthCheck.HTTP_RESPONSE_CODE, code);
                    }
                }
                builder.details(result.getDetails());
            }
        }
    }
}
