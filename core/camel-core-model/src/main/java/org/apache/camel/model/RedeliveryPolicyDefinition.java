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
package org.apache.camel.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlRootElement;

import org.apache.camel.LoggingLevel;
import org.apache.camel.spi.Metadata;

/**
 * To configure re-delivery for error handling
 */
@Metadata(label = "configuration,errorhandling",
          description = "Configures message redelivery for error handling, including maximum retries, delay patterns, and backoff settings")
@XmlRootElement(name = "redeliveryPolicy")
@XmlAccessorType(XmlAccessType.FIELD)
public class RedeliveryPolicyDefinition extends IdentifiedType implements Cloneable {

    @XmlAttribute
    @Metadata(javaType = "java.lang.Integer",
              description = "Sets the maximum number of redeliveries. Use 0 for no redeliveries, or -1 to redeliver forever.")
    private String maximumRedeliveries;
    @XmlAttribute
    @Metadata(javaType = "java.time.Duration", defaultValue = "1000",
              description = "Sets the initial delay in milliseconds before the first redelivery attempt.")
    private String redeliveryDelay;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Allow asynchronous delayed redelivery. The route, in particular the consumer's component, must support the Asynchronous Routing Engine (e.g. seda).")
    private String asyncDelayedRedelivery;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Double", defaultValue = "2.0",
              description = "Sets the multiplier applied to the previous redelivery delay to compute the next delay when using exponential backoff.")
    private String backOffMultiplier;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Enables exponential backoff, so each subsequent redelivery delay is multiplied by the backOffMultiplier.")
    private String useExponentialBackOff;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Double", defaultValue = "0.15",
              description = "Sets the collision avoidance factor, which adds a random percentage of the delay to avoid thundering herd problems when multiple redeliveries happen simultaneously.")
    private String collisionAvoidanceFactor;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Enables collision avoidance, which adds a random factor to redelivery delays to prevent multiple simultaneous redeliveries from colliding.")
    private String useCollisionAvoidance;
    @XmlAttribute
    @Metadata(javaType = "java.time.Duration", defaultValue = "60000",
              description = "Sets the upper bound on redelivery delay in milliseconds when using exponential backoff, to prevent delays from growing unbounded.")
    private String maximumRedeliveryDelay;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.LoggingLevel", defaultValue = "ERROR",
              enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF",
              description = "Sets the logging level to use when all retries have been exhausted and the message is moved to the dead letter channel or failed.")
    private String retriesExhaustedLogLevel;
    @XmlAttribute
    @Metadata(javaType = "org.apache.camel.LoggingLevel", defaultValue = "DEBUG", enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF",
              description = "Sets the logging level to use when a redelivery attempt is made.")
    private String retryAttemptedLogLevel;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Integer", defaultValue = "1",
              description = "Sets how often to log redelivery attempts. For example, a value of 3 logs every 3rd redelivery attempt.")
    private String retryAttemptedLogInterval;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Whether retry attempts should be logged or not. Can be used to include or reduce verbose logging.")
    private String logRetryAttempted;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Whether stack traces should be logged. Can be used to include or reduce verbose logging.")
    private String logStackTrace;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Whether stack traces should be logged when a retry attempt failed. Can be used to include or reduce verbose logging.")
    private String logRetryStackTrace;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Whether handled exceptions should be logged or not. Can be used to include or reduce verbose logging.")
    private String logHandled;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Whether new exceptions should be logged or not. A new exception is an exception that was thrown while handling a previous exception.")
    private String logNewException;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "Whether continued exceptions should be logged or not. Can be used to include or reduce verbose logging.")
    private String logContinued;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Whether exhausted exceptions should be logged or not. Can be used to include or reduce verbose logging.")
    private String logExhausted;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Whether exhausted exceptions should be logged including message history. Can be used to include or reduce verbose logging.")
    private String logExhaustedMessageHistory;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Whether exhausted message body should be logged including message history. Requires logExhaustedMessageHistory to be enabled.")
    private String logExhaustedMessageBody;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Disables redelivery (same as setting maximum redeliveries to 0).")
    private String disableRedelivery;
    @XmlAttribute
    @Metadata(label = "advanced",
              description = "Sets the delay pattern for redeliveries using a pattern such as '0:1000;5:5000;10:30000' where each entry maps a redelivery count to a delay in milliseconds (e.g. redeliveries 0-4 use 1s delay, 5-9 use 5s, 10+ use 30s).")
    private String delayPattern;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Controls whether to allow redelivery while stopping/shutting down a route that uses error handling.")
    private String allowRedeliveryWhileStopping;
    @XmlAttribute
    @Metadata(label = "advanced",
              description = "Sets the reference of the instance of org.apache.camel.spi.ExchangeFormatter to generate the log message from exchange.")
    private String exchangeFormatterRef;

    @Override
    public String toString() {
        return "RedeliveryPolicy[maximumRedeliveries: " + maximumRedeliveries + "]";
    }

    public RedeliveryPolicyDefinition() {
    }

    protected RedeliveryPolicyDefinition(RedeliveryPolicyDefinition source) {
        this.maximumRedeliveries = source.maximumRedeliveries;
        this.redeliveryDelay = source.redeliveryDelay;
        this.asyncDelayedRedelivery = source.asyncDelayedRedelivery;
        this.backOffMultiplier = source.backOffMultiplier;
        this.useExponentialBackOff = source.useExponentialBackOff;
        this.collisionAvoidanceFactor = source.collisionAvoidanceFactor;
        this.useCollisionAvoidance = source.useCollisionAvoidance;
        this.maximumRedeliveryDelay = source.maximumRedeliveryDelay;
        this.retriesExhaustedLogLevel = source.retriesExhaustedLogLevel;
        this.retryAttemptedLogLevel = source.retryAttemptedLogLevel;
        this.retryAttemptedLogInterval = source.retryAttemptedLogInterval;
        this.logRetryAttempted = source.logRetryAttempted;
        this.logStackTrace = source.logStackTrace;
        this.logRetryStackTrace = source.logRetryStackTrace;
        this.logHandled = source.logHandled;
        this.logNewException = source.logNewException;
        this.logContinued = source.logContinued;
        this.logExhausted = source.logExhausted;
        this.logExhaustedMessageHistory = source.logExhaustedMessageHistory;
        this.logExhaustedMessageBody = source.logExhaustedMessageBody;
        this.disableRedelivery = source.disableRedelivery;
        this.delayPattern = source.delayPattern;
        this.allowRedeliveryWhileStopping = source.allowRedeliveryWhileStopping;
        this.exchangeFormatterRef = source.exchangeFormatterRef;
    }

    @Deprecated
    public RedeliveryPolicyDefinition copy() {
        try {
            return (RedeliveryPolicyDefinition) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeException("Could not clone: " + e, e);
        }
    }

    public RedeliveryPolicyDefinition copyDefinition() {
        return new RedeliveryPolicyDefinition(this);
    }

    // Fluent API
    // -------------------------------------------------------------------------

    /**
     * Allow asynchronous delayed redelivery. The route, in particular the consumer's component, must support the
     * Asynchronous Routing Engine (e.g. seda).
     *
     * @return the builder
     */
    public RedeliveryPolicyDefinition asyncDelayedRedelivery() {
        setAsyncDelayedRedelivery("true");
        return this;
    }

    /**
     * Controls whether to allow redelivery while stopping/shutting down a route that uses error handling.
     *
     * @param  allowRedeliveryWhileStopping <code>true</code> to allow redelivery, <code>false</code> to reject
     *                                      redeliveries
     * @return                              the builder
     */
    public RedeliveryPolicyDefinition allowRedeliveryWhileStopping(boolean allowRedeliveryWhileStopping) {
        return allowRedeliveryWhileStopping(Boolean.toString(allowRedeliveryWhileStopping));
    }

    /**
     * Controls whether to allow redelivery while stopping/shutting down a route that uses error handling.
     *
     * @param  allowRedeliveryWhileStopping <code>true</code> to allow redelivery, <code>false</code> to reject
     *                                      redeliveries
     * @return                              the builder
     */
    public RedeliveryPolicyDefinition allowRedeliveryWhileStopping(String allowRedeliveryWhileStopping) {
        setAllowRedeliveryWhileStopping(allowRedeliveryWhileStopping);
        return this;
    }

    /**
     * Sets the multiplier applied to the previous redelivery delay to compute the next delay when using exponential
     * backoff.
     *
     * @param  backOffMultiplier the back off multiplier
     * @return                   the builder
     */
    public RedeliveryPolicyDefinition backOffMultiplier(double backOffMultiplier) {
        return backOffMultiplier(Double.toString(backOffMultiplier));
    }

    /**
     * Sets the multiplier applied to the previous redelivery delay to compute the next delay when using exponential
     * backoff.
     *
     * @param  backOffMultiplier the back off multiplier
     * @return                   the builder
     */
    public RedeliveryPolicyDefinition backOffMultiplier(String backOffMultiplier) {
        setBackOffMultiplier(backOffMultiplier);
        return this;
    }

    /**
     * Sets the collision avoidance percentage
     *
     * @param  collisionAvoidancePercent the percentage
     * @return                           the builder
     */
    public RedeliveryPolicyDefinition collisionAvoidancePercent(double collisionAvoidancePercent) {
        setCollisionAvoidanceFactor(Double.toString(collisionAvoidancePercent * 0.01d));
        return this;
    }

    /**
     * Sets the collision avoidance factor, which adds a random percentage of the delay to avoid thundering herd
     * problems when multiple redeliveries happen simultaneously.
     *
     * @param  collisionAvoidanceFactor the factor
     * @return                          the builder
     */
    public RedeliveryPolicyDefinition collisionAvoidanceFactor(double collisionAvoidanceFactor) {
        return collisionAvoidanceFactor(Double.toString(collisionAvoidanceFactor));
    }

    /**
     * Sets the collision avoidance factor, which adds a random percentage of the delay to avoid thundering herd
     * problems when multiple redeliveries happen simultaneously.
     *
     * @param  collisionAvoidanceFactor the factor
     * @return                          the builder
     */
    public RedeliveryPolicyDefinition collisionAvoidanceFactor(String collisionAvoidanceFactor) {
        setCollisionAvoidanceFactor(collisionAvoidanceFactor);
        return this;
    }

    /**
     * Sets the initial delay in milliseconds before the first redelivery attempt.
     *
     * @param  delay delay in millis
     * @return       the builder
     */
    public RedeliveryPolicyDefinition redeliveryDelay(long delay) {
        return redeliveryDelay(Long.toString(delay));
    }

    /**
     * Sets the initial delay in milliseconds before the first redelivery attempt.
     *
     * @param  delay delay in millis
     * @return       the builder
     */
    public RedeliveryPolicyDefinition redeliveryDelay(String delay) {
        setRedeliveryDelay(delay);
        return this;
    }

    /**
     * Sets the logging level to use when all retries have been exhausted and the message is moved to the dead letter
     * channel or failed.
     *
     * @param  retriesExhaustedLogLevel the logging level
     * @return                          the builder
     */
    public RedeliveryPolicyDefinition retriesExhaustedLogLevel(LoggingLevel retriesExhaustedLogLevel) {
        return retriesExhaustedLogLevel(retriesExhaustedLogLevel.name());
    }

    /**
     * Sets the logging level to use when all retries have been exhausted and the message is moved to the dead letter
     * channel or failed.
     *
     * @param  retriesExhaustedLogLevel the logging level
     * @return                          the builder
     */
    public RedeliveryPolicyDefinition retriesExhaustedLogLevel(String retriesExhaustedLogLevel) {
        setRetriesExhaustedLogLevel(retriesExhaustedLogLevel);
        return this;
    }

    /**
     * Sets the logging level to use when a redelivery attempt is made.
     *
     * @param  retryAttemptedLogLevel the logging level
     * @return                        the builder
     */
    public RedeliveryPolicyDefinition retryAttemptedLogLevel(LoggingLevel retryAttemptedLogLevel) {
        return retryAttemptedLogLevel(retryAttemptedLogLevel.name());
    }

    /**
     * Sets the logging level to use when a redelivery attempt is made.
     *
     * @param  retryAttemptedLogLevel the logging level
     * @return                        the builder
     */
    public RedeliveryPolicyDefinition retryAttemptedLogLevel(String retryAttemptedLogLevel) {
        setRetryAttemptedLogLevel(retryAttemptedLogLevel);
        return this;
    }

    /**
     * Sets how often to log redelivery attempts. For example, a value of 3 logs every 3rd redelivery attempt.
     *
     * @param  retryAttemptedLogInterval the retry logging interval
     * @return                           the builder
     */
    public RedeliveryPolicyDefinition retryAttemptedLogInterval(String retryAttemptedLogInterval) {
        setRetryAttemptedLogInterval(retryAttemptedLogInterval);
        return this;
    }

    /**
     * Whether stack traces should be logged. Can be used to include or reduce verbose logging.
     *
     * @param  logStackTrace whether stack traces should be logged or not
     * @return               the builder
     */
    public RedeliveryPolicyDefinition logStackTrace(boolean logStackTrace) {
        return logStackTrace(Boolean.toString(logStackTrace));
    }

    /**
     * Whether stack traces should be logged. Can be used to include or reduce verbose logging.
     *
     * @param  logStackTrace whether stack traces should be logged or not
     * @return               the builder
     */
    public RedeliveryPolicyDefinition logStackTrace(String logStackTrace) {
        setLogStackTrace(logStackTrace);
        return this;
    }

    /**
     * Whether stack traces should be logged when a retry attempt failed. Can be used to include or reduce verbose
     * logging.
     *
     * @param  logRetryStackTrace whether stack traces should be logged or not
     * @return                    the builder
     */
    public RedeliveryPolicyDefinition logRetryStackTrace(boolean logRetryStackTrace) {
        return logRetryStackTrace(Boolean.toString(logRetryStackTrace));
    }

    /**
     * Whether stack traces should be logged when a retry attempt failed. Can be used to include or reduce verbose
     * logging.
     *
     * @param  logRetryStackTrace whether stack traces should be logged or not
     * @return                    the builder
     */
    public RedeliveryPolicyDefinition logRetryStackTrace(String logRetryStackTrace) {
        setLogRetryStackTrace(logRetryStackTrace);
        return this;
    }

    /**
     * Whether retry attempts should be logged or not. Can be used to include or reduce verbose logging.
     *
     * @param  logRetryAttempted whether retry attempts should be logged or not
     * @return                   the builder
     */
    public RedeliveryPolicyDefinition logRetryAttempted(boolean logRetryAttempted) {
        return logRetryAttempted(Boolean.toString(logRetryAttempted));
    }

    /**
     * Whether retry attempts should be logged or not. Can be used to include or reduce verbose logging.
     *
     * @param  logRetryAttempted whether retry attempts should be logged or not
     * @return                   the builder
     */
    public RedeliveryPolicyDefinition logRetryAttempted(String logRetryAttempted) {
        setLogRetryAttempted(logRetryAttempted);
        return this;
    }

    /**
     * Whether handled exceptions should be logged or not. Can be used to include or reduce verbose logging.
     *
     * @param  logHandled whether handled exceptions should be logged or not
     * @return            the builder
     */
    public RedeliveryPolicyDefinition logHandled(boolean logHandled) {
        return logHandled(Boolean.toString(logHandled));
    }

    /**
     * Whether handled exceptions should be logged or not. Can be used to include or reduce verbose logging.
     *
     * @param  logHandled whether handled exceptions should be logged or not
     * @return            the builder
     */
    public RedeliveryPolicyDefinition logHandled(String logHandled) {
        setLogHandled(logHandled);
        return this;
    }

    /**
     * Whether new exceptions should be logged or not. A new exception is an exception that was thrown while handling a
     * previous exception.
     *
     * @param  logNewException whether new exceptions should be logged or not
     * @return                 the builder
     */
    public RedeliveryPolicyDefinition logNewException(boolean logNewException) {
        return logNewException(Boolean.toString(logNewException));
    }

    /**
     * Whether new exceptions should be logged or not. A new exception is an exception that was thrown while handling a
     * previous exception.
     *
     * @param  logNewException whether new exceptions should be logged or not
     * @return                 the builder
     */
    public RedeliveryPolicyDefinition logNewException(String logNewException) {
        setLogNewException(logNewException);
        return this;
    }

    /**
     * Whether continued exceptions should be logged or not. Can be used to include or reduce verbose logging.
     *
     * @param  logContinued whether continued exceptions should be logged or not
     * @return              the builder
     */
    public RedeliveryPolicyDefinition logContinued(boolean logContinued) {
        return logContinued(Boolean.toString(logContinued));
    }

    /**
     * Whether continued exceptions should be logged or not. Can be used to include or reduce verbose logging.
     *
     * @param  logContinued whether continued exceptions should be logged or not
     * @return              the builder
     */
    public RedeliveryPolicyDefinition logContinued(String logContinued) {
        setLogContinued(logContinued);
        return this;
    }

    /**
     * Whether exhausted exceptions should be logged or not. Can be used to include or reduce verbose logging.
     *
     * @param  logExhausted whether exhausted exceptions should be logged or not
     * @return              the builder
     */
    public RedeliveryPolicyDefinition logExhausted(boolean logExhausted) {
        return logExhausted(Boolean.toString(logExhausted));
    }

    /**
     * Whether exhausted exceptions should be logged or not. Can be used to include or reduce verbose logging.
     *
     * @param  logExhausted whether exhausted exceptions should be logged or not
     * @return              the builder
     */
    public RedeliveryPolicyDefinition logExhausted(String logExhausted) {
        setLogExhausted(logExhausted);
        return this;
    }

    /**
     * Whether exhausted exceptions should be logged including message history. Can be used to include or reduce verbose
     * logging.
     *
     * @param  logExhaustedMessageHistory whether exhausted exceptions should be logged with message history
     * @return                            the builder
     */
    public RedeliveryPolicyDefinition logExhaustedMessageHistory(boolean logExhaustedMessageHistory) {
        setLogExhaustedMessageHistory(Boolean.toString(logExhaustedMessageHistory));
        return this;
    }

    /**
     * Whether exhausted exceptions should be logged including message history. Can be used to include or reduce verbose
     * logging.
     *
     * @param  logExhaustedMessageHistory whether exhausted exceptions should be logged with message history
     * @return                            the builder
     */
    public RedeliveryPolicyDefinition logExhaustedMessageHistory(String logExhaustedMessageHistory) {
        setLogExhaustedMessageHistory(logExhaustedMessageHistory);
        return this;
    }

    /**
     * Whether exhausted message body should be logged including message history. Requires logExhaustedMessageHistory to
     * be enabled.
     *
     * @param  logExhaustedMessageBody whether exhausted message body should be logged with message history
     * @return                         the builder
     */
    public RedeliveryPolicyDefinition logExhaustedMessageBody(boolean logExhaustedMessageBody) {
        setLogExhaustedMessageBody(Boolean.toString(logExhaustedMessageBody));
        return this;
    }

    /**
     * Whether exhausted message body should be logged including message history. Requires logExhaustedMessageHistory to
     * be enabled.
     *
     * @param  logExhaustedMessageBody whether exhausted message body should be logged with message history
     * @return                         the builder
     */
    public RedeliveryPolicyDefinition logExhaustedMessageBody(String logExhaustedMessageBody) {
        setLogExhaustedMessageBody(logExhaustedMessageBody);
        return this;
    }

    /**
     * Sets the maximum number of redeliveries. Use 0 for no redeliveries, or -1 to redeliver forever.
     *
     * @param  maximumRedeliveries the value
     * @return                     the builder
     */
    public RedeliveryPolicyDefinition maximumRedeliveries(int maximumRedeliveries) {
        return maximumRedeliveries(Integer.toString(maximumRedeliveries));
    }

    /**
     * Sets the maximum number of redeliveries. Use 0 for no redeliveries, or -1 to redeliver forever.
     *
     * @param  maximumRedeliveries the value
     * @return                     the builder
     */
    public RedeliveryPolicyDefinition maximumRedeliveries(String maximumRedeliveries) {
        setMaximumRedeliveries(maximumRedeliveries);
        return this;
    }

    /**
     * Enables collision avoidance, which adds a random factor to redelivery delays to prevent multiple simultaneous
     * redeliveries from colliding.
     *
     * @return the builder
     */
    public RedeliveryPolicyDefinition useCollisionAvoidance() {
        setUseCollisionAvoidance("true");
        return this;
    }

    /**
     * Enables exponential backoff, so each subsequent redelivery delay is multiplied by the backOffMultiplier.
     *
     * @return the builder
     */
    public RedeliveryPolicyDefinition useExponentialBackOff() {
        setUseExponentialBackOff("true");
        return this;
    }

    /**
     * Sets the upper bound on redelivery delay in milliseconds when using exponential backoff, to prevent delays from
     * growing unbounded.
     *
     * @param  maximumRedeliveryDelay the delay in millis
     * @return                        the builder
     */
    public RedeliveryPolicyDefinition maximumRedeliveryDelay(long maximumRedeliveryDelay) {
        return maximumRedeliveryDelay(Long.toString(maximumRedeliveryDelay));
    }

    /**
     * Sets the upper bound on redelivery delay in milliseconds when using exponential backoff, to prevent delays from
     * growing unbounded.
     *
     * @param  maximumRedeliveryDelay the delay in millis
     * @return                        the builder
     */
    public RedeliveryPolicyDefinition maximumRedeliveryDelay(String maximumRedeliveryDelay) {
        setMaximumRedeliveryDelay(maximumRedeliveryDelay);
        return this;
    }

    /**
     * Sets the delay pattern for redeliveries using a pattern such as '0:1000;5:5000;10:30000' where each entry maps a
     * redelivery count to a delay in milliseconds (e.g. redeliveries 0-4 use 1s delay, 5-9 use 5s, 10+ use 30s).
     *
     * @param  delayPattern the delay pattern
     * @return              the builder
     */
    public RedeliveryPolicyDefinition delayPattern(String delayPattern) {
        setDelayPattern(delayPattern);
        return this;
    }

    /**
     * Sets the reference of the instance of org.apache.camel.spi.ExchangeFormatter to generate the log message from
     * exchange.
     *
     * @param  exchangeFormatterRef name of the instance of {@link org.apache.camel.spi.ExchangeFormatter}
     * @return                      the builder
     */
    public RedeliveryPolicyDefinition exchangeFormatterRef(String exchangeFormatterRef) {
        setExchangeFormatterRef(exchangeFormatterRef);
        return this;
    }

    // Properties
    // -------------------------------------------------------------------------

    public String getMaximumRedeliveries() {
        return maximumRedeliveries;
    }

    public void setMaximumRedeliveries(String maximumRedeliveries) {
        this.maximumRedeliveries = maximumRedeliveries;
    }

    public String getRedeliveryDelay() {
        return redeliveryDelay;
    }

    public void setRedeliveryDelay(String redeliveryDelay) {
        this.redeliveryDelay = redeliveryDelay;
    }

    public String getAsyncDelayedRedelivery() {
        return asyncDelayedRedelivery;
    }

    public void setAsyncDelayedRedelivery(String asyncDelayedRedelivery) {
        this.asyncDelayedRedelivery = asyncDelayedRedelivery;
    }

    public String getBackOffMultiplier() {
        return backOffMultiplier;
    }

    public void setBackOffMultiplier(String backOffMultiplier) {
        this.backOffMultiplier = backOffMultiplier;
    }

    public String getUseExponentialBackOff() {
        return useExponentialBackOff;
    }

    public void setUseExponentialBackOff(String useExponentialBackOff) {
        this.useExponentialBackOff = useExponentialBackOff;
    }

    public String getCollisionAvoidanceFactor() {
        return collisionAvoidanceFactor;
    }

    public void setCollisionAvoidanceFactor(String collisionAvoidanceFactor) {
        this.collisionAvoidanceFactor = collisionAvoidanceFactor;
    }

    public String getUseCollisionAvoidance() {
        return useCollisionAvoidance;
    }

    public void setUseCollisionAvoidance(String useCollisionAvoidance) {
        this.useCollisionAvoidance = useCollisionAvoidance;
    }

    public String getMaximumRedeliveryDelay() {
        return maximumRedeliveryDelay;
    }

    public void setMaximumRedeliveryDelay(String maximumRedeliveryDelay) {
        this.maximumRedeliveryDelay = maximumRedeliveryDelay;
    }

    public String getRetriesExhaustedLogLevel() {
        return retriesExhaustedLogLevel;
    }

    public void setRetriesExhaustedLogLevel(String retriesExhaustedLogLevel) {
        this.retriesExhaustedLogLevel = retriesExhaustedLogLevel;
    }

    public String getRetryAttemptedLogLevel() {
        return retryAttemptedLogLevel;
    }

    public void setRetryAttemptedLogLevel(String retryAttemptedLogLevel) {
        this.retryAttemptedLogLevel = retryAttemptedLogLevel;
    }

    public String getRetryAttemptedLogInterval() {
        return retryAttemptedLogInterval;
    }

    public void setRetryAttemptedLogInterval(String retryAttemptedLogInterval) {
        this.retryAttemptedLogInterval = retryAttemptedLogInterval;
    }

    public String getLogRetryAttempted() {
        return logRetryAttempted;
    }

    public void setLogRetryAttempted(String logRetryAttempted) {
        this.logRetryAttempted = logRetryAttempted;
    }

    public String getLogStackTrace() {
        return logStackTrace;
    }

    public void setLogStackTrace(String logStackTrace) {
        this.logStackTrace = logStackTrace;
    }

    public String getLogRetryStackTrace() {
        return logRetryStackTrace;
    }

    public void setLogRetryStackTrace(String logRetryStackTrace) {
        this.logRetryStackTrace = logRetryStackTrace;
    }

    public String getLogHandled() {
        return logHandled;
    }

    public void setLogHandled(String logHandled) {
        this.logHandled = logHandled;
    }

    public String getLogNewException() {
        return logNewException;
    }

    public void setLogNewException(String logNewException) {
        this.logNewException = logNewException;
    }

    public String getLogContinued() {
        return logContinued;
    }

    public void setLogContinued(String logContinued) {
        this.logContinued = logContinued;
    }

    public String getLogExhausted() {
        return logExhausted;
    }

    public void setLogExhausted(String logExhausted) {
        this.logExhausted = logExhausted;
    }

    public String getLogExhaustedMessageHistory() {
        return logExhaustedMessageHistory;
    }

    public void setLogExhaustedMessageHistory(String logExhaustedMessageHistory) {
        this.logExhaustedMessageHistory = logExhaustedMessageHistory;
    }

    public String getLogExhaustedMessageBody() {
        return logExhaustedMessageBody;
    }

    public void setLogExhaustedMessageBody(String logExhaustedMessageBody) {
        this.logExhaustedMessageBody = logExhaustedMessageBody;
    }

    public String getDisableRedelivery() {
        return disableRedelivery;
    }

    public void setDisableRedelivery(String disableRedelivery) {
        this.disableRedelivery = disableRedelivery;
    }

    public String getDelayPattern() {
        return delayPattern;
    }

    public void setDelayPattern(String delayPattern) {
        this.delayPattern = delayPattern;
    }

    public String getAllowRedeliveryWhileStopping() {
        return allowRedeliveryWhileStopping;
    }

    public void setAllowRedeliveryWhileStopping(String allowRedeliveryWhileStopping) {
        this.allowRedeliveryWhileStopping = allowRedeliveryWhileStopping;
    }

    public String getExchangeFormatterRef() {
        return exchangeFormatterRef;
    }

    public void setExchangeFormatterRef(String exchangeFormatterRef) {
        this.exchangeFormatterRef = exchangeFormatterRef;
    }

}
