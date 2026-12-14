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

import java.util.concurrent.ExecutorService;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.Expression;
import org.apache.camel.Processor;
import org.apache.camel.model.language.ExpressionDefinition;
import org.apache.camel.resume.ResumeStrategy;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;

/**
 * Splits a single message into many sub-messages.
 */
@Metadata(label = "aggregate,eip,routing",
          aliases = { "split", "chunk" },
          description = "Splits a message into multiple sub-messages using an expression, and processes each one individually."
                        + " Supports parallel processing and result aggregation.")
@XmlRootElement(name = "split")
@XmlAccessorType(XmlAccessType.FIELD)
@BodyTypes(eipOut = @BodyType(value = Carrier.UNCHANGED,
                              dependsOn = "aggregationStrategy",
                              description = "The body as it was before the split, unless an aggregationStrategy is set"),
           eipSteps = @BodyType(value = Carrier.UNKNOWN,
                                description = "Each part of what the expression gives, such as an element of a List or a line"
                                              + " of text"))
public class SplitDefinition extends OutputExpressionNode implements ExecutorServiceAwareDefinition<SplitDefinition> {

    @XmlTransient
    private ExecutorService executorServiceBean;
    @XmlTransient
    private AggregationStrategy aggregationStrategyBean;
    @XmlTransient
    private Processor onPrepareProcessor;
    @XmlTransient
    private ResumeStrategy resumeStrategyBean;

    @XmlAttribute
    @Metadata(defaultValue = ",",
              description = "Delimiter used in splitting messages. Can be turned off using the value false."
                            + " To force not splitting then the delimiter can be set to single to use the value as a single list."
                            + " The default value is comma.")
    private String delimiter;
    @XmlAttribute
    @Metadata(javaType = "org.apache.camel.AggregationStrategy",
              description = "Reference to the AggregationStrategy to assemble the replies from the split messages"
                            + " into a single outgoing message. By default Camel uses the original incoming message.")
    private String aggregationStrategy;
    @XmlAttribute
    @Metadata(label = "advanced",
              description = "The method name to use when using a POJO as the AggregationStrategy.")
    private String aggregationStrategyMethodName;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "If true then null is used as the oldExchange when there is no data to aggregate,"
                            + " when using POJOs as the AggregationStrategy.")
    private String aggregationStrategyMethodAllowNull;
    @Deprecated(since = "4.7.0")
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "If enabled then the aggregate method on AggregationStrategy can be called concurrently. Notice"
                            + " that this would require the implementation of AggregationStrategy to be implemented as"
                            + " thread-safe. By default this is false meaning that Camel synchronizes the call to the"
                            + " aggregate method. Though in some use-cases this can be used to achieve higher performance when"
                            + " the AggregationStrategy is implemented as thread-safe.")
    private String parallelAggregate;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "If enabled then processing each split message occurs concurrently."
                            + " The caller thread still waits until all messages are fully processed before it continues.")
    private String parallelProcessing;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "When enabled then the same thread is used to continue routing after the split is complete,"
                            + " even if parallel processing is enabled.")
    private String synchronous;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "When enabled then the splitter splits the original message on-demand,"
                            + " and each split message is processed one by one. This reduces memory usage"
                            + " as the splitter does not split all messages first."
                            + " In streaming mode the total size (exchange property CamelSplitSize) is only known on the last split message, and replies are aggregated in the order they come back.")
    private String streaming;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "If enabled then stops further split processing if an exception or failure occurred"
                            + " during processing of a split message, and the caused exception will be thrown."
                            + " It also stops when the exception was handled by the error handler, such as by onException."
                            + " The default behavior is to not stop but continue processing till the end.")
    private String stopOnException;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.time.Duration", defaultValue = "0",
              description = "Total timeout in millis when using parallel processing."
                            + " If the splitter has not been able to process all replies within the given timeframe,"
                            + " then the timeout triggers and the splitter breaks out and continues."
                            + " Tasks that are still running when the timeout is reached may continue to run.")
    private String timeout;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.util.concurrent.ExecutorService",
              description = "Reference to a custom thread pool to use for parallel processing."
                            + " Setting this option implies parallel processing.")
    private String executorService;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.Processor",
              description = "Reference to a processor for preparing the exchange to be sent."
                            + " Can be used to deep-clone messages that should be sent.")
    private String onPrepare;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Shares the unit of work with the parent and each of the split messages."
                            + " By default each split exchange has its own individual unit of work.")
    private String shareUnitOfWork;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Integer",
              description = "Groups N split messages into a single message with a java.util.List body. This allows"
                            + " processing items in chunks instead of one at a time.")
    private String group;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Double",
              description = "Sets the error threshold as a fraction (0.0-1.0) of failed items before aborting the split"
                            + " operation. For example, 0.1 means abort if more than 10% of items fail. When the threshold is"
                            + " exceeded, a org.apache.camel.CamelExchangeException is thrown. This option is mutually"
                            + " exclusive with stopOnException. When set, individual item failures are tracked but processing"
                            + " continues until the threshold is exceeded. Note: When combined with parallelProcessing, the"
                            + " failure ratio may vary between runs because parallel items complete in non-deterministic"
                            + " order. For deterministic abort behavior with parallel processing, prefer maxFailedRecords"
                            + " (absolute count) over errorThreshold (ratio).")
    private String errorThreshold;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Integer",
              description = "Sets the maximum number of failed records before aborting the split operation. When the count"
                            + " is exceeded, a org.apache.camel.CamelExchangeException is thrown. This option is mutually"
                            + " exclusive with stopOnException. Can be combined with errorThreshold: processing aborts when"
                            + " either threshold is exceeded.")
    private String maxFailedRecords;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.resume.ResumeStrategy",
              description = "Sets a ResumeStrategy for resume-from-last-position support. The watermark key must also be"
                            + " configured via watermarkKey.")
    private String resumeStrategy;
    @XmlAttribute
    @Metadata(label = "advanced",
              description = "Sets the key to use in the watermark store.")
    private String watermarkKey;
    @XmlAttribute
    @Metadata(label = "advanced",
              description = "Sets a Simple expression to evaluate on each completed sub-exchange to determine the new"
                            + " watermark value. When set, enables value-based watermarking instead of index-based. The"
                            + " expression is evaluated using the Simple language.")
    private String watermarkExpression;

    public SplitDefinition() {
    }

    public SplitDefinition(SplitDefinition source) {
        super(source);
        this.executorServiceBean = source.executorServiceBean;
        this.aggregationStrategyBean = source.aggregationStrategyBean;
        this.onPrepareProcessor = source.onPrepareProcessor;
        this.delimiter = source.delimiter;
        this.aggregationStrategy = source.aggregationStrategy;
        this.aggregationStrategyMethodName = source.aggregationStrategyMethodName;
        this.aggregationStrategyMethodAllowNull = source.aggregationStrategyMethodAllowNull;
        this.parallelAggregate = source.parallelAggregate;
        this.parallelProcessing = source.parallelProcessing;
        this.synchronous = source.synchronous;
        this.streaming = source.streaming;
        this.stopOnException = source.stopOnException;
        this.timeout = source.timeout;
        this.executorService = source.executorService;
        this.onPrepare = source.onPrepare;
        this.shareUnitOfWork = source.shareUnitOfWork;
        this.group = source.group;
        this.errorThreshold = source.errorThreshold;
        this.maxFailedRecords = source.maxFailedRecords;
        this.resumeStrategyBean = source.resumeStrategyBean;
        this.resumeStrategy = source.resumeStrategy;
        this.watermarkKey = source.watermarkKey;
        this.watermarkExpression = source.watermarkExpression;
    }

    public SplitDefinition(Expression expression) {
        super(expression);
    }

    public SplitDefinition(ExpressionDefinition expression) {
        super(expression);
    }

    @Override
    public SplitDefinition copyDefinition() {
        return new SplitDefinition(this);
    }

    @Override
    public String toString() {
        return "Split[" + getExpression() + " -> " + getOutputs() + "]";
    }

    @Override
    public String getShortName() {
        return "split";
    }

    @Override
    public String getLabel() {
        return "split[" + getExpression() + "]";
    }

    // Fluent API
    // -------------------------------------------------------------------------

    /**
     * Delimiter used in splitting messages. Can be turned off using the value false. To force not splitting then the
     * delimiter can be set to single to use the value as a single list. The default value is comma.
     *
     * @param  delimiter the delimiter
     * @return           the builder
     */
    public SplitDefinition delimiter(String delimiter) {
        setDelimiter(delimiter);
        return this;
    }

    /**
     * Sets the AggregationStrategy to be used to assemble the replies from the split messages, into a single outgoing
     * message from the Splitter. By default Camel will use the original incoming message to the splitter (leave it
     * unchanged). You can also use a POJO as the AggregationStrategy
     */
    public SplitDefinition aggregationStrategy(AggregationStrategy aggregationStrategy) {
        this.aggregationStrategyBean = aggregationStrategy;
        return this;
    }

    /**
     * Reference to the AggregationStrategy to assemble the replies from the split messages into a single outgoing
     * message. By default Camel uses the original incoming message.
     */
    public SplitDefinition aggregationStrategy(String aggregationStrategy) {
        setAggregationStrategy(aggregationStrategy);
        return this;
    }

    /**
     * The method name to use when using a POJO as the AggregationStrategy.
     *
     * @param  methodName the method name to call
     * @return            the builder
     */
    public SplitDefinition aggregationStrategyMethodName(String methodName) {
        setAggregationStrategyMethodName(methodName);
        return this;
    }

    /**
     * If true then null is used as the oldExchange when there is no data to aggregate, when using POJOs as the
     * AggregationStrategy.
     *
     * @return the builder
     */
    public SplitDefinition aggregationStrategyMethodAllowNull() {
        return aggregationStrategyMethodAllowNull(true);
    }

    /**
     * If true then null is used as the oldExchange when there is no data to aggregate, when using POJOs as the
     * AggregationStrategy.
     *
     * @return the builder
     */
    public SplitDefinition aggregationStrategyMethodAllowNull(boolean aggregationStrategyMethodAllowNull) {
        return aggregationStrategyMethodAllowNull(Boolean.toString(aggregationStrategyMethodAllowNull));
    }

    /**
     * If true then null is used as the oldExchange when there is no data to aggregate, when using POJOs as the
     * AggregationStrategy.
     *
     * @return the builder
     */
    public SplitDefinition aggregationStrategyMethodAllowNull(String aggregationStrategyMethodAllowNull) {
        setAggregationStrategyMethodAllowNull(aggregationStrategyMethodAllowNull);
        return this;
    }

    /**
     * If enabled then processing each split message occurs concurrently. The caller thread still waits until all
     * messages are fully processed before it continues.
     *
     * @return the builder
     */
    public SplitDefinition parallelProcessing() {
        return parallelProcessing(true);
    }

    /**
     * If enabled then processing each split message occurs concurrently. The caller thread still waits until all
     * messages are fully processed before it continues.
     *
     * @return the builder
     */
    public SplitDefinition parallelProcessing(boolean parallelProcessing) {
        return parallelProcessing(Boolean.toString(parallelProcessing));
    }

    /**
     * If enabled then processing each split message occurs concurrently. The caller thread still waits until all
     * messages are fully processed before it continues.
     *
     * @return the builder
     */
    public SplitDefinition parallelProcessing(String parallelProcessing) {
        setParallelProcessing(parallelProcessing);
        return this;
    }

    /**
     * If enabled then the aggregate method on AggregationStrategy can be called concurrently. Notice that this would
     * require the implementation of AggregationStrategy to be implemented as thread-safe. By default this is false
     * meaning that Camel synchronizes the call to the aggregate method. Though in some use-cases this can be used to
     * achieve higher performance when the AggregationStrategy is implemented as thread-safe.
     *
     * @return the builder
     */
    @Deprecated(since = "4.7.0")
    public SplitDefinition parallelAggregate() {
        return parallelAggregate(true);
    }

    /**
     * If enabled then the aggregate method on AggregationStrategy can be called concurrently. Notice that this would
     * require the implementation of AggregationStrategy to be implemented as thread-safe. By default this is false
     * meaning that Camel synchronizes the call to the aggregate method. Though in some use-cases this can be used to
     * achieve higher performance when the AggregationStrategy is implemented as thread-safe.
     *
     * @return the builder
     */
    @Deprecated(since = "4.7.0")
    public SplitDefinition parallelAggregate(boolean parallelAggregate) {
        return parallelAggregate(Boolean.toString(parallelAggregate));
    }

    /**
     * If enabled then the aggregate method on AggregationStrategy can be called concurrently. Notice that this would
     * require the implementation of AggregationStrategy to be implemented as thread-safe. By default this is false
     * meaning that Camel synchronizes the call to the aggregate method. Though in some use-cases this can be used to
     * achieve higher performance when the AggregationStrategy is implemented as thread-safe.
     *
     * @return the builder
     */
    @Deprecated(since = "4.7.0")
    public SplitDefinition parallelAggregate(String parallelAggregate) {
        setParallelAggregate(parallelAggregate);
        return this;
    }

    /**
     * When enabled then the same thread is used to continue routing after the split is complete, even if parallel
     * processing is enabled.
     *
     * @return the builder
     */
    public SplitDefinition synchronous() {
        return synchronous(true);
    }

    /**
     * When enabled then the same thread is used to continue routing after the split is complete, even if parallel
     * processing is enabled.
     *
     * @return the builder
     */
    public SplitDefinition synchronous(boolean synchronous) {
        return synchronous(Boolean.toString(synchronous));
    }

    /**
     * When enabled then the same thread is used to continue routing after the split is complete, even if parallel
     * processing is enabled.
     *
     * @return the builder
     */
    public SplitDefinition synchronous(String synchronous) {
        setSynchronous(synchronous);
        return this;
    }

    /**
     * When enabled then the splitter splits the original message on-demand, and each split message is processed one by
     * one. This reduces memory usage as the splitter does not split all messages first. In streaming mode the total
     * size (exchange property CamelSplitSize) is only known on the last split message, and replies are aggregated in
     * the order they come back.
     *
     * @return the builder
     */
    public SplitDefinition streaming() {
        return streaming(true);
    }

    /**
     * When enabled then the splitter splits the original message on-demand, and each split message is processed one by
     * one. This reduces memory usage as the splitter does not split all messages first. In streaming mode the total
     * size (exchange property CamelSplitSize) is only known on the last split message, and replies are aggregated in
     * the order they come back.
     *
     * @return the builder
     */
    public SplitDefinition streaming(boolean streaming) {
        return streaming(Boolean.toString(streaming));
    }

    /**
     * When enabled then the splitter splits the original message on-demand, and each split message is processed one by
     * one. This reduces memory usage as the splitter does not split all messages first. In streaming mode the total
     * size (exchange property CamelSplitSize) is only known on the last split message, and replies are aggregated in
     * the order they come back.
     *
     * @return the builder
     */
    public SplitDefinition streaming(String streaming) {
        setStreaming(streaming);
        return this;
    }

    /**
     * If enabled then stops further split processing if an exception or failure occurred during processing of a split
     * message, and the caused exception will be thrown. It also stops when the exception was handled by the error
     * handler, such as by onException. The default behavior is to not stop but continue processing till the end.
     *
     * @return the builder
     */
    public SplitDefinition stopOnException() {
        return stopOnException(true);
    }

    /**
     * If enabled then stops further split processing if an exception or failure occurred during processing of a split
     * message, and the caused exception will be thrown. It also stops when the exception was handled by the error
     * handler, such as by onException. The default behavior is to not stop but continue processing till the end.
     *
     * @return the builder
     */
    public SplitDefinition stopOnException(boolean stopOnException) {
        return stopOnException(Boolean.toString(stopOnException));
    }

    /**
     * If enabled then stops further split processing if an exception or failure occurred during processing of a split
     * message, and the caused exception will be thrown. It also stops when the exception was handled by the error
     * handler, such as by onException. The default behavior is to not stop but continue processing till the end.
     *
     * @return the builder
     */
    public SplitDefinition stopOnException(String stopOnException) {
        setStopOnException(stopOnException);
        return this;
    }

    /**
     * To use a custom Thread Pool to be used for parallel processing. Notice if you set this option, then parallel
     * processing is automatically implied, and you do not have to enable that option as well.
     */
    @Override
    public SplitDefinition executorService(ExecutorService executorService) {
        this.executorServiceBean = executorService;
        return this;
    }

    /**
     * Reference to a custom thread pool to use for parallel processing. Setting this option implies parallel
     * processing.
     */
    @Override
    public SplitDefinition executorService(String executorService) {
        setExecutorService(executorService);
        return this;
    }

    /**
     * Uses the {@link Processor} when preparing the {@link org.apache.camel.Exchange} to be sent. This can be used to
     * deep-clone messages that should be sent, or any custom logic needed before the exchange is sent.
     *
     * @param  onPrepare the processor
     * @return           the builder
     */
    public SplitDefinition onPrepare(Processor onPrepare) {
        this.onPrepareProcessor = onPrepare;
        return this;
    }

    /**
     * Reference to a processor for preparing the exchange to be sent. Can be used to deep-clone messages that should be
     * sent.
     *
     * @param  onPrepare reference to the processor to lookup in the {@link org.apache.camel.spi.Registry}
     * @return           the builder
     */
    public SplitDefinition onPrepare(String onPrepare) {
        setOnPrepare(onPrepare);
        return this;
    }

    /**
     * Total timeout in millis when using parallel processing. If the splitter has not been able to process all replies
     * within the given timeframe, then the timeout triggers and the splitter breaks out and continues. Tasks that are
     * still running when the timeout is reached may continue to run.
     *
     * @param  timeout timeout in millis
     * @return         the builder
     */
    public SplitDefinition timeout(long timeout) {
        return timeout(Long.toString(timeout));
    }

    /**
     * Total timeout in millis when using parallel processing. If the splitter has not been able to process all replies
     * within the given timeframe, then the timeout triggers and the splitter breaks out and continues. Tasks that are
     * still running when the timeout is reached may continue to run.
     *
     * @param  timeout timeout in millis
     * @return         the builder
     */
    public SplitDefinition timeout(String timeout) {
        setTimeout(timeout);
        return this;
    }

    /**
     * Shares the unit of work with the parent and each of the split messages. By default each split exchange has its
     * own individual unit of work.
     *
     * @return the builder.
     */
    public SplitDefinition shareUnitOfWork() {
        return shareUnitOfWork(true);
    }

    /**
     * Shares the unit of work with the parent and each of the split messages. By default each split exchange has its
     * own individual unit of work.
     *
     * @return the builder.
     */
    public SplitDefinition shareUnitOfWork(boolean shareUnitOfWork) {
        return shareUnitOfWork(Boolean.toString(shareUnitOfWork));
    }

    /**
     * Shares the unit of work with the parent and each of the split messages. By default each split exchange has its
     * own individual unit of work.
     *
     * @return the builder.
     */
    public SplitDefinition shareUnitOfWork(String shareUnitOfWork) {
        setShareUnitOfWork(shareUnitOfWork);
        return this;
    }

    /**
     * Groups N split messages into a single message with a java.util.List body. This allows processing items in chunks
     * instead of one at a time.
     *
     * @param  group the number of items per group
     * @return       the builder
     */
    public SplitDefinition group(int group) {
        return group(Integer.toString(group));
    }

    /**
     * Groups N split messages into a single message with a java.util.List body. This allows processing items in chunks
     * instead of one at a time.
     *
     * @param  group the number of items per group
     * @return       the builder
     */
    public SplitDefinition group(String group) {
        setGroup(group);
        return this;
    }

    /**
     * Sets the error threshold as a fraction (0.0-1.0) of failed items before aborting the split operation. For
     * example, 0.1 means abort if more than 10% of items fail. When the threshold is exceeded, a
     * org.apache.camel.CamelExchangeException is thrown. This option is mutually exclusive with stopOnException. When
     * set, individual item failures are tracked but processing continues until the threshold is exceeded. Note: When
     * combined with parallelProcessing, the failure ratio may vary between runs because parallel items complete in
     * non-deterministic order. For deterministic abort behavior with parallel processing, prefer maxFailedRecords
     * (absolute count) over errorThreshold (ratio).
     *
     * @param  errorThreshold the failure ratio threshold (0.0-1.0)
     * @return                the builder
     */
    public SplitDefinition errorThreshold(double errorThreshold) {
        return errorThreshold(Double.toString(errorThreshold));
    }

    /**
     * Sets the error threshold as a fraction (0.0-1.0) of failed items before aborting the split operation. For
     * example, 0.1 means abort if more than 10% of items fail. When the threshold is exceeded, a
     * org.apache.camel.CamelExchangeException is thrown. This option is mutually exclusive with stopOnException. When
     * set, individual item failures are tracked but processing continues until the threshold is exceeded. Note: When
     * combined with parallelProcessing, the failure ratio may vary between runs because parallel items complete in
     * non-deterministic order. For deterministic abort behavior with parallel processing, prefer maxFailedRecords
     * (absolute count) over errorThreshold (ratio).
     *
     * @param  errorThreshold the failure ratio threshold (0.0-1.0)
     * @return                the builder
     */
    public SplitDefinition errorThreshold(String errorThreshold) {
        setErrorThreshold(errorThreshold);
        return this;
    }

    /**
     * Sets the maximum number of failed records before aborting the split operation. When the count is exceeded, a
     * org.apache.camel.CamelExchangeException is thrown. This option is mutually exclusive with stopOnException. Can be
     * combined with errorThreshold: processing aborts when either threshold is exceeded.
     *
     * @param  maxFailedRecords the maximum number of allowed failures
     * @return                  the builder
     */
    public SplitDefinition maxFailedRecords(int maxFailedRecords) {
        return maxFailedRecords(Integer.toString(maxFailedRecords));
    }

    /**
     * Sets the maximum number of failed records before aborting the split operation. When the count is exceeded, a
     * org.apache.camel.CamelExchangeException is thrown. This option is mutually exclusive with stopOnException. Can be
     * combined with errorThreshold: processing aborts when either threshold is exceeded.
     *
     * @param  maxFailedRecords the maximum number of allowed failures
     * @return                  the builder
     */
    public SplitDefinition maxFailedRecords(String maxFailedRecords) {
        setMaxFailedRecords(maxFailedRecords);
        return this;
    }

    /**
     * Sets a {@link ResumeStrategy} and key for resume-from-last-position support. When configured, the Splitter tracks
     * progress and can skip already-processed items on subsequent runs.
     * <p>
     * With index-based watermarking (no {@code watermarkExpression}), items up to the stored index are automatically
     * skipped. With value-based watermarking (with {@code watermarkExpression}), the stored value is exposed as an
     * exchange property ({@link org.apache.camel.Exchange#SPLIT_WATERMARK}) for upstream filtering.
     * <p>
     * The watermark is only updated on successful completion — aborted runs preserve the previous watermark to allow
     * retry.
     *
     * @param  strategy the ResumeStrategy to persist watermark state
     * @param  key      the key to use in the strategy
     * @return          the builder
     */
    public SplitDefinition resumeStrategy(ResumeStrategy strategy, String key) {
        this.resumeStrategyBean = strategy;
        setWatermarkKey(key);
        return this;
    }

    /**
     * Sets a {@link ResumeStrategy} for resume-from-last-position support. The watermark key must also be configured
     * via {@link #watermarkKey(String)}.
     *
     * @param  strategy the ResumeStrategy to persist watermark state
     * @return          the builder
     */
    public SplitDefinition resumeStrategy(ResumeStrategy strategy) {
        this.resumeStrategyBean = strategy;
        return this;
    }

    /**
     * Sets a ResumeStrategy for resume-from-last-position support. The watermark key must also be configured via
     * watermarkKey.
     *
     * @param  resumeStrategy reference to the strategy bean
     * @return                the builder
     */
    public SplitDefinition resumeStrategy(String resumeStrategy) {
        setResumeStrategy(resumeStrategy);
        return this;
    }

    /**
     * Sets the key to use in the watermark store.
     *
     * @param  watermarkKey the key
     * @return              the builder
     */
    public SplitDefinition watermarkKey(String watermarkKey) {
        setWatermarkKey(watermarkKey);
        return this;
    }

    /**
     * Sets a Simple expression to evaluate on each completed sub-exchange to determine the new watermark value. When
     * set, enables value-based watermarking instead of index-based. The expression is evaluated using the Simple
     * language.
     *
     * @param  watermarkExpression the Simple expression
     * @return                     the builder
     */
    public SplitDefinition watermarkExpression(String watermarkExpression) {
        setWatermarkExpression(watermarkExpression);
        return this;
    }

    // Properties
    // -------------------------------------------------------------------------

    public AggregationStrategy getAggregationStrategyBean() {
        return aggregationStrategyBean;
    }

    public Processor getOnPrepareProcessor() {
        return onPrepareProcessor;
    }

    @Override
    public ExecutorService getExecutorServiceBean() {
        return executorServiceBean;
    }

    @Override
    public String getExecutorServiceRef() {
        return executorService;
    }

    @Override
    @Metadata(required = true,
              description = "The expression that returns the value to use for splitting. The result can be an Iterator, Iterable, Array, Collection, Map, NodeList, or a delimited String.")
    public void setExpression(ExpressionDefinition expression) {
        // override to include javadoc what the expression is used for
        super.setExpression(expression);
    }

    public String getDelimiter() {
        return delimiter;
    }

    public void setDelimiter(String delimiter) {
        this.delimiter = delimiter;
    }

    public String getParallelProcessing() {
        return parallelProcessing;
    }

    public void setParallelProcessing(String parallelProcessing) {
        this.parallelProcessing = parallelProcessing;
    }

    public String getSynchronous() {
        return synchronous;
    }

    public void setSynchronous(String synchronous) {
        this.synchronous = synchronous;
    }

    public String getStreaming() {
        return streaming;
    }

    public void setStreaming(String streaming) {
        this.streaming = streaming;
    }

    @Deprecated(since = "4.7.0")
    public String getParallelAggregate() {
        return parallelAggregate;
    }

    @Deprecated(since = "4.7.0")
    public void setParallelAggregate(String parallelAggregate) {
        this.parallelAggregate = parallelAggregate;
    }

    public String getStopOnException() {
        return stopOnException;
    }

    public void setStopOnException(String stopOnException) {
        this.stopOnException = stopOnException;
    }

    public String getAggregationStrategy() {
        return aggregationStrategy;
    }

    public void setAggregationStrategy(String aggregationStrategy) {
        this.aggregationStrategy = aggregationStrategy;
    }

    public void setAggregationStrategy(AggregationStrategy aggregationStrategyBean) {
        this.aggregationStrategyBean = aggregationStrategyBean;
    }

    public String getAggregationStrategyMethodName() {
        return aggregationStrategyMethodName;
    }

    public void setAggregationStrategyMethodName(String aggregationStrategyMethodName) {
        this.aggregationStrategyMethodName = aggregationStrategyMethodName;
    }

    public String getAggregationStrategyMethodAllowNull() {
        return aggregationStrategyMethodAllowNull;
    }

    public void setAggregationStrategyMethodAllowNull(String aggregationStrategyMethodAllowNull) {
        this.aggregationStrategyMethodAllowNull = aggregationStrategyMethodAllowNull;
    }

    public String getTimeout() {
        return timeout;
    }

    public void setTimeout(String timeout) {
        this.timeout = timeout;
    }

    public String getOnPrepare() {
        return onPrepare;
    }

    public void setOnPrepare(String onPrepare) {
        this.onPrepare = onPrepare;
    }

    public String getShareUnitOfWork() {
        return shareUnitOfWork;
    }

    public void setShareUnitOfWork(String shareUnitOfWork) {
        this.shareUnitOfWork = shareUnitOfWork;
    }

    public String getExecutorService() {
        return executorService;
    }

    public void setExecutorService(String executorService) {
        this.executorService = executorService;
    }

    public String getGroup() {
        return group;
    }

    /**
     * Groups N split messages into a single message with a java.util.List body. This allows processing items in chunks
     * instead of one at a time.
     */
    public void setGroup(String group) {
        this.group = group;
    }

    public String getErrorThreshold() {
        return errorThreshold;
    }

    /**
     * Sets the error threshold as a fraction (0.0-1.0) of failed items before aborting the split operation. For
     * example, 0.1 means abort if more than 10% of items fail. When the threshold is exceeded, a
     * org.apache.camel.CamelExchangeException is thrown. This option is mutually exclusive with stopOnException. When
     * set, individual item failures are tracked but processing continues until the threshold is exceeded. Note: When
     * combined with parallelProcessing, the failure ratio may vary between runs because parallel items complete in
     * non-deterministic order. For deterministic abort behavior with parallel processing, prefer maxFailedRecords
     * (absolute count) over errorThreshold (ratio).
     */
    public void setErrorThreshold(String errorThreshold) {
        this.errorThreshold = errorThreshold;
    }

    public String getMaxFailedRecords() {
        return maxFailedRecords;
    }

    /**
     * Sets the maximum number of failed records before aborting the split operation. When the count is exceeded, a
     * org.apache.camel.CamelExchangeException is thrown. This option is mutually exclusive with stopOnException. Can be
     * combined with errorThreshold: processing aborts when either threshold is exceeded.
     */
    public void setMaxFailedRecords(String maxFailedRecords) {
        this.maxFailedRecords = maxFailedRecords;
    }

    public ResumeStrategy getResumeStrategyBean() {
        return resumeStrategyBean;
    }

    public String getResumeStrategy() {
        return resumeStrategy;
    }

    /**
     * Sets a ResumeStrategy for resume-from-last-position support. The watermark key must also be configured via
     * watermarkKey.
     */
    public void setResumeStrategy(String resumeStrategy) {
        this.resumeStrategy = resumeStrategy;
    }

    public String getWatermarkKey() {
        return watermarkKey;
    }

    /**
     * Sets the key to use in the watermark store.
     */
    public void setWatermarkKey(String watermarkKey) {
        this.watermarkKey = watermarkKey;
    }

    public String getWatermarkExpression() {
        return watermarkExpression;
    }

    /**
     * Sets a Simple expression to evaluate on each completed sub-exchange to determine the new watermark value. When
     * set, enables value-based watermarking instead of index-based. The expression is evaluated using the Simple
     * language.
     */
    public void setWatermarkExpression(String watermarkExpression) {
        this.watermarkExpression = watermarkExpression;
    }
}
