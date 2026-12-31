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
package org.apache.camel.processor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.Channel;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.processor.errorhandler.NoErrorHandler;
import org.apache.camel.support.AsyncProcessorConverterHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link Pipeline} used as starting point for {@link org.apache.camel.Route}.
 * <p>
 * An exchange can have failed before the first step of the route, such as when the validator of the input type rejects
 * the message, or when the binding of the Rest DSL cannot read the request. Then no step must run: the error handler of
 * the route gets the error here, and not in the first step, as a redelivery there would run the step with the message
 * that was rejected, and some steps (such as doTry) have no error handler. The onCompletion of the route runs for such
 * an exchange as well.
 */
public class RoutePipeline extends Pipeline {

    private static final Logger LOG = LoggerFactory.getLogger(RoutePipeline.class);

    private final List<OnCompletionProcessor> onCompletions = new ArrayList<>();
    private AsyncProcessor errorHandler;

    public RoutePipeline(CamelContext camelContext, Collection<Processor> processors) {
        super(camelContext, processors);
        for (Processor processor : processors) {
            Processor step = processor instanceof Channel channel ? channel.getNextProcessor() : processor;
            if (step instanceof OnCompletionProcessor onCompletion && !onCompletion.isDisabled()) {
                onCompletions.add(onCompletion);
            }
        }
    }

    /**
     * Sets the error handler of the route, which handles an exchange that failed before the first step. It is not set
     * when the route has no error handler.
     */
    public void setErrorHandler(Processor errorHandler) {
        this.errorHandler = errorHandler == null || errorHandler instanceof NoErrorHandler
                ? null : AsyncProcessorConverterHelper.convert(errorHandler);
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        if (exchange.getException() == null) {
            return super.process(exchange, callback);
        }
        if (errorHandler == null) {
            registerOnCompletions(exchange);
            callback.done(true);
            return true;
        }

        // the error handler has no output, as what failed is not a step, so there is nothing to redeliver
        errorHandler.process(exchange, doneSync -> {
            if (PipelineHelper.continueProcessing(exchange, "so not starting the route", LOG)) {
                // onException with continued=true
                super.process(exchange, callback);
            } else {
                registerOnCompletions(exchange);
                callback.done(false);
            }
        });
        return false;
    }

    /**
     * An onCompletion is a step at the start of the route, which only registers what to run when the exchange is done.
     * No step runs for an exchange that failed before the first step, so register them here.
     */
    private void registerOnCompletions(Exchange exchange) {
        for (OnCompletionProcessor onCompletion : onCompletions) {
            onCompletion.process(exchange, doneSync -> {
                // it is always done at once
            });
        }
    }

    @Override
    protected void doBuild() throws Exception {
        super.doBuild();
        ServiceHelper.buildService(errorHandler);
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        ServiceHelper.initService(errorHandler);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        ServiceHelper.startService(errorHandler);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopService(errorHandler);
    }

    @Override
    protected void doShutdown() throws Exception {
        super.doShutdown();
        ServiceHelper.stopAndShutdownServices(errorHandler);
    }

}
