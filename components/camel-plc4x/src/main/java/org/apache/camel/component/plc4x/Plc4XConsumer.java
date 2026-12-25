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
package org.apache.camel.component.plc4x;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.support.DefaultConsumer;
import org.apache.plc4x.java.api.messages.PlcReadRequest;
import org.apache.plc4x.java.api.messages.PlcReadResponse;

public class Plc4XConsumer extends DefaultConsumer {
    private final Plc4XEndpoint plc4XEndpoint;

    private ScheduledExecutorService executorService;
    private ScheduledFuture<?> future;

    public Plc4XConsumer(Plc4XEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.plc4XEndpoint = endpoint;
    }

    @Override
    public String toString() {
        return "Plc4XConsumer[" + plc4XEndpoint + "]";
    }

    @Override
    public Endpoint getEndpoint() {
        return plc4XEndpoint;
    }

    @Override
    protected void doStart() throws Exception {
        // without autoReconnect a connection that cannot be set up fails the start, as the one read would never be done
        plc4XEndpoint.setupConnection();
        super.doStart();
        executorService = getEndpoint().getCamelContext().getExecutorServiceManager()
                .newSingleThreadScheduledExecutor(this, "Plc4XConsumer");
        future = executorService.schedule(this::readOnce, 500, TimeUnit.MILLISECONDS);
    }

    /**
     * Reads the tags once and sends them as one message; a read that fails or does not complete in time is reported to
     * the exception handler, as is a message that fails.
     */
    private void readOnce() {
        Map<String, Object> tags;
        try {
            tags = read();
        } catch (InterruptedException e) {
            // the consumer is stopping
            Thread.currentThread().interrupt();
            return;
        } catch (Exception e) {
            if (isRunAllowed()) {
                getExceptionHandler().handleException("Failed reading the tags of endpoint: " + getEndpoint(), e);
            }
            return;
        }
        if (!isRunAllowed()) {
            // the consumer stopped while the read was in progress
            return;
        }
        Exchange exchange = createExchange(false);
        exchange.getIn().setBody(tags);
        try {
            getProcessor().process(exchange);
        } catch (Exception e) {
            exchange.setException(e);
        } finally {
            if (exchange.getException() != null) {
                getExceptionHandler().handleException("Error processing exchange", exchange, exchange.getException());
            }
            releaseExchange(exchange, false);
        }
    }

    private Map<String, Object> read() throws Exception {
        plc4XEndpoint.reconnectIfNeeded();
        PlcReadRequest request = plc4XEndpoint.buildPlcReadRequest();
        CompletableFuture<? extends PlcReadResponse> response = request.execute();
        try {
            // fails for a tag that could not be read
            return Plc4XEndpoint.tagValues(response.get(Plc4XEndpoint.REQUEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS));
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        } catch (TimeoutException e) {
            response.cancel(true);
            throw new TimeoutException(
                    "No response to the read of the tags within " + Plc4XEndpoint.REQUEST_TIMEOUT_MILLIS + " millis");
        }
    }

    @Override
    protected void doStop() throws Exception {
        // First stop the polling process
        if (future != null) {
            future.cancel(true);
            future = null;
        }
        if (executorService != null) {
            getEndpoint().getCamelContext().getExecutorServiceManager().shutdownNow(executorService);
            executorService = null;
        }
        super.doStop();
    }

}
