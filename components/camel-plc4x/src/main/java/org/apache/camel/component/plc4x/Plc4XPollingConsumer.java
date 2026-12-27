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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.support.EventDrivenPollingConsumer;
import org.apache.plc4x.java.api.exceptions.PlcConnectionException;
import org.apache.plc4x.java.api.exceptions.PlcRuntimeException;
import org.apache.plc4x.java.api.messages.PlcReadResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Plc4XPollingConsumer extends EventDrivenPollingConsumer {
    private static final Logger LOGGER = LoggerFactory.getLogger(Plc4XPollingConsumer.class);

    private final Plc4XEndpoint plc4XEndpoint;

    public Plc4XPollingConsumer(Plc4XEndpoint endpoint) {
        super(endpoint);
        this.plc4XEndpoint = endpoint;
    }

    @Override
    public String toString() {
        return "Plc4XPollingConsumer[" + plc4XEndpoint + "]";
    }

    @Override
    public Endpoint getEndpoint() {
        return plc4XEndpoint;
    }

    @Override
    protected void doStart() throws Exception {
        // without autoReconnect a connection that cannot be set up fails the start, as every read would fail
        plc4XEndpoint.setupConnection();
        super.doStart();
    }

    @Override
    public Exchange receive() {
        return doReceive(-1);
    }

    @Override
    public Exchange receiveNoWait() {
        return doReceive(0);
    }

    @Override
    public Exchange receive(long timeout) {
        return doReceive(timeout);
    }

    protected Exchange doReceive(long timeout) {
        Exchange exchange = plc4XEndpoint.createExchange();
        try {
            plc4XEndpoint.reconnectIfNeeded();
            CompletableFuture<? extends PlcReadResponse> future = plc4XEndpoint.buildPlcReadRequest().execute();
            // receive() has no timeout: it waits as long as the other consumers and the producer, not forever
            long wait = timeout >= 0 ? timeout : Plc4XEndpoint.REQUEST_TIMEOUT_MILLIS;
            PlcReadResponse response;
            try {
                response = future.get(wait, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                future.cancel(true);
                if (timeout >= 0) {
                    // nothing received within the timeout of the caller
                    LOGGER.debug("No response from the PLC within {} millis", timeout);
                    return null;
                }
                exchange.setException(
                        new TimeoutException("No response to the read of the tags within " + wait + " millis"));
                return exchange;
            } catch (InterruptedException e) {
                future.cancel(true);
                throw e;
            }

            exchange.getIn().setBody(Plc4XEndpoint.tagValues(response));
        } catch (ExecutionException e) {
            // the read failed: fail the exchange instead of answering an empty result
            exchange.setException(e.getCause() != null ? e.getCause() : e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            exchange.setException(e);
        } catch (PlcConnectionException | PlcRuntimeException e) {
            // such as a tag that the PLC does not have, which fails when its value is taken from the response
            exchange.setException(e);
        }
        return exchange;
    }

}
