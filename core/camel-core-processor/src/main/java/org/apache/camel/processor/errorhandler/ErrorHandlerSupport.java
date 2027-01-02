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
package org.apache.camel.processor.errorhandler;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.processor.OnCompletionProcessor;
import org.apache.camel.spi.ErrorHandler;
import org.apache.camel.spi.WrapAwareProcessor;
import org.apache.camel.support.ChildServiceSupport;
import org.apache.camel.support.processor.DefaultExchangeFormatter;
import org.apache.camel.support.processor.DelegateAsyncProcessor;
import org.apache.camel.util.ObjectHelper;

/**
 * Support class for {@link ErrorHandler} implementations.
 */
public abstract class ErrorHandlerSupport extends ChildServiceSupport implements ErrorHandler {

    // optimize to use a shared instance
    protected static final DefaultExchangeFormatter DEFAULT_EXCHANGE_FORMATTER = new DefaultExchangeFormatter();
    static {
        DEFAULT_EXCHANGE_FORMATTER.setShowExchangeId(true);
        DEFAULT_EXCHANGE_FORMATTER.setMultiline(true);
        DEFAULT_EXCHANGE_FORMATTER.setShowHeaders(true);
        DEFAULT_EXCHANGE_FORMATTER.setStyle(DefaultExchangeFormatter.OutputStyle.Fixed);
    }
    // optimize to use a shared instance
    protected ExceptionPolicyStrategy exceptionPolicy = DefaultExceptionPolicyStrategy.INSTANCE;
    protected Map<ExceptionPolicyKey, ExceptionPolicy> exceptionPolicies;

    /**
     * The onCompletion that the output is, also when it is wrapped (such as by an interceptor), or null.
     */
    protected static OnCompletionProcessor findOnCompletion(Processor output) {
        Processor target = output;
        while (target != null && !(target instanceof OnCompletionProcessor)) {
            if (target instanceof WrapAwareProcessor wrap) {
                target = wrap.getWrapped();
            } else if (target instanceof DelegateAsyncProcessor delegate) {
                target = delegate.getProcessor();
            } else {
                target = null;
            }
        }
        return (OnCompletionProcessor) target;
    }

    public void addErrorHandler(Processor errorHandler) {
        addChildService(errorHandler);
    }

    public void addExceptionPolicy(ExceptionPolicyKey key, ExceptionPolicy policy) {
        if (exceptionPolicies == null) {
            exceptionPolicies = new LinkedHashMap<>();
        }
        exceptionPolicies.put(key, policy);
    }

    /**
     * Attempts to find the best suited {@link ExceptionPolicy} to be used for handling the given thrown exception.
     *
     * @param  exchange  the exchange
     * @param  exception the exception that was thrown
     * @return           the best exception type to handle this exception, <code>null</code> if none found.
     */
    protected ExceptionPolicy getExceptionPolicy(Exchange exchange, Throwable exception) {
        if (exceptionPolicy == null) {
            throw new IllegalStateException("The exception policy has not been set");
        }
        if (exceptionPolicies == null) {
            return null;
        }
        Set<ExceptionPolicyKey> keys = exceptionPolicies.keySet();
        // a VirtualMachineError is only matched by an onException that names it or a supertype, as a Java catch
        // (CAMEL-27515): not by onException(Exception.class), which would match the CamelExecutionException it is
        // wrapped in, nor through the causes of the error
        VirtualMachineError fatal = ObjectHelper.getVirtualMachineError(exception);
        if (fatal != null) {
            keys = new LinkedHashSet<>();
            for (ExceptionPolicyKey candidate : exceptionPolicies.keySet()) {
                if (candidate.getExceptionClass() != null && candidate.getExceptionClass().isInstance(fatal)) {
                    keys.add(candidate);
                }
            }
            if (keys.isEmpty()) {
                return null;
            }
            exception = fatal;
        }
        ExceptionPolicyKey key = exceptionPolicy.getExceptionPolicy(keys, exchange, exception);
        return key != null ? exceptionPolicies.get(key) : null;
    }

    /**
     * Whether this error handler supports transacted exchanges or not.
     */
    public abstract boolean supportTransacted();

    /**
     * Whether this error handler handles exhausted errors by moving the exchange to a dead letter channel.
     */
    public boolean isDeadLetterChannel() {
        return false;
    }

    /**
     * Gets the output
     */
    public abstract Processor getOutput();

    /**
     * Clones the current error handler and changes the output
     */
    public abstract ErrorHandler clone(Processor output);

}
