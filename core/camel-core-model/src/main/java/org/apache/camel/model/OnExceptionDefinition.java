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

import java.util.ArrayList;
import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlElementRef;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.Expression;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.model.language.ConstantExpression;
import org.apache.camel.spi.AsPredicate;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DslArg;
import org.apache.camel.util.ObjectHelper;

/**
 * Route to be executed when an exception is thrown
 */
@Metadata(label = "error,errorhandling",
          description = "Defines exception handling for specific exception types, with options for redelivery, logging, and routing to error endpoints")
@XmlRootElement(name = "onException")
@XmlAccessorType(XmlAccessType.FIELD)
public class OnExceptionDefinition extends OutputDefinition<OnExceptionDefinition> {

    @XmlTransient
    private Predicate handledPolicy;
    @XmlTransient
    private Predicate continuedPolicy;
    @XmlTransient
    private Predicate retryWhilePolicy;
    @XmlTransient
    private Processor onRedelivery;
    @XmlTransient
    private Processor onExceptionOccurred;
    @XmlTransient
    private boolean routeScoped = true;

    @XmlElement(name = "exception", required = true)
    @DslArg(renderType = "classList")
    @Metadata(description = "A list of exception class names to catch and handle.")
    private List<String> exceptions = new ArrayList<>();
    @Metadata(description = "To use an expression to only trigger this in specific situations")
    @XmlElement
    @AsPredicate
    private OnWhenDefinition onWhen;
    @XmlElement(name = "retryWhile")
    @AsPredicate
    @Metadata(label = "advanced",
              description = "Sets a predicate to control whether redelivery should continue."
                            + " Redelivery continues as long as the predicate evaluates to true.")
    private ExpressionSubElementDefinition retryWhile;
    @XmlElement(name = "redeliveryPolicy")
    @Metadata(description = "Configures redelivery options such as maximum redeliveries, delays, and logging behavior.")
    private RedeliveryPolicyDefinition redeliveryPolicyType;
    @XmlAttribute(name = "redeliveryPolicyRef")
    @Metadata(label = "advanced",
              description = "Sets a reference to a redelivery policy to lookup in the registry to be used.")
    private String redeliveryPolicyRef;
    @XmlElement(name = "handled")
    @AsPredicate
    @Metadata(description = "When handled is set to true, the exception is suppressed and not sent back to the caller."
                            + " The original route stops at the point of failure and only the steps in this onException block execute."
                            + " The response returned to the caller is whatever this onException block produces."
                            + " Use continued instead if you want to resume the original route from the point of failure.")
    private ExpressionSubElementDefinition handled;
    @XmlElement(name = "continued")
    @AsPredicate
    @Metadata(label = "advanced",
              description = "When continued is set to true, the exception is handled and routing continues from the point of failure."
                            + " Unlike handled, which stops the original route and only runs the onException block,"
                            + " continued resumes the original route after the onException steps complete."
                            + " The exception is considered handled as well.")
    private ExpressionSubElementDefinition continued;
    @XmlAttribute(name = "onRedeliveryRef")
    @Metadata(label = "advanced",
              description = "Sets a reference to a processor that is invoked before each redelivery attempt."
                            + " Can be used to change the exchange before it is redelivered.")
    private String onRedeliveryRef;
    @XmlAttribute(name = "onExceptionOccurredRef")
    @Metadata(label = "advanced",
              description = "Sets a reference to a processor that is invoked just after an exception occurred."
                            + " Can be used to perform custom logging. Any exception thrown from this processor is ignored.")
    private String onExceptionOccurredRef;
    @XmlAttribute(name = "useOriginalMessage")
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "If enabled, the steps of this onException get the original input message (body and"
                            + " headers) instead of the message as the route changed it before the failure, and so"
                            + " does a dead letter queue. Inside a Splitter, the original message is the split message,"
                            + " such as the line being processed. Cannot be used together with useOriginalBody.")
    private String useOriginalMessage;
    @XmlAttribute(name = "useOriginalBody")
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "If enabled, the steps of this onException get the original input message body (but"
                            + " not headers) instead of the body as the route changed it before the failure, and so does"
                            + " a dead letter queue. Inside a Splitter, the original body is the split message, such as"
                            + " the line being processed. This allows enriching the message with custom headers while"
                            + " keeping the original body. Cannot be used together with useOriginalMessage.")
    private String useOriginalBody;

    public OnExceptionDefinition() {
    }

    protected OnExceptionDefinition(OnExceptionDefinition source) {
        super(source);
        this.handledPolicy = source.handledPolicy;
        this.continuedPolicy = source.continuedPolicy;
        this.retryWhilePolicy = source.retryWhilePolicy;
        this.onRedelivery = source.onRedelivery;
        this.onExceptionOccurred = source.onExceptionOccurred;
        this.routeScoped = source.routeScoped;
        this.exceptions = new ArrayList<>(source.exceptions);
        this.onWhen = source.onWhen != null ? source.onWhen.copyDefinition() : null;
        this.retryWhile = source.retryWhile != null ? source.retryWhile.copyDefinition() : null;
        this.redeliveryPolicyType = source.redeliveryPolicyType != null ? source.redeliveryPolicyType.copyDefinition() : null;
        this.redeliveryPolicyRef = source.redeliveryPolicyRef;
        this.handled = source.handled != null ? source.handled.copyDefinition() : null;
        this.continued = source.continued != null ? source.continued.copyDefinition() : null;
        this.onRedeliveryRef = source.onRedeliveryRef;
        this.onExceptionOccurredRef = source.onExceptionOccurredRef;
        this.useOriginalMessage = source.useOriginalMessage;
        this.useOriginalBody = source.useOriginalBody;
    }

    public OnExceptionDefinition(List<Class<? extends Throwable>> exceptionClasses) {
        this.exceptions.addAll(exceptionClasses.stream().map(Class::getName).toList());
    }

    public OnExceptionDefinition(Class<? extends Throwable> exceptionType) {
        this.exceptions.add(exceptionType.getName());
    }

    @Override
    public OnExceptionDefinition copyDefinition() {
        return new OnExceptionDefinition(this);
    }

    public void setRouteScoped(boolean routeScoped) {
        this.routeScoped = routeScoped;
    }

    public boolean isRouteScoped() {
        return routeScoped;
    }

    @Override
    public void setParent(ProcessorDefinition<?> parent) {
        if (routeScoped) {
            super.setParent(parent);
        }
    }

    @Override
    public String toString() {
        return "OnException[" + description() + " -> " + getOutputs() + "]";
    }

    protected String description() {
        return getExceptions() + (onWhen != null ? " " + onWhen : "");
    }

    @Override
    public String getShortName() {
        return "onException";
    }

    @Override
    public String getLabel() {
        return "onException[" + description() + "]";
    }

    @Override
    public boolean isAbstract() {
        return true;
    }

    @Override
    public boolean isTopLevelOnly() {
        return true;
    }

    public void validateConfiguration() {
        if (exceptions == null || exceptions.isEmpty()) {
            throw new IllegalArgumentException("At least one exception must be configured on " + this);
        }

        // only one of handled or continued is allowed
        if ((getHandledPolicy() != null || getHandled() != null)
                && (getContinuedPolicy() != null || getContinued() != null)) {
            throw new IllegalArgumentException("Only one of handled or continued is allowed to be configured on: " + this);
        }

        // you cannot turn on both of them
        if (Boolean.toString(true).equals(useOriginalMessage)
                && Boolean.toString(true).equals(useOriginalBody)) {
            throw new IllegalArgumentException("Cannot set both useOriginalMessage and useOriginalBody on: " + this);
        }

        // validate that at least some option is set as you cannot just have
        // onException(Exception.class);
        if (outputs == null || getOutputs().isEmpty()) {
            // no outputs so there should be some sort of configuration
            ObjectHelper.firstNotNull(handledPolicy, handled, continuedPolicy, continued, retryWhilePolicy, retryWhile,
                    redeliveryPolicyType, redeliveryPolicyRef, useOriginalMessage, useOriginalBody, onRedeliveryRef,
                    onRedelivery, onExceptionOccurredRef, onExceptionOccurred)
                    .orElseThrow(() -> new IllegalArgumentException(this + " is not configured."));
        }
    }

    // Fluent API
    // -------------------------------------------------------------------------

    @Override
    public OnExceptionDefinition onException(Class<? extends Throwable> exceptionType) {
        if (this.getRouteConfiguration() != null) {
            // this is part of route configuration
            return this.getRouteConfiguration().onException(exceptionType);
        }
        getExceptions().add(exceptionType.getName());
        return this;
    }

    /**
     * Sets whether the exception is handled. When true, the exception is suppressed and not sent back to the caller.
     * The original route stops at the point of failure and only the steps in this onException block execute. The
     * response returned to the caller is whatever this onException block produces.
     *
     * @param  handled handled or not
     * @return         the builder
     */
    public OnExceptionDefinition handled(boolean handled) {
        setHandled(new ExpressionSubElementDefinition(new ConstantExpression(Boolean.toString(handled))));
        return this;
    }

    /**
     * Sets whether the exception is handled using a predicate. When the predicate evaluates to true, the exception is
     * suppressed and not sent back to the caller. The original route stops at the point of failure and only the steps
     * in this onException block execute. The response returned to the caller is whatever this onException block
     * produces.
     *
     * @param  handled predicate that determines true or false
     * @return         the builder
     */
    public OnExceptionDefinition handled(@AsPredicate Predicate handled) {
        setHandled(new ExpressionSubElementDefinition(handled));
        return this;
    }

    /**
     * Sets whether the exception is handled using an expression. When the expression evaluates to true, the exception
     * is suppressed and not sent back to the caller. The original route stops at the point of failure and only the
     * steps in this onException block execute. The response returned to the caller is whatever this onException block
     * produces.
     *
     * @param  handled expression that determines true or false
     * @return         the builder
     */
    public OnExceptionDefinition handled(@AsPredicate Expression handled) {
        setHandled(new ExpressionSubElementDefinition(handled));
        return this;
    }

    /**
     * Sets whether the exchange should handle and continue routing from the point of failure.
     * <p>
     * If this option is enabled then it's considered handled as well.
     *
     * @param  continued continued or not
     * @return           the builder
     */
    public OnExceptionDefinition continued(boolean continued) {
        setContinued(new ExpressionSubElementDefinition(new ConstantExpression(Boolean.toString(continued))));
        return this;
    }

    /**
     * Sets whether the exchange should continue routing from the point of failure using a predicate. When the predicate
     * evaluates to true, the exception is handled and routing resumes from the point of failure. Unlike handled, which
     * stops the original route, continued lets the remaining route steps execute. The exception is considered handled
     * as well.
     *
     * @param  continued predicate that determines true or false
     * @return           the builder
     */
    public OnExceptionDefinition continued(@AsPredicate Predicate continued) {
        setContinued(new ExpressionSubElementDefinition(continued));
        return this;
    }

    /**
     * Sets whether the exchange should continue routing from the point of failure using an expression. When the
     * expression evaluates to true, the exception is handled and routing resumes from the point of failure. Unlike
     * handled, which stops the original route, continued lets the remaining route steps execute. The exception is
     * considered handled as well.
     *
     * @param  continued expression that determines true or false
     * @return           the builder
     */
    public OnExceptionDefinition continued(@AsPredicate Expression continued) {
        setContinued(new ExpressionSubElementDefinition(continued));
        return this;
    }

    /**
     * Sets an additional predicate that should be true before the onException is triggered.
     * <p>
     * To be used for fine grained controlling whether a thrown exception should be intercepted by this exception type
     * or not.
     *
     * @param  predicate predicate that determines true or false
     * @return           the builder
     */
    public OnExceptionDefinition onWhen(@AsPredicate Predicate predicate) {
        setOnWhen(new OnWhenDefinition(predicate));
        return this;
    }

    /**
     * Sets the retry while predicate.
     * <p>
     * Will continue retrying until predicate returns <code>false</code>.
     *
     * @param  retryWhile predicate that determines when to stop retrying
     * @return            the builder
     */
    public OnExceptionDefinition retryWhile(@AsPredicate Predicate retryWhile) {
        setRetryWhile(new ExpressionSubElementDefinition(retryWhile));
        return this;
    }

    /**
     * Sets the back off multiplier
     *
     * @param  backOffMultiplier the back off multiplier
     * @return                   the builder
     */
    public OnExceptionDefinition backOffMultiplier(double backOffMultiplier) {
        getOrCreateRedeliveryPolicy().useExponentialBackOff();
        getOrCreateRedeliveryPolicy().backOffMultiplier(backOffMultiplier);
        return this;
    }

    /**
     * Sets the back off multiplier (supports property placeholders)
     *
     * @param  backOffMultiplier the back off multiplier
     * @return                   the builder
     */
    public OnExceptionDefinition backOffMultiplier(String backOffMultiplier) {
        getOrCreateRedeliveryPolicy().useExponentialBackOff();
        getOrCreateRedeliveryPolicy().backOffMultiplier(backOffMultiplier);
        return this;
    }

    /**
     * Sets the collision avoidance factor
     *
     * @param  collisionAvoidanceFactor the factor
     * @return                          the builder
     */
    public OnExceptionDefinition collisionAvoidanceFactor(double collisionAvoidanceFactor) {
        getOrCreateRedeliveryPolicy().useCollisionAvoidance();
        getOrCreateRedeliveryPolicy().collisionAvoidanceFactor(collisionAvoidanceFactor);
        return this;
    }

    /**
     * Sets the collision avoidance factor (supports property placeholders)
     *
     * @param  collisionAvoidanceFactor the factor
     * @return                          the builder
     */
    public OnExceptionDefinition collisionAvoidanceFactor(String collisionAvoidanceFactor) {
        getOrCreateRedeliveryPolicy().useCollisionAvoidance();
        getOrCreateRedeliveryPolicy().collisionAvoidanceFactor(collisionAvoidanceFactor);
        return this;
    }

    /**
     * Sets the collision avoidance percentage
     *
     * @param  collisionAvoidancePercent the percentage
     * @return                           the builder
     */
    public OnExceptionDefinition collisionAvoidancePercent(double collisionAvoidancePercent) {
        getOrCreateRedeliveryPolicy().useCollisionAvoidance();
        getOrCreateRedeliveryPolicy().collisionAvoidancePercent(collisionAvoidancePercent);
        return this;
    }

    /**
     * Sets the initial redelivery delay
     *
     * @param  delay delay in millis
     * @return       the builder
     */
    public OnExceptionDefinition redeliveryDelay(long delay) {
        getOrCreateRedeliveryPolicy().redeliveryDelay(delay);
        return this;
    }

    /**
     * Sets the initial redelivery delay (supports property placeholders)
     *
     * @param  delay delay in millis
     * @return       the builder
     */
    public OnExceptionDefinition redeliveryDelay(String delay) {
        getOrCreateRedeliveryPolicy().redeliveryDelay(delay);
        return this;
    }

    /**
     * Allow asynchronous delayed redelivery.
     *
     * @return the builder
     */
    public OnExceptionDefinition asyncDelayedRedelivery() {
        getOrCreateRedeliveryPolicy().asyncDelayedRedelivery();
        return this;
    }

    /**
     * Sets the logging level to use when retries have been exhausted
     *
     * @param  retriesExhaustedLogLevel the logging level
     * @return                          the builder
     */
    public OnExceptionDefinition retriesExhaustedLogLevel(LoggingLevel retriesExhaustedLogLevel) {
        getOrCreateRedeliveryPolicy().retriesExhaustedLogLevel(retriesExhaustedLogLevel);
        return this;
    }

    /**
     * Sets the logging level to use for logging retry attempts
     *
     * @param  retryAttemptedLogLevel the logging level
     * @return                        the builder
     */
    public OnExceptionDefinition retryAttemptedLogLevel(LoggingLevel retryAttemptedLogLevel) {
        getOrCreateRedeliveryPolicy().retryAttemptedLogLevel(retryAttemptedLogLevel);
        return this;
    }

    /**
     * Sets whether to log stacktrace for failed messages.
     */
    public OnExceptionDefinition logStackTrace(boolean logStackTrace) {
        getOrCreateRedeliveryPolicy().logStackTrace(logStackTrace);
        return this;
    }

    /**
     * Sets whether to log stacktrace for failed messages (supports property placeholders)
     */
    public OnExceptionDefinition logStackTrace(String logStackTrace) {
        getOrCreateRedeliveryPolicy().logStackTrace(logStackTrace);
        return this;
    }

    /**
     * Sets whether to log stacktrace for failed redelivery attempts
     */
    public OnExceptionDefinition logRetryStackTrace(boolean logRetryStackTrace) {
        getOrCreateRedeliveryPolicy().logRetryStackTrace(logRetryStackTrace);
        return this;
    }

    /**
     * Sets whether to log stacktrace for failed redelivery attempts (supports property placeholders)
     */
    public OnExceptionDefinition logRetryStackTrace(String logRetryStackTrace) {
        getOrCreateRedeliveryPolicy().logRetryStackTrace(logRetryStackTrace);
        return this;
    }

    /**
     * Sets whether to log errors even if its handled
     */
    public OnExceptionDefinition logHandled(boolean logHandled) {
        getOrCreateRedeliveryPolicy().logHandled(logHandled);
        return this;
    }

    /**
     * Sets whether to log errors even if its handled (supports property placeholders)
     */
    public OnExceptionDefinition logHandled(String logHandled) {
        getOrCreateRedeliveryPolicy().logHandled(logHandled);
        return this;
    }

    /**
     * Sets whether new exceptions should be logged or not (supports property placeholders). Can be used to include or
     * reduce verbose.
     * <p>
     * A new exception is an exception that was thrown while handling a previous exception.
     */
    public OnExceptionDefinition logNewException(boolean logNewException) {
        getOrCreateRedeliveryPolicy().logNewException(logNewException);
        return this;
    }

    /**
     * Sets whether new exceptions should be logged or not (supports property placeholders). Can be used to include or
     * reduce verbose.
     * <p>
     * A new exception is an exception that was thrown while handling a previous exception.
     */
    public OnExceptionDefinition logNewException(String logNewException) {
        getOrCreateRedeliveryPolicy().logNewException(logNewException);
        return this;
    }

    /**
     * Sets whether to log errors even if its continued
     */
    public OnExceptionDefinition logContinued(boolean logContinued) {
        getOrCreateRedeliveryPolicy().logContinued(logContinued);
        return this;
    }

    /**
     * Sets whether to log errors even if its continued (supports property placeholders)
     */
    public OnExceptionDefinition logContinued(String logContinued) {
        getOrCreateRedeliveryPolicy().logContinued(logContinued);
        return this;
    }

    /**
     * Sets whether to log retry attempts
     */
    public OnExceptionDefinition logRetryAttempted(boolean logRetryAttempted) {
        getOrCreateRedeliveryPolicy().logRetryAttempted(logRetryAttempted);
        return this;
    }

    /**
     * Sets whether to log retry attempts (supports property placeholders)
     */
    public OnExceptionDefinition logRetryAttempted(String logRetryAttempted) {
        getOrCreateRedeliveryPolicy().logRetryAttempted(logRetryAttempted);
        return this;
    }

    /**
     * Sets whether to log exhausted exceptions
     */
    public OnExceptionDefinition logExhausted(boolean logExhausted) {
        getOrCreateRedeliveryPolicy().logExhausted(logExhausted);
        return this;
    }

    /**
     * Sets whether to log exhausted exceptions (supports property placeholders)
     */
    public OnExceptionDefinition logExhausted(String logExhausted) {
        getOrCreateRedeliveryPolicy().logExhausted(logExhausted);
        return this;
    }

    /**
     * Sets whether to log exhausted exceptions with message history
     */
    public OnExceptionDefinition logExhaustedMessageHistory(boolean logExhaustedMessageHistory) {
        getOrCreateRedeliveryPolicy().logExhaustedMessageHistory(logExhaustedMessageHistory);
        return this;
    }

    /**
     * Sets whether to log exhausted exceptions with message history
     */
    public OnExceptionDefinition logExhaustedMessageHistory(String logExhaustedMessageHistory) {
        getOrCreateRedeliveryPolicy().logExhaustedMessageHistory(logExhaustedMessageHistory);
        return this;
    }

    /**
     * Sets whether to log exhausted message body with message history. Requires <code>logExhaustedMessageHistory</code>
     * to be enabled.
     */
    public OnExceptionDefinition logExhaustedMessageBody(boolean logExhaustedMessageBody) {
        getOrCreateRedeliveryPolicy().logExhaustedMessageBody(logExhaustedMessageBody);
        return this;
    }

    /**
     * Sets whether to log exhausted message body with message history. Requires <code>logExhaustedMessageHistory</code>
     * to be enabled.
     */
    public OnExceptionDefinition logExhaustedMessageBody(String logExhaustedMessageBody) {
        getOrCreateRedeliveryPolicy().logExhaustedMessageBody(logExhaustedMessageBody);
        return this;
    }

    /**
     * Sets the maximum redeliveries
     * <ul>
     * <li>5 = default value</li>
     * <li>0 = no redeliveries</li>
     * <li>-1 = redeliver forever</li>
     * </ul>
     *
     * @param  maximumRedeliveries the value
     * @return                     the builder
     */
    public OnExceptionDefinition maximumRedeliveries(int maximumRedeliveries) {
        getOrCreateRedeliveryPolicy().maximumRedeliveries(maximumRedeliveries);
        return this;
    }

    /**
     * Sets the maximum redeliveries (supports property placeholders)
     * <ul>
     * <li>5 = default value</li>
     * <li>0 = no redeliveries</li>
     * <li>-1 = redeliver forever</li>
     * </ul>
     *
     * @param  maximumRedeliveries the value
     * @return                     the builder
     */
    public OnExceptionDefinition maximumRedeliveries(String maximumRedeliveries) {
        getOrCreateRedeliveryPolicy().maximumRedeliveries(maximumRedeliveries);
        return this;
    }

    /**
     * Turn on collision avoidance.
     *
     * @return the builder
     */
    public OnExceptionDefinition useCollisionAvoidance() {
        getOrCreateRedeliveryPolicy().useCollisionAvoidance();
        return this;
    }

    /**
     * Turn on exponential back off
     *
     * @return the builder
     */
    public OnExceptionDefinition useExponentialBackOff() {
        getOrCreateRedeliveryPolicy().useExponentialBackOff();
        return this;
    }

    /**
     * Sets the maximum delay between redelivery
     *
     * @param  maximumRedeliveryDelay the delay in millis
     * @return                        the builder
     */
    public OnExceptionDefinition maximumRedeliveryDelay(long maximumRedeliveryDelay) {
        getOrCreateRedeliveryPolicy().maximumRedeliveryDelay(maximumRedeliveryDelay);
        return this;
    }

    /**
     * Sets the maximum delay between redelivery (supports property placeholders)
     *
     * @param  maximumRedeliveryDelay the delay in millis
     * @return                        the builder
     */
    public OnExceptionDefinition maximumRedeliveryDelay(String maximumRedeliveryDelay) {
        getOrCreateRedeliveryPolicy().maximumRedeliveryDelay(maximumRedeliveryDelay);
        return this;
    }

    /**
     * Sets a reference to a redelivery policy to lookup in the {@link org.apache.camel.spi.Registry} to be used.
     *
     * @param  redeliveryPolicyRef reference to use for lookup
     * @return                     the builder
     */
    public OnExceptionDefinition redeliveryPolicyRef(String redeliveryPolicyRef) {
        setRedeliveryPolicyRef(redeliveryPolicyRef);
        return this;
    }

    /**
     * Sets the delay pattern with delay intervals.
     *
     * @param  delayPattern the delay pattern
     * @return              the builder
     */
    public OnExceptionDefinition delayPattern(String delayPattern) {
        getOrCreateRedeliveryPolicy().setDelayPattern(delayPattern);
        return this;
    }

    /**
     * Will use the original input {@link org.apache.camel.Message} (original body and headers) when an
     * {@link org.apache.camel.Exchange} is moved to the dead letter queue.
     * <p>
     * <b>Notice:</b> this only applies when all redelivery attempts have failed and the
     * {@link org.apache.camel.Exchange} is doomed for failure. <br>
     * Instead of using the current inprogress {@link org.apache.camel.Exchange} IN message we use the original IN
     * message instead. This allows you to store the original input in the dead letter queue instead of the inprogress
     * snapshot of the IN message. For instance if you route transform the IN body during routing and then failed. With
     * the original exchange store in the dead letter queue it might be easier to manually re submit the
     * {@link org.apache.camel.Exchange} again as the IN message is the same as when Camel received it. So you should be
     * able to send the {@link org.apache.camel.Exchange} to the same input.
     * <p>
     * The difference between useOriginalMessage and useOriginalBody is that the former includes both the original body
     * and headers, where as the latter only includes the original body. You can use the latter to enrich the message
     * with custom headers and include the original message body. The former won't let you do this, as it's using the
     * original message body and headers as they are. You cannot enable both useOriginalMessage and useOriginalBody.
     * <p>
     * The original input message is defensively copied, and the copied message body is converted to
     * {@link org.apache.camel.StreamCache} if possible (stream caching is enabled, can be disabled globally or on the
     * original route), to ensure the body can be read when the original message is being used later. If the body is
     * converted to {@link org.apache.camel.StreamCache} then the message body on the current
     * {@link org.apache.camel.Exchange} is replaced with the {@link org.apache.camel.StreamCache} body. If the body is
     * not converted to {@link org.apache.camel.StreamCache} then the body will not be able to re-read when accessed
     * later.
     * <p>
     * <b>Important:</b> The original input means the input message that is bounded by the current
     * {@link org.apache.camel.spi.UnitOfWork}. A unit of work typically spans one route, or multiple routes if they are
     * connected using internal endpoints such as direct or seda. When messages are passed via external endpoints such
     * as JMS or HTTP then the consumer will create a new unit of work, with the message it received as input as the
     * original input. Also some EIP patterns such as splitter, multicast, will create a new unit of work boundary for
     * the messages in their sub-route (eg the split message); however these EIPs have an option named
     * <code>shareUnitOfWork</code> which allows to combine with the parent unit of work in regard to error handling and
     * therefore use the parent original message.
     * <p>
     * By default this feature is off.
     *
     * @return the builder
     * @see    #useOriginalBody()
     */
    public OnExceptionDefinition useOriginalMessage() {
        setUseOriginalMessage(Boolean.toString(true));
        return this;
    }

    /**
     * Will use the original input {@link org.apache.camel.Message} body (original body only) when an
     * {@link org.apache.camel.Exchange} is moved to the dead letter queue.
     * <p>
     * <b>Notice:</b> this only applies when all redelivery attempts have failed and the
     * {@link org.apache.camel.Exchange} is doomed for failure. <br>
     * Instead of using the current inprogress {@link org.apache.camel.Exchange} IN message we use the original IN
     * message instead. This allows you to store the original input in the dead letter queue instead of the inprogress
     * snapshot of the IN message. For instance if you route transform the IN body during routing and then failed. With
     * the original exchange store in the dead letter queue it might be easier to manually re submit the
     * {@link org.apache.camel.Exchange} again as the IN message is the same as when Camel received it. So you should be
     * able to send the {@link org.apache.camel.Exchange} to the same input.
     * <p>
     * The difference between useOriginalMessage and useOriginalBody is that the former includes both the original body
     * and headers, where as the latter only includes the original body. You can use the latter to enrich the message
     * with custom headers and include the original message body. The former won't let you do this, as it's using the
     * original message body and headers as they are. You cannot enable both useOriginalMessage and useOriginalBody.
     * <p>
     * The original input message is defensively copied, and the copied message body is converted to
     * {@link org.apache.camel.StreamCache} if possible (stream caching is enabled, can be disabled globally or on the
     * original route), to ensure the body can be read when the original message is being used later. If the body is
     * converted to {@link org.apache.camel.StreamCache} then the message body on the current
     * {@link org.apache.camel.Exchange} is replaced with the {@link org.apache.camel.StreamCache} body. If the body is
     * not converted to {@link org.apache.camel.StreamCache} then the body will not be able to re-read when accessed
     * later.
     * <p>
     * <b>Important:</b> The original input means the input message that is bounded by the current
     * {@link org.apache.camel.spi.UnitOfWork}. A unit of work typically spans one route, or multiple routes if they are
     * connected using internal endpoints such as direct or seda. When messages are passed via external endpoints such
     * as JMS or HTTP then the consumer will create a new unit of work, with the message it received as input as the
     * original input. Also some EIP patterns such as splitter, multicast, will create a new unit of work boundary for
     * the messages in their sub-route (eg the split message); however these EIPs have an option named
     * <code>shareUnitOfWork</code> which allows to combine with the parent unit of work in regard to error handling and
     * therefore use the parent original message.
     * <p>
     * By default this feature is off.
     *
     * @return the builder
     * @see    #useOriginalMessage()
     */
    public OnExceptionDefinition useOriginalBody() {
        setUseOriginalBody(Boolean.toString(true));
        return this;
    }

    /**
     * Sets a processor that should be processed <b>before</b> a redelivery attempt.
     * <p>
     * Can be used to change the {@link org.apache.camel.Exchange} <b>before</b> it's being redelivered.
     */
    public OnExceptionDefinition onRedelivery(Processor processor) {
        setOnRedelivery(processor);
        return this;
    }

    /**
     * Sets a reference to a processor that should be processed <b>before</b> a redelivery attempt.
     * <p>
     * Can be used to change the {@link org.apache.camel.Exchange} <b>before</b> it's being redelivered.
     *
     * @param ref reference to the processor
     */
    public OnExceptionDefinition onRedeliveryRef(String ref) {
        setOnRedeliveryRef(ref);
        return this;
    }

    /**
     * Sets a processor that should be processed <b>just after</b> an exception occurred. Can be used to perform custom
     * logging about the occurred exception at the exact time it happened.
     * <p>
     * Important: Any exception thrown from this processor will be ignored.
     */
    public OnExceptionDefinition onExceptionOccurred(Processor processor) {
        setOnExceptionOccurred(processor);
        return this;
    }

    /**
     * Sets a reference to a processor that should be processed <b>just after</b> an exception occurred. Can be used to
     * perform custom logging about the occurred exception at the exact time it happened.
     * <p>
     * Important: Any exception thrown from this processor will be ignored.
     *
     * @param ref reference to the processor
     */
    public OnExceptionDefinition onExceptionOccurredRef(String ref) {
        setOnExceptionOccurredRef(ref);
        return this;
    }

    // Properties
    // -------------------------------------------------------------------------
    @Override
    public List<ProcessorDefinition<?>> getOutputs() {
        return outputs;
    }

    @XmlElementRef
    @Override
    public void setOutputs(List<ProcessorDefinition<?>> outputs) {
        super.setOutputs(outputs);
    }

    public List<String> getExceptions() {
        return exceptions;
    }

    public void setExceptions(List<String> exceptions) {
        this.exceptions = exceptions;
    }

    public RedeliveryPolicyDefinition getRedeliveryPolicyType() {
        return redeliveryPolicyType;
    }

    public void setRedeliveryPolicyType(RedeliveryPolicyDefinition redeliveryPolicyType) {
        this.redeliveryPolicyType = redeliveryPolicyType;
    }

    public String getRedeliveryPolicyRef() {
        return redeliveryPolicyRef;
    }

    public void setRedeliveryPolicyRef(String redeliveryPolicyRef) {
        this.redeliveryPolicyRef = redeliveryPolicyRef;
    }

    public Predicate getHandledPolicy() {
        return handledPolicy;
    }

    public void setHandled(ExpressionSubElementDefinition handled) {
        this.handled = handled;
    }

    public ExpressionSubElementDefinition getContinued() {
        return continued;
    }

    public void setContinued(ExpressionSubElementDefinition continued) {
        this.continued = continued;
    }

    public ExpressionSubElementDefinition getHandled() {
        return handled;
    }

    public void setHandledPolicy(Predicate handledPolicy) {
        this.handledPolicy = handledPolicy;
    }

    public Predicate getContinuedPolicy() {
        return continuedPolicy;
    }

    public void setContinuedPolicy(Predicate continuedPolicy) {
        this.continuedPolicy = continuedPolicy;
    }

    public OnWhenDefinition getOnWhen() {
        return onWhen;
    }

    public void setOnWhen(OnWhenDefinition onWhen) {
        this.onWhen = onWhen;
    }

    public ExpressionSubElementDefinition getRetryWhile() {
        return retryWhile;
    }

    public void setRetryWhile(ExpressionSubElementDefinition retryWhile) {
        this.retryWhile = retryWhile;
    }

    public Predicate getRetryWhilePolicy() {
        return retryWhilePolicy;
    }

    public void setRetryWhilePolicy(Predicate retryWhilePolicy) {
        this.retryWhilePolicy = retryWhilePolicy;
    }

    public Processor getOnRedelivery() {
        return onRedelivery;
    }

    public void setOnRedelivery(Processor onRedelivery) {
        this.onRedelivery = onRedelivery;
    }

    public String getOnRedeliveryRef() {
        return onRedeliveryRef;
    }

    public void setOnRedeliveryRef(String onRedeliveryRef) {
        this.onRedeliveryRef = onRedeliveryRef;
    }

    public Processor getOnExceptionOccurred() {
        return onExceptionOccurred;
    }

    public void setOnExceptionOccurred(Processor onExceptionOccurred) {
        this.onExceptionOccurred = onExceptionOccurred;
    }

    public String getOnExceptionOccurredRef() {
        return onExceptionOccurredRef;
    }

    public void setOnExceptionOccurredRef(String onExceptionOccurredRef) {
        this.onExceptionOccurredRef = onExceptionOccurredRef;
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

    // Implementation methods
    // -------------------------------------------------------------------------

    protected RedeliveryPolicyDefinition getOrCreateRedeliveryPolicy() {
        if (redeliveryPolicyType == null) {
            redeliveryPolicyType = new RedeliveryPolicyDefinition();
        }
        return redeliveryPolicyType;
    }

}
