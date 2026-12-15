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
package org.apache.camel.component.dynamicrouter.routing;

import java.util.concurrent.ExecutorService;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.Processor;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

import static org.apache.camel.component.dynamicrouter.routing.DynamicRouterConstants.MODE_ALL_MATCH;
import static org.apache.camel.component.dynamicrouter.routing.DynamicRouterConstants.MODE_FIRST_MATCH;

/**
 * This class encapsulates all configuration items for the Dynamic Router EIP component.
 */
@UriParams
public class DynamicRouterConfiguration {

    @UriPath(name = "channel", label = "common",
             description = "The name of the channel. An exchange sent to this endpoint goes to the subscriptions made"
                           + " on this channel (the subscribeChannel of the dynamic-router-control endpoint), and"
                           + " channels keep their subscriptions apart. Only one endpoint URI per channel can be in use"
                           + " at a time, so that URI sets the options of the channel.")
    @Metadata(required = true)
    private String channel;

    @UriParam(label = "common", defaultValue = MODE_FIRST_MATCH, enums = MODE_FIRST_MATCH + "," + MODE_ALL_MATCH,
              description = "How many subscriptions receive an exchange. firstMatch sends it to the first subscription"
                            + " whose predicate matches, evaluating the subscriptions in order of priority (the lowest"
                            + " number first). allMatch sends it to every subscription whose predicate matches, in"
                            + " order of priority.")
    private String recipientMode = MODE_FIRST_MATCH;

    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to process the exchange synchronously: the calling thread waits until all"
                            + " recipients have processed the exchange and then continues the route, also with"
                            + " parallelProcessing enabled.")
    private boolean synchronous;

    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to log at WARN level, instead of DEBUG, when no subscription on the channel"
                            + " matches an exchange. Such an exchange goes to a log endpoint, with its body replaced by"
                            + " a text that says so and the original body in the originalBody header.")
    private boolean warnDroppedMessage;

    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to send the exchange to the recipients concurrently, in a thread pool (see"
                            + " executorService). The route continues when all recipients are done, on the thread of"
                            + " the last reply unless synchronous is enabled. Only matters with recipientMode allMatch,"
                            + " where an exchange can have several recipients.")
    private boolean parallelProcessing;

    @UriParam(label = "common", defaultValue = "false",
              description = "Whether the aggregate method of the AggregationStrategy may be called concurrently for"
                            + " several replies, which requires a thread-safe AggregationStrategy. By default Camel"
                            + " calls it for one reply at a time.")
    private boolean parallelAggregate;

    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to stop sending the exchange to further recipients as soon as a recipient fails,"
                            + " also when the error handler handled the exception (such as with onException), and fail"
                            + " the exchange with that exception. By default all recipients get the exchange.")
    private boolean stopOnException;

    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to skip a recipient whose destination URI cannot be resolved to an endpoint, such"
                            + " as one with an unknown component scheme, instead of failing the exchange.")
    private boolean ignoreInvalidEndpoints;

    @UriParam(label = "advanced,security",
              description = "Sets an optional comma-separated allow-list of component schemes that a subscription"
                            + " destination may resolve to (e.g. http,https). When set, a subscription whose"
                            + " destination URI uses a scheme that is not in the list is rejected. By default (unset)"
                            + " any scheme is allowed.")
    private String allowedSchemes;

    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to aggregate the replies in the order they come back, instead of the order of the"
                            + " recipients. Only has an effect with parallelProcessing.")
    private boolean streaming;

    @UriParam(label = "common", defaultValue = "-1",
              description = "The total time in milliseconds to wait for the replies of all recipients, which requires"
                            + " parallelProcessing (otherwise the endpoint fails to start). When it expires, the"
                            + " Dynamic Router calls the timeout method of the AggregationStrategy and continues with"
                            + " the replies aggregated so far, while the recipients that are still running are not"
                            + " stopped. 0 or less means no timeout.")
    private long timeout;

    @UriParam(label = "common", defaultValue = "100",
              description = "The maximum number of producers to cache and reuse for the destination URIs of the"
                            + " subscriptions. Use 0 for the default maximum cache size of the CamelContext, or -1 to"
                            + " turn the cache off.")
    private int cacheSize = 100;

    @UriParam(label = "common",
              description = "The name of a Processor bean in the registry to call with the copy of the exchange for"
                            + " each recipient before it is sent, for example to deep-clone the message body.")
    private String onPrepare;

    @UriParam(label = "common",
              description = "A Processor to call with the copy of the exchange for each recipient before it is sent."
                            + " The Dynamic Router currently ignores this option: set onPrepare to the name of a"
                            + " Processor bean instead.")
    private Processor onPrepareProcessor;

    @UriParam(label = "common", defaultValue = "false",
              description = "Whether the copies of the exchange sent to the recipients share the unit of work of the"
                            + " original exchange. By default each copy has its own unit of work.")
    private boolean shareUnitOfWork;

    @UriParam(label = "common",
              description = "The thread pool for parallelProcessing: the name of an ExecutorService bean in the"
                            + " registry, or else the ID of a thread pool profile to create one from. It is only used"
                            + " when parallelProcessing is enabled. By default a thread pool of the default thread pool"
                            + " profile is created.")
    private String executorService;

    @UriParam(label = "common",
              description = "The ExecutorService to use as the thread pool for parallelProcessing, instead of"
                            + " executorService. It is only used when parallelProcessing is enabled.")
    private ExecutorService executorServiceBean;

    @UriParam(label = "common",
              description = "The name of the bean in the registry that combines the replies of the recipients into the"
                            + " outgoing message: an AggregationStrategy, a BiFunction that takes the old and the new"
                            + " exchange, or a POJO with an aggregate method (see aggregationStrategyMethodName). By"
                            + " default the reply of the last recipient is used.")
    private String aggregationStrategy;

    @UriParam(label = "common",
              description = "The AggregationStrategy that combines the replies of the recipients into the outgoing"
                            + " message, instead of aggregationStrategy. By default the reply of the last recipient is"
                            + " used.")
    private AggregationStrategy aggregationStrategyBean;

    @UriParam(label = "common",
              description = "The name of the method that aggregates the replies, when the aggregationStrategy bean is a"
                            + " POJO. When not set, Camel selects the method.")
    private String aggregationStrategyMethodName;

    @UriParam(label = "common",
              description = "Whether the aggregate method of a POJO or BiFunction aggregationStrategy is also called"
                            + " when the old exchange (for the first reply) or the new exchange is null. When disabled,"
                            + " the other exchange is used as the result without calling the method.")
    private boolean aggregationStrategyMethodAllowNull;

    /**
     * Channel for the Dynamic Router. For example, if the Dynamic Router URI is "dynamic-router://test", then the
     * channel is "test". Channels are a way of keeping routing participants, their rules, and exchanges logically
     * separate from the participants, rules, and exchanges on other channels. This can be seen as analogous to VLANs in
     * networking.
     *
     * @return the channel
     */
    public String getChannel() {
        return channel;
    }

    /**
     * The name of the channel. An exchange sent to this endpoint goes to the subscriptions made on this channel (the
     * subscribeChannel of the dynamic-router-control endpoint), and channels keep their subscriptions apart. Only one
     * endpoint URI per channel can be in use at a time, so that URI sets the options of the channel.
     *
     * @param channel the channel
     */
    public void setChannel(final String channel) {
        this.channel = channel;
    }

    /**
     * Gets the behavior of the Dynamic Router when routing participants are selected to receive an incoming exchange.
     * If the mode is "firstMatch", then the exchange is routed only to the first participant that has a matching
     * predicate. If the mode is "allMatch", then the exchange is routed to all participants that have a matching
     * predicate.
     *
     * @return the recipient mode
     */
    public String getRecipientMode() {
        return recipientMode;
    }

    /**
     * How many subscriptions receive an exchange. firstMatch sends it to the first subscription whose predicate
     * matches, evaluating the subscriptions in order of priority (the lowest number first). allMatch sends it to every
     * subscription whose predicate matches, in order of priority.
     *
     * @param recipientMode the recipient mode
     */
    public void setRecipientMode(final String recipientMode) {
        this.recipientMode = recipientMode;
    }

    /**
     * Flag to ensure synchronous processing.
     *
     * @return true if processing will be synchronous, false otherwise
     */
    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether to process the exchange synchronously: the calling thread waits until all recipients have processed the
     * exchange and then continues the route, also with parallelProcessing enabled.
     *
     * @param synchronous flag if processing will be synchronous
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    /**
     * Flag to log a warning if no predicates match for an exchange.
     *
     * @return true if logging a warning when no predicates match an exchange, false otherwise
     */
    public boolean isWarnDroppedMessage() {
        return warnDroppedMessage;
    }

    /**
     * Whether to log at WARN level, instead of DEBUG, when no subscription on the channel matches an exchange. Such an
     * exchange goes to a log endpoint, with its body replaced by a text that says so and the original body in the
     * originalBody header.
     *
     * @param warnDroppedMessage flag to log warnings when no predicates match
     */
    public void setWarnDroppedMessage(boolean warnDroppedMessage) {
        this.warnDroppedMessage = warnDroppedMessage;
    }

    /**
     * Gets whether the multicast should be streaming or not.
     *
     * @return true if streaming, false otherwise
     */
    public boolean isStreaming() {
        return streaming;
    }

    /**
     * Whether to aggregate the replies in the order they come back, instead of the order of the recipients. Only has an
     * effect with parallelProcessing.
     *
     * @param streaming flag to set whether the multicast should be streaming or not
     */
    public void setStreaming(boolean streaming) {
        this.streaming = streaming;
    }

    /**
     * Gets whether invalid endpoints should be ignored.
     *
     * @return true if invalid endpoints should be ignored, false otherwise
     */
    public boolean isIgnoreInvalidEndpoints() {
        return ignoreInvalidEndpoints;
    }

    /**
     * Whether to skip a recipient whose destination URI cannot be resolved to an endpoint, such as one with an unknown
     * component scheme, instead of failing the exchange.
     *
     * @param ignoreInvalidEndpoints flag to set whether invalid endpoints should be ignored
     */
    public void setIgnoreInvalidEndpoints(boolean ignoreInvalidEndpoints) {
        this.ignoreInvalidEndpoints = ignoreInvalidEndpoints;
    }

    /**
     * An optional comma-separated allow-list of component schemes that a subscription destination may resolve to.
     *
     * @return the allowed schemes, or null if any scheme is allowed
     */
    public String getAllowedSchemes() {
        return allowedSchemes;
    }

    /**
     * Sets an optional comma-separated allow-list of component schemes that a subscription destination may resolve to
     * (e.g. http,https). When set, a subscription whose destination URI uses a scheme that is not in the list is
     * rejected. By default (unset) any scheme is allowed.
     *
     * @param allowedSchemes the allowed schemes
     */
    public void setAllowedSchemes(String allowedSchemes) {
        this.allowedSchemes = allowedSchemes;
    }

    /**
     * Gets whether parallel processing is enabled.
     *
     * @return true if parallel processing is enabled, false otherwise
     */
    public boolean isParallelProcessing() {
        return parallelProcessing;
    }

    /**
     * Whether to send the exchange to the recipients concurrently, in a thread pool (see executorService). The route
     * continues when all recipients are done, on the thread of the last reply unless synchronous is enabled. Only
     * matters with recipientMode allMatch, where an exchange can have several recipients.
     *
     * @param parallelProcessing flag to set whether parallel processing is enabled
     */
    public void setParallelProcessing(boolean parallelProcessing) {
        this.parallelProcessing = parallelProcessing;
    }

    /**
     * Gets whether parallel aggregation is enabled.
     *
     * @return true if parallel aggregation is enabled, false otherwise
     */
    public boolean isParallelAggregate() {
        return parallelAggregate;
    }

    /**
     * Whether the aggregate method of the AggregationStrategy may be called concurrently for several replies, which
     * requires a thread-safe AggregationStrategy. By default Camel calls it for one reply at a time.
     *
     * @param parallelAggregate flag to set whether parallel aggregation is enabled
     */
    public void setParallelAggregate(boolean parallelAggregate) {
        this.parallelAggregate = parallelAggregate;
    }

    /**
     * Gets whether the multicast should stop on exception.
     *
     * @return true if the multicast should stop on exception, false otherwise
     */
    public boolean isStopOnException() {
        return stopOnException;
    }

    /**
     * Whether to stop sending the exchange to further recipients as soon as a recipient fails, also when the error
     * handler handled the exception (such as with onException), and fail the exchange with that exception. By default
     * all recipients get the exchange.
     *
     * @param stopOnException flag to set whether the multicast should stop on exception
     */
    public void setStopOnException(boolean stopOnException) {
        this.stopOnException = stopOnException;
    }

    /**
     * Gets the executor service.
     *
     * @return the executor service
     */
    public String getExecutorService() {
        return executorService;
    }

    /**
     * The thread pool for parallelProcessing: the name of an ExecutorService bean in the registry, or else the ID of a
     * thread pool profile to create one from. It is only used when parallelProcessing is enabled. By default a thread
     * pool of the default thread pool profile is created.
     *
     * @param executorService the executor service
     */
    public void setExecutorService(String executorService) {
        this.executorService = executorService;
    }

    /**
     * Gets the executor service bean.
     *
     * @return the executor service bean
     */
    public ExecutorService getExecutorServiceBean() {
        return executorServiceBean;
    }

    /**
     * The ExecutorService to use as the thread pool for parallelProcessing, instead of executorService. It is only used
     * when parallelProcessing is enabled.
     *
     * @param executorServiceBean the executor service bean
     */
    public void setExecutorServiceBean(ExecutorService executorServiceBean) {
        this.executorServiceBean = executorServiceBean;
    }

    /**
     * Gets the aggregation strategy.
     *
     * @return the aggregation strategy
     */
    public String getAggregationStrategy() {
        return aggregationStrategy;
    }

    /**
     * The name of the bean in the registry that combines the replies of the recipients into the outgoing message: an
     * AggregationStrategy, a BiFunction that takes the old and the new exchange, or a POJO with an aggregate method
     * (see aggregationStrategyMethodName). By default the reply of the last recipient is used.
     *
     * @param aggregationStrategy the aggregation strategy
     */
    public void setAggregationStrategy(String aggregationStrategy) {
        this.aggregationStrategy = aggregationStrategy;
    }

    /**
     * Gets the timeout.
     *
     * @return the timeout
     */
    public long getTimeout() {
        return timeout;
    }

    /**
     * The total time in milliseconds to wait for the replies of all recipients, which requires parallelProcessing
     * (otherwise the endpoint fails to start). When it expires, the Dynamic Router calls the timeout method of the
     * AggregationStrategy and continues with the replies aggregated so far, while the recipients that are still running
     * are not stopped. 0 or less means no timeout.
     *
     * @param timeout the timeout
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    /**
     * Gets the cache size.
     *
     * @return the cache size
     */
    public int getCacheSize() {
        return cacheSize;
    }

    /**
     * The maximum number of producers to cache and reuse for the destination URIs of the subscriptions. Use 0 for the
     * default maximum cache size of the CamelContext, or -1 to turn the cache off.
     *
     * @param cacheSize the cache size
     */
    public void setCacheSize(int cacheSize) {
        this.cacheSize = cacheSize;
    }

    /**
     * Gets the on prepare processor reference.
     *
     * @return the on prepare processor reference
     */
    public String getOnPrepare() {
        return onPrepare;
    }

    /**
     * The name of a Processor bean in the registry to call with the copy of the exchange for each recipient before it
     * is sent, for example to deep-clone the message body.
     *
     * @param onPrepare the on prepare processor reference
     */
    public void setOnPrepare(String onPrepare) {
        this.onPrepare = onPrepare;
    }

    /**
     * Gets the on prepare processor.
     *
     * @return the on prepare processor
     */
    public Processor getOnPrepareProcessor() {
        return onPrepareProcessor;
    }

    /**
     * A Processor to call with the copy of the exchange for each recipient before it is sent. The Dynamic Router
     * currently ignores this option: set onPrepare to the name of a Processor bean instead.
     *
     * @param onPrepare the on prepare processor
     */
    public void setOnPrepareProcessor(Processor onPrepare) {
        this.onPrepareProcessor = onPrepare;
    }

    /**
     * Gets the share unit of work flag.
     *
     * @return the share unit of work flag
     */
    public boolean isShareUnitOfWork() {
        return shareUnitOfWork;
    }

    /**
     * Whether the copies of the exchange sent to the recipients share the unit of work of the original exchange. By
     * default each copy has its own unit of work.
     *
     * @param shareUnitOfWork the share unit of work flag
     */
    public void setShareUnitOfWork(boolean shareUnitOfWork) {
        this.shareUnitOfWork = shareUnitOfWork;
    }

    /**
     * Gets the aggregation strategy method name.
     *
     * @return the aggregation strategy method name
     */
    public String getAggregationStrategyMethodName() {
        return aggregationStrategyMethodName;
    }

    /**
     * The name of the method that aggregates the replies, when the aggregationStrategy bean is a POJO. When not set,
     * Camel selects the method.
     *
     * @param aggregationStrategyMethodName the aggregation strategy method name
     */
    public void setAggregationStrategyMethodName(String aggregationStrategyMethodName) {
        this.aggregationStrategyMethodName = aggregationStrategyMethodName;
    }

    /**
     * Gets whether the aggregation strategy method allows null.
     *
     * @return true if the aggregation strategy method allows null, false otherwise
     */
    public boolean isAggregationStrategyMethodAllowNull() {
        return aggregationStrategyMethodAllowNull;
    }

    /**
     * Whether the aggregate method of a POJO or BiFunction aggregationStrategy is also called when the old exchange
     * (for the first reply) or the new exchange is null. When disabled, the other exchange is used as the result
     * without calling the method.
     *
     * @param aggregationStrategyMethodAllowNull flag to set whether the aggregation strategy method allows null
     */
    public void setAggregationStrategyMethodAllowNull(boolean aggregationStrategyMethodAllowNull) {
        this.aggregationStrategyMethodAllowNull = aggregationStrategyMethodAllowNull;
    }

    /**
     * Gets the aggregation strategy bean.
     *
     * @return the aggregation strategy bean
     */
    public AggregationStrategy getAggregationStrategyBean() {
        return aggregationStrategyBean;
    }

    /**
     * The AggregationStrategy that combines the replies of the recipients into the outgoing message, instead of
     * aggregationStrategy. By default the reply of the last recipient is used.
     *
     * @param aggregationStrategyBean the aggregation strategy bean
     */
    public void setAggregationStrategyBean(AggregationStrategy aggregationStrategyBean) {
        this.aggregationStrategyBean = aggregationStrategyBean;
    }
}
