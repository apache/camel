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
package org.apache.camel.component.milo.client;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.component.milo.MiloConstants;
import org.apache.camel.support.DefaultAsyncProducer;
import org.eclipse.milo.opcua.stack.core.types.builtin.ExpandedNodeId;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.structured.CallMethodResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static java.lang.Boolean.TRUE;
import static org.apache.camel.component.milo.MiloConstants.HEADER_NODE_IDS;

public class MiloClientProducer extends DefaultAsyncProducer {

    private static final Logger LOG = LoggerFactory.getLogger(MiloClientProducer.class);

    private MiloClientConnection connection;

    private final ExpandedNodeId nodeId;
    private final ExpandedNodeId methodId;

    private final boolean defaultAwaitWrites;

    public MiloClientProducer(final MiloClientEndpoint endpoint,
                              final boolean defaultAwaitWrites) {
        super(endpoint);

        this.defaultAwaitWrites = defaultAwaitWrites;
        this.nodeId = endpoint.getNodeId();
        this.methodId = endpoint.getMethodId();
    }

    @Override
    public MiloClientEndpoint getEndpoint() {
        return (MiloClientEndpoint) super.getEndpoint();
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        this.connection = getEndpoint().createConnection();
    }

    @Override
    protected void doStop() throws Exception {
        if (null != this.connection) {
            getEndpoint().releaseConnection(connection);
        }
        super.doStop();
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback async) {
        final Message msg = exchange.getIn();
        final Object value = msg.getBody();
        final boolean read = msg.getHeaders().containsKey(HEADER_NODE_IDS);

        if (value == null && !read && this.methodId == null) {
            // a write needs a value, a null body is not written
            exchange.setException(new InvalidPayloadException(
                    exchange, Object.class, msg, "set the body to Variant.NULL_VALUE to write a null value"));
            async.done(true);
            return true;
        }

        final CompletableFuture<?> future;

        if (read) {
            final List<String> nodeIds = msg.getHeader(HEADER_NODE_IDS, List.class);
            final List<ExpandedNodeId> expandedNodeIds
                    = nodeIds.stream().map(String.class::cast).map(ExpandedNodeId::parse).collect(Collectors.toList());
            future = this.connection.readValues(expandedNodeIds);
        } else if (this.methodId == null) {
            future = this.connection.writeValue(this.nodeId, value);
        } else {
            future = this.connection.call(this.nodeId, this.methodId, value);
        }

        final Boolean await = msg.getHeader(MiloConstants.HEADER_AWAIT, this.defaultAwaitWrites, Boolean.class);

        if (read || TRUE.equals(await)) {
            future.whenComplete((result, throwable) -> {
                if (throwable != null) {
                    msg.getExchange().setException(throwable);
                } else {
                    msg.setBody(result);
                }
                async.done(false);
            });
            return false;
        } else {
            // nobody waits for the outcome: the exchange has gone on, so a failure can only be logged
            final String operation = this.methodId == null
                    ? "write to node " + toText(this.nodeId)
                    : "call of method " + toText(this.methodId) + " on node " + toText(this.nodeId);
            future.whenComplete((result, throwable) -> logFailure(operation, result, throwable));
            async.done(true);
            return true;
        }
    }

    private static String toText(final ExpandedNodeId id) {
        return id != null ? id.toParseableString() : null;
    }

    private static void logFailure(final String operation, final Object result, final Throwable throwable) {
        if (throwable != null) {
            LOG.warn("The {} failed and is not awaited: {}", operation, throwable.getMessage(), throwable);
            return;
        }
        StatusCode status = null;
        if (result instanceof StatusCode statusCode) {
            status = statusCode;
        } else if (result instanceof CallMethodResult callMethodResult) {
            status = callMethodResult.getStatusCode();
        }
        if (status != null && status.isBad()) {
            LOG.warn("The {} failed and is not awaited: {}", operation, status);
        }
    }

}
