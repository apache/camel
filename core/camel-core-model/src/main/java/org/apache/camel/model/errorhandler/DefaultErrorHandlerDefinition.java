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
package org.apache.camel.model.errorhandler;

import java.util.concurrent.ScheduledExecutorService;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.Expression;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.model.RedeliveryPolicyDefinition;
import org.apache.camel.processor.errorhandler.DefaultErrorHandler;
import org.apache.camel.processor.errorhandler.RedeliveryPolicy;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.ExpressionToPredicateAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The default error handler.
 */
@Metadata(label = "configuration,error,errorhandling",
          description = "The default error handler that supports redelivery with configurable retry policies and delay patterns")
@XmlRootElement(name = "defaultErrorHandler")
@XmlAccessorType(XmlAccessType.FIELD)
public class DefaultErrorHandlerDefinition extends BaseErrorHandlerDefinition {

    @XmlTransient
    private CamelLogger loggerBean;
    @XmlTransient
    private Processor onRedeliveryProcessor;
    @XmlTransient
    private Processor onPrepareFailureProcessor;
    @XmlTransient
    private Processor onExceptionOccurredProcessor;
    @XmlTransient
    private ScheduledExecutorService executorServiceBean;
    @XmlTransient
    private Predicate retryWhilePredicate;

    // commonly used should be first
    @XmlElement
    @Metadata(description = "The redelivery settings for configuring retry attempts and delays when message processing fails.")
    private RedeliveryPolicyDefinition redeliveryPolicy;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "If enabled, uses the original input message (body and headers) when the exchange is moved"
                            + " to the dead letter queue after all redelivery attempts have been exhausted."
                            + " Cannot be used together with useOriginalBody.")
    private String useOriginalMessage;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "If enabled, uses the original input message body (but not headers) when the exchange is moved"
                            + " to the dead letter queue after all redelivery attempts have been exhausted."
                            + " This allows enriching the message with custom headers while keeping the original body."
                            + " Cannot be used together with useOriginalMessage.")
    private String useOriginalBody;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.processor.errorhandler.RedeliveryPolicy",
              description = "Sets a reference to a redelivery policy to lookup in the registry to be used.")
    private String redeliveryPolicyRef;
    @XmlAttribute
    @Metadata(label = "advanced",
              description = "Sets a reference to a logger to use for logging error handler activity.")
    private String loggerRef;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.LoggingLevel", defaultValue = "ERROR",
              enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF",
              description = "The logging level to use when logging caught exceptions.")
    private String level;
    @XmlAttribute
    @Metadata(label = "advanced",
              description = "Name of the logger to use by the error handler.")
    private String logName;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.Processor",
              description = "Sets a reference to a processor that is invoked before each redelivery attempt."
                            + " Can be used to change the exchange before it is redelivered.")
    private String onRedeliveryRef;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.Processor",
              description = "Sets a reference to a processor that is invoked just after an exception occurred."
                            + " Can be used to perform custom logging. Any exception thrown from this processor is ignored.")
    private String onExceptionOccurredRef;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.Processor",
              description = "Sets a reference to a processor to prepare the exchange before handled by the failure"
                            + " processor or dead letter channel. This allows for example to enrich the message before"
                            + " sending to a dead letter queue.")
    private String onPrepareFailureRef;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.Processor",
              description = "Sets a reference to a retry while predicate."
                            + " Redelivery continues as long as the predicate evaluates to true.")
    private String retryWhileRef;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.util.concurrent.ScheduledExecutorService",
              description = "Sets a reference to a thread pool to be used for asynchronous redelivery.")
    private String executorServiceRef;

    public DefaultErrorHandlerDefinition() {
    }

    protected DefaultErrorHandlerDefinition(DefaultErrorHandlerDefinition source) {
        this.loggerBean = source.loggerBean;
        this.onRedeliveryProcessor = source.onRedeliveryProcessor;
        this.onPrepareFailureProcessor = source.onPrepareFailureProcessor;
        this.onExceptionOccurredProcessor = source.onExceptionOccurredProcessor;
        this.executorServiceBean = source.executorServiceBean;
        this.retryWhilePredicate = source.retryWhilePredicate;
        this.redeliveryPolicy = source.redeliveryPolicy;
        this.useOriginalMessage = source.useOriginalMessage;
        this.useOriginalBody = source.useOriginalBody;
        this.redeliveryPolicyRef = source.redeliveryPolicyRef;
        this.loggerRef = source.loggerRef;
        this.level = source.level;
        this.logName = source.logName;
        this.onRedeliveryRef = source.onRedeliveryRef;
        this.onExceptionOccurredRef = source.onExceptionOccurredRef;
        this.onPrepareFailureRef = source.onPrepareFailureRef;
        this.retryWhileRef = source.retryWhileRef;
        this.executorServiceRef = source.executorServiceRef;
    }

    @Override
    public DefaultErrorHandlerDefinition copyDefinition() {
        return new DefaultErrorHandlerDefinition(this);
    }

    @Override
    public boolean supportTransacted() {
        return false;
    }

    @Override
    public ErrorHandlerFactory cloneBuilder() {
        DefaultErrorHandlerDefinition answer = new DefaultErrorHandlerDefinition();
        cloneBuilder(answer);
        return answer;
    }

    protected void cloneBuilder(DefaultErrorHandlerDefinition other) {
        other.setExecutorServiceBean(getExecutorServiceBean());
        other.setExecutorServiceRef(getExecutorServiceRef());
        other.setLevel(getLevel());
        other.setLogName(getLogName());
        other.setLoggerBean(getLoggerBean());
        other.setLoggerRef(getLoggerRef());
        other.setOnExceptionOccurredProcessor(getOnExceptionOccurredProcessor());
        other.setOnExceptionOccurredRef(getOnExceptionOccurredRef());
        other.setOnPrepareFailureProcessor(getOnPrepareFailureProcessor());
        other.setOnPrepareFailureRef(getOnPrepareFailureRef());
        other.setOnRedeliveryProcessor(getOnRedeliveryProcessor());
        other.setOnRedeliveryRef(getOnRedeliveryRef());
        other.setRedeliveryPolicyRef(getRedeliveryPolicyRef());
        other.setRetryWhilePredicate(getRetryWhilePredicate());
        other.setRetryWhileRef(getRetryWhileRef());
        other.setUseOriginalBody(getUseOriginalBody());
        other.setUseOriginalMessage(getUseOriginalMessage());
        if (hasRedeliveryPolicy()) {
            other.setRedeliveryPolicy(getRedeliveryPolicy().copy());
        }
    }

    protected RedeliveryPolicyDefinition createRedeliveryPolicy() {
        return new RedeliveryPolicyDefinition();
    }

    public String getLoggerRef() {
        return loggerRef;
    }

    public void setLoggerRef(String loggerRef) {
        this.loggerRef = loggerRef;
    }

    public CamelLogger getLoggerBean() {
        return loggerBean;
    }

    public void setLoggerBean(CamelLogger loggerBean) {
        this.loggerBean = loggerBean;
    }

    public String getLevel() {
        return level;
    }

    public void setLevel(String level) {
        this.level = level;
    }

    public String getLogName() {
        return logName;
    }

    public void setLogName(String logName) {
        this.logName = logName;
    }

    public String getUseOriginalMessage() {
        return useOriginalMessage;
    }

    public void setUseOriginalMessage(String useOriginalMessage) {
        this.useOriginalMessage = useOriginalMessage;
    }

    public String getUseOriginalBody() {
        return useOriginalBody;
    }

    public void setUseOriginalBody(String useOriginalBody) {
        this.useOriginalBody = useOriginalBody;
    }

    public String getOnRedeliveryRef() {
        return onRedeliveryRef;
    }

    public void setOnRedeliveryRef(String onRedeliveryRef) {
        this.onRedeliveryRef = onRedeliveryRef;
    }

    public Processor getOnRedeliveryProcessor() {
        return onRedeliveryProcessor;
    }

    public void setOnRedeliveryProcessor(Processor onRedeliveryProcessor) {
        this.onRedeliveryProcessor = onRedeliveryProcessor;
    }

    public String getOnExceptionOccurredRef() {
        return onExceptionOccurredRef;
    }

    public void setOnExceptionOccurredRef(String onExceptionOccurredRef) {
        this.onExceptionOccurredRef = onExceptionOccurredRef;
    }

    public Processor getOnExceptionOccurredProcessor() {
        return onExceptionOccurredProcessor;
    }

    public void setOnExceptionOccurredProcessor(Processor onExceptionOccurredProcessor) {
        this.onExceptionOccurredProcessor = onExceptionOccurredProcessor;
    }

    public String getOnPrepareFailureRef() {
        return onPrepareFailureRef;
    }

    public void setOnPrepareFailureRef(String onPrepareFailureRef) {
        this.onPrepareFailureRef = onPrepareFailureRef;
    }

    public Processor getOnPrepareFailureProcessor() {
        return onPrepareFailureProcessor;
    }

    public void setOnPrepareFailureProcessor(Processor onPrepareFailureProcessor) {
        this.onPrepareFailureProcessor = onPrepareFailureProcessor;
    }

    public String getRetryWhileRef() {
        return retryWhileRef;
    }

    public void setRetryWhileRef(String retryWhileRef) {
        this.retryWhileRef = retryWhileRef;
    }

    public String getRedeliveryPolicyRef() {
        return redeliveryPolicyRef;
    }

    public void setRedeliveryPolicyRef(String redeliveryPolicyRef) {
        this.redeliveryPolicyRef = redeliveryPolicyRef;
    }

    public String getExecutorServiceRef() {
        return executorServiceRef;
    }

    public void setExecutorServiceRef(String executorServiceRef) {
        this.executorServiceRef = executorServiceRef;
    }

    public ScheduledExecutorService getExecutorServiceBean() {
        return executorServiceBean;
    }

    public void setExecutorServiceBean(ScheduledExecutorService executorServiceBean) {
        this.executorServiceBean = executorServiceBean;
    }

    public Predicate getRetryWhilePredicate() {
        return retryWhilePredicate;
    }

    public void setRetryWhilePredicate(Predicate retryWhilePredicate) {
        this.retryWhilePredicate = retryWhilePredicate;
    }

    public RedeliveryPolicyDefinition getRedeliveryPolicy() {
        if (redeliveryPolicy == null) {
            redeliveryPolicy = createRedeliveryPolicy();
        }
        return redeliveryPolicy;
    }

    public boolean hasRedeliveryPolicy() {
        return redeliveryPolicy != null;
    }

    public void setRedeliveryPolicy(RedeliveryPolicyDefinition redeliveryPolicy) {
        this.redeliveryPolicy = redeliveryPolicy;
    }

    // Builder methods
    // -------------------------------------------------------------------------
    public DefaultErrorHandlerDefinition backOffMultiplier(double backOffMultiplier) {
        getRedeliveryPolicy().backOffMultiplier(backOffMultiplier);
        return this;
    }

    public DefaultErrorHandlerDefinition collisionAvoidancePercent(double collisionAvoidancePercent) {
        getRedeliveryPolicy().collisionAvoidancePercent(collisionAvoidancePercent);
        return this;
    }

    public DefaultErrorHandlerDefinition redeliveryDelay(long delay) {
        getRedeliveryPolicy().redeliveryDelay(delay);
        return this;
    }

    public DefaultErrorHandlerDefinition delayPattern(String delayPattern) {
        getRedeliveryPolicy().delayPattern(delayPattern);
        return this;
    }

    public DefaultErrorHandlerDefinition maximumRedeliveries(int maximumRedeliveries) {
        getRedeliveryPolicy().maximumRedeliveries(maximumRedeliveries);
        return this;
    }

    public DefaultErrorHandlerDefinition disableRedelivery() {
        getRedeliveryPolicy().maximumRedeliveries(0);
        return this;
    }

    public DefaultErrorHandlerDefinition maximumRedeliveryDelay(long maximumRedeliveryDelay) {
        getRedeliveryPolicy().maximumRedeliveryDelay(maximumRedeliveryDelay);
        return this;
    }

    public DefaultErrorHandlerDefinition useCollisionAvoidance() {
        getRedeliveryPolicy().useCollisionAvoidance();
        return this;
    }

    public DefaultErrorHandlerDefinition useExponentialBackOff() {
        getRedeliveryPolicy().useExponentialBackOff();
        return this;
    }

    public DefaultErrorHandlerDefinition retriesExhaustedLogLevel(LoggingLevel retriesExhaustedLogLevel) {
        getRedeliveryPolicy().setRetriesExhaustedLogLevel(retriesExhaustedLogLevel.name());
        return this;
    }

    public DefaultErrorHandlerDefinition retryAttemptedLogLevel(LoggingLevel retryAttemptedLogLevel) {
        getRedeliveryPolicy().setRetryAttemptedLogLevel(retryAttemptedLogLevel.name());
        return this;
    }

    public DefaultErrorHandlerDefinition retryAttemptedLogInterval(int retryAttemptedLogInterval) {
        getRedeliveryPolicy().setRetryAttemptedLogInterval(String.valueOf(retryAttemptedLogInterval));
        return this;
    }

    public DefaultErrorHandlerDefinition logStackTrace(boolean logStackTrace) {
        getRedeliveryPolicy().setLogStackTrace(logStackTrace ? "true" : "false");
        return this;
    }

    public DefaultErrorHandlerDefinition logRetryStackTrace(boolean logRetryStackTrace) {
        getRedeliveryPolicy().setLogRetryStackTrace(logRetryStackTrace ? "true" : "false");
        return this;
    }

    public DefaultErrorHandlerDefinition logHandled(boolean logHandled) {
        getRedeliveryPolicy().setLogHandled(logHandled ? "true" : "false");
        return this;
    }

    public DefaultErrorHandlerDefinition logNewException(boolean logNewException) {
        getRedeliveryPolicy().setLogNewException(logNewException ? "true" : "false");
        return this;
    }

    public DefaultErrorHandlerDefinition logExhausted(boolean logExhausted) {
        getRedeliveryPolicy().setLogExhausted(logExhausted ? "true" : "false");
        return this;
    }

    public DefaultErrorHandlerDefinition logRetryAttempted(boolean logRetryAttempted) {
        getRedeliveryPolicy().setLogRetryAttempted(logRetryAttempted ? "true" : "false");
        return this;
    }

    public DefaultErrorHandlerDefinition logExhaustedMessageHistory(boolean logExhaustedMessageHistory) {
        getRedeliveryPolicy().setLogExhaustedMessageHistory(logExhaustedMessageHistory ? "true" : "false");
        return this;
    }

    public DefaultErrorHandlerDefinition logExhaustedMessageBody(boolean logExhaustedMessageBody) {
        getRedeliveryPolicy().setLogExhaustedMessageBody(logExhaustedMessageBody ? "true" : "false");
        return this;
    }

    public DefaultErrorHandlerDefinition exchangeFormatterRef(String exchangeFormatterRef) {
        getRedeliveryPolicy().setExchangeFormatterRef(exchangeFormatterRef);
        return this;
    }

    /**
     * Will allow asynchronous delayed redeliveries. The route, in particular the consumer's component, must support the
     * Asynchronous Routing Engine (e.g. seda)
     *
     * @see    RedeliveryPolicy#setAsyncDelayedRedelivery(boolean)
     * @return the builder
     */
    public DefaultErrorHandlerDefinition asyncDelayedRedelivery() {
        getRedeliveryPolicy().setAsyncDelayedRedelivery("true");
        return this;
    }

    /**
     * Controls whether to allow redelivery while stopping/shutting down a route that uses error handling.
     *
     * @param  allowRedeliveryWhileStopping <code>true</code> to allow redelivery, <code>false</code> to reject
     *                                      redeliveries
     * @return                              the builder
     */
    public DefaultErrorHandlerDefinition allowRedeliveryWhileStopping(boolean allowRedeliveryWhileStopping) {
        getRedeliveryPolicy().setAllowRedeliveryWhileStopping(allowRedeliveryWhileStopping ? "true" : "false");
        return this;
    }

    /**
     * Sets the thread pool to be used for redelivery.
     *
     * @param  executorService the scheduled thread pool to use
     * @return                 the builder.
     */
    public DefaultErrorHandlerDefinition executorService(ScheduledExecutorService executorService) {
        setExecutorServiceBean(executorService);
        return this;
    }

    /**
     * Sets a reference to a thread pool to be used for asynchronous redelivery.
     *
     * @param  ref reference to a scheduled thread pool
     * @return     the builder.
     */
    public DefaultErrorHandlerDefinition executorServiceRef(String ref) {
        setExecutorServiceRef(ref);
        return this;
    }

    /**
     * Sets the logger used for caught exceptions
     *
     * @param  logger the logger
     * @return        the builder
     */
    public DefaultErrorHandlerDefinition logger(CamelLogger logger) {
        setLoggerBean(logger);
        return this;
    }

    /**
     * Sets the logging level of exceptions caught
     *
     * @param  level the logging level
     * @return       the builder
     */
    public DefaultErrorHandlerDefinition loggingLevel(String level) {
        setLevel(level);
        return this;
    }

    /**
     * Sets the logging level of exceptions caught
     *
     * @param  level the logging level
     * @return       the builder
     */
    public DefaultErrorHandlerDefinition loggingLevel(LoggingLevel level) {
        setLevel(level.name());
        return this;
    }

    /**
     * Sets the log used for caught exceptions
     *
     * @param  log the logger
     * @return     the builder
     */
    public DefaultErrorHandlerDefinition log(Logger log) {
        if (loggerBean == null) {
            loggerBean = new CamelLogger(LoggerFactory.getLogger(DefaultErrorHandler.class), LoggingLevel.ERROR);
        }
        loggerBean.setLog(log);
        return this;
    }

    /**
     * Sets the log used for caught exceptions
     *
     * @param  log the log name
     * @return     the builder
     */
    public DefaultErrorHandlerDefinition log(String log) {
        return log(LoggerFactory.getLogger(log));
    }

    /**
     * Sets the log used for caught exceptions
     *
     * @param  log the log class
     * @return     the builder
     */
    public DefaultErrorHandlerDefinition log(Class<?> log) {
        return log(LoggerFactory.getLogger(log));
    }

    /**
     * Sets a processor that should be processed <b>before</b> a redelivery attempt.
     * <p>
     * Can be used to change the {@link org.apache.camel.Exchange} <b>before</b> it's being redelivered.
     *
     * @param  processor the processor
     * @return           the builder
     */
    public DefaultErrorHandlerDefinition onRedelivery(Processor processor) {
        setOnRedeliveryProcessor(processor);
        return this;
    }

    /**
     * Sets a reference to a processor that is invoked before each redelivery attempt. Can be used to change the
     * exchange before it is redelivered.
     *
     * @param  onRedeliveryRef the processor's reference
     * @return                 the builder
     * @see                    #onRedelivery(Processor)
     */
    public DefaultErrorHandlerDefinition onRedeliveryRef(String onRedeliveryRef) {
        setOnRedeliveryRef(onRedeliveryRef);
        return this;
    }

    /**
     * Sets the retry while expression.
     * <p>
     * Will continue retrying until expression evaluates to <code>false</code>.
     *
     * @param  retryWhile expression that determines when to stop retrying
     * @return            the builder
     */
    public DefaultErrorHandlerDefinition retryWhile(Expression retryWhile) {
        setRetryWhilePredicate(ExpressionToPredicateAdapter.toPredicate(retryWhile));
        return this;
    }

    public DefaultErrorHandlerDefinition retryWhileRef(String retryWhileRef) {
        setRetryWhileRef(retryWhileRef);
        return this;
    }

    /**
     * If enabled, uses the original input message (body and headers) when the exchange is moved to the dead letter
     * queue after all redelivery attempts have been exhausted. Cannot be used together with useOriginalBody.
     *
     * @return the builder
     * @see    #useOriginalBody()
     */
    public DefaultErrorHandlerDefinition useOriginalMessage() {
        setUseOriginalMessage("true");
        return this;
    }

    /**
     * If enabled, uses the original input message body (but not headers) when the exchange is moved to the dead letter
     * queue after all redelivery attempts have been exhausted. This allows enriching the message with custom headers
     * while keeping the original body. Cannot be used together with useOriginalMessage.
     *
     * @return the builder
     * @see    #useOriginalMessage()
     */
    public DefaultErrorHandlerDefinition useOriginalBody() {
        setUseOriginalBody("true");
        return this;
    }

    /**
     * Sets a custom {@link org.apache.camel.Processor} to prepare the {@link org.apache.camel.Exchange} before handled
     * by the failure processor / dead letter channel. This allows for example to enrich the message before sending to a
     * dead letter queue.
     *
     * @param  processor the processor
     * @return           the builder
     */
    public DefaultErrorHandlerDefinition onPrepareFailure(Processor processor) {
        setOnPrepareFailureProcessor(processor);
        return this;
    }

    /**
     * Sets a reference to a processor to prepare the exchange before handled by the failure processor or dead letter
     * channel. This allows for example to enrich the message before sending to a dead letter queue.
     *
     * @param  onPrepareFailureRef the processor's reference
     * @return                     the builder
     * @see                        #onPrepareFailure(Processor)
     */
    public DefaultErrorHandlerDefinition onPrepareFailureRef(String onPrepareFailureRef) {
        setOnPrepareFailureRef(onPrepareFailureRef);
        return this;
    }

    /**
     * Sets a custom {@link org.apache.camel.Processor} to process the {@link org.apache.camel.Exchange} just after an
     * exception was thrown. This allows to execute the processor at the same time the exception was thrown.
     * <p>
     * Important: Any exception thrown from this processor will be ignored.
     *
     * @param  processor the processor
     * @return           the builder
     */
    public DefaultErrorHandlerDefinition onExceptionOccurred(Processor processor) {
        setOnExceptionOccurredProcessor(processor);
        return this;
    }

    /**
     * Sets a reference to a processor that is invoked just after an exception occurred. Can be used to perform custom
     * logging. Any exception thrown from this processor is ignored.
     *
     * @param  onExceptionOccurredRef the processor's reference
     * @return                        the builder
     * @see                           #onExceptionOccurred(Processor)
     */
    public DefaultErrorHandlerDefinition onExceptionOccurredRef(String onExceptionOccurredRef) {
        setOnExceptionOccurredRef(onExceptionOccurredRef);
        return this;
    }

    /**
     * Sets a reference to a redelivery policy to lookup in the registry to be used.
     *
     * @param  redeliveryPolicyRef the redelivrey policy reference
     * @return                     the builder
     */
    public DefaultErrorHandlerDefinition redeliveryPolicyRef(String redeliveryPolicyRef) {
        setRedeliveryPolicyRef(redeliveryPolicyRef);
        return this;
    }

}
