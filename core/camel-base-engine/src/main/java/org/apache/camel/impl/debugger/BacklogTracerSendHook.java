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
package org.apache.camel.impl.debugger;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Ordered;
import org.apache.camel.spi.SendHook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Records the calls to external systems of the exchanges that are traced (see {@link BacklogTracerCalls}). It is only
 * installed while the {@link BacklogTracer} is enabled.
 */
final class BacklogTracerSendHook implements SendHook, Ordered {

    private static final Logger LOG = LoggerFactory.getLogger(BacklogTracerSendHook.class);

    private final BacklogTracer tracer;

    BacklogTracerSendHook(BacklogTracer tracer) {
        this.tracer = tracer;
    }

    @Override
    public int getOrder() {
        // outside the hooks that change the outcome, so it sees what the route sees
        return Ordered.HIGHEST;
    }

    @Override
    public long beforeSend(Exchange exchange, Endpoint endpoint) {
        BacklogTracerCalls calls = isExternal(endpoint) ? BacklogTracerCalls.get(exchange) : null;
        if (calls != null) {
            try {
                calls.before(exchange, endpoint, BacklogTracerCalls.dump(exchange, tracer));
            } catch (Exception e) {
                // tracing must not fail the send
                LOG.debug("Error recording the call to {} due to: {}. This exception is ignored.", endpoint,
                        e.getMessage(), e);
            }
        }
        return PROCEED;
    }

    @Override
    public void afterSend(Exchange exchange, Endpoint endpoint) {
        BacklogTracerCalls calls = isExternal(endpoint) ? BacklogTracerCalls.get(exchange) : null;
        if (calls != null) {
            try {
                calls.after(exchange, endpoint, tracer);
            } catch (Exception e) {
                LOG.debug("Error recording the answer of {} due to: {}. This exception is ignored.", endpoint,
                        e.getMessage(), e);
            }
        }
    }

    /** An external system, or the stub of one; the calls that a Kamelet makes are recorded, and not the Kamelet. */
    private static boolean isExternal(Endpoint endpoint) {
        String uri = endpoint.getEndpointUri();
        if (uri == null || uri.startsWith("kamelet:")) {
            return false;
        }
        return endpoint.isRemote() || uri.startsWith("stub:")
                || "StubEndpoint".equals(endpoint.getClass().getSimpleName());
    }
}
