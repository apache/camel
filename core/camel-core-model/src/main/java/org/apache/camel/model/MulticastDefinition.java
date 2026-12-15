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

import java.util.List;
import java.util.concurrent.ExecutorService;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElementRef;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.Processor;
import org.apache.camel.builder.AggregationStrategyClause;
import org.apache.camel.builder.ProcessClause;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;

/**
 * Routes the same message to multiple paths either sequentially or in parallel.
 */
@Metadata(label = "eip,routing",
          aliases = { "fan-out", "broadcast" },
          description = "Sends a copy of the message to multiple fixed endpoints, processing them sequentially or in parallel,"
                        + " and optionally aggregating their replies")
@XmlRootElement(name = "multicast")
@XmlAccessorType(XmlAccessType.FIELD)
@BodyTypes(eipOut = @BodyType(from = "steps",
                              dependsOn = "aggregationStrategy",
                              description = "What the last output ends with, unless an aggregationStrategy is set"),
           eipSteps = @BodyType(value = Carrier.UNCHANGED,
                                description = "Each output gets a copy of the body"))
public class MulticastDefinition extends OutputDefinition<MulticastDefinition>
        implements ExecutorServiceAwareDefinition<MulticastDefinition> {

    @XmlTransient
    private ExecutorService executorServiceBean;
    @XmlTransient
    private AggregationStrategy aggregationStrategyBean;
    @XmlTransient
    private Processor onPrepareProcessor;

    @XmlAttribute
    @Metadata(javaType = "org.apache.camel.AggregationStrategy",
              description = "Reference to the AggregationStrategy to assemble the replies from the multicasts"
                            + " into a single outgoing message. By default Camel uses the last reply as the outgoing message.")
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
              description = "If enabled then sending messages to the multicasts occurs concurrently."
                            + " The caller thread still waits until all messages are fully processed before it continues.")
    private String parallelProcessing;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "When enabled then the same thread is used to continue routing after the multicast is complete,"
                            + " even if parallel processing is enabled.")
    private String synchronous;
    @XmlAttribute
    @Metadata(javaType = "java.lang.Boolean",
              description = "If enabled then Camel will process replies out-of-order, in the order they come back."
                            + " If disabled, Camel will process replies in the same order as defined by the multicast.")
    private String streaming;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "If enabled then stops further multicast processing if an exception or failure occurred"
                            + " during processing of an exchange, and the caused exception will be thrown."
                            + " It also stops when the exception was handled by the error handler, such as by onException."
                            + " The default behavior is to not stop but continue processing till the end.")
    private String stopOnException;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.time.Duration", defaultValue = "0",
              description = "Total timeout in millis when using parallel processing."
                            + " If the multicast has not been able to process all replies within the given timeframe,"
                            + " then the timeout triggers and the multicast breaks out and continues."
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
              description = "Shares the unit of work with the parent and each of the multicast exchanges."
                            + " By default each multicast exchange has its own individual unit of work.")
    private String shareUnitOfWork;

    public MulticastDefinition() {
    }

    protected MulticastDefinition(MulticastDefinition source) {
        super(source);
        this.executorServiceBean = source.executorServiceBean;
        this.aggregationStrategyBean = source.aggregationStrategyBean;
        this.onPrepareProcessor = source.onPrepareProcessor;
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
    }

    @Override
    public MulticastDefinition copyDefinition() {
        return new MulticastDefinition(this);
    }

    @Override
    public List<ProcessorDefinition<?>> getOutputs() {
        return outputs;
    }

    @XmlElementRef
    @Override
    public void setOutputs(List<ProcessorDefinition<?>> outputs) {
        super.setOutputs(outputs);
    }

    @Override
    public String toString() {
        return "Multicast[" + getOutputs() + "]";
    }

    @Override
    public String getShortName() {
        return "multicast";
    }

    @Override
    public String getLabel() {
        return "multicast";
    }

    // Fluent API
    // -------------------------------------------------------------------------

    /**
     * Sets the AggregationStrategy to be used to assemble the replies from the multicasts, into a single outgoing
     * message from the Multicast using a fluent builder.
     */
    public AggregationStrategyClause<MulticastDefinition> aggregationStrategy() {
        AggregationStrategyClause<MulticastDefinition> clause = new AggregationStrategyClause<>(this);
        setAggregationStrategy(clause);
        return clause;
    }

    /**
     * Sets the AggregationStrategy to be used to assemble the replies from the multicasts, into a single outgoing
     * message from the Multicast. By default Camel will use the last reply as the outgoing message. You can also use a
     * POJO as the AggregationStrategy. If an exception is thrown from the aggregate method in the AggregationStrategy,
     * then by default, that exception is not handled by the error handler. The error handler can be enabled to react if
     * enabling the shareUnitOfWork option.
     */
    public MulticastDefinition aggregationStrategy(AggregationStrategy aggregationStrategy) {
        setAggregationStrategy(aggregationStrategy);
        return this;
    }

    /**
     * Reference to the AggregationStrategy to assemble the replies from the multicasts into a single outgoing message.
     * By default Camel uses the last reply as the outgoing message.
     */
    public MulticastDefinition aggregationStrategy(String aggregationStrategy) {
        setAggregationStrategy(aggregationStrategy);
        return this;
    }

    /**
     * The method name to use when using a POJO as the AggregationStrategy.
     *
     * @param  methodName the method name to call
     * @return            the builder
     */
    public MulticastDefinition aggregationStrategyMethodName(String methodName) {
        setAggregationStrategyMethodName(methodName);
        return this;
    }

    /**
     * If true then null is used as the oldExchange when there is no data to aggregate, when using POJOs as the
     * AggregationStrategy.
     *
     * @return the builder
     */
    public MulticastDefinition aggregationStrategyMethodAllowNull() {
        setAggregationStrategyMethodAllowNull(Boolean.toString(true));
        return this;
    }

    /**
     * If enabled then sending messages to the multicasts occurs concurrently. The caller thread still waits until all
     * messages are fully processed before it continues.
     *
     * @return the builder
     */
    public MulticastDefinition parallelProcessing() {
        setParallelProcessing(Boolean.toString(true));
        return this;
    }

    /**
     * If enabled then sending messages to the multicasts occurs concurrently. The caller thread still waits until all
     * messages are fully processed before it continues.
     *
     * @return the builder
     */
    public MulticastDefinition parallelProcessing(String parallelProcessing) {
        setParallelProcessing(parallelProcessing);
        return this;
    }

    /**
     * If enabled then sending messages to the multicasts occurs concurrently. The caller thread still waits until all
     * messages are fully processed before it continues.
     *
     * @return the builder
     */
    public MulticastDefinition parallelProcessing(boolean parallelProcessing) {
        setParallelProcessing(Boolean.toString(parallelProcessing));
        return this;
    }

    /**
     * When enabled then the same thread is used to continue routing after the multicast is complete, even if parallel
     * processing is enabled.
     *
     * @return the builder
     */
    public MulticastDefinition synchronous() {
        return synchronous(true);
    }

    /**
     * When enabled then the same thread is used to continue routing after the multicast is complete, even if parallel
     * processing is enabled.
     *
     * @return the builder
     */
    public MulticastDefinition synchronous(boolean synchronous) {
        return synchronous(Boolean.toString(synchronous));
    }

    /**
     * When enabled then the same thread is used to continue routing after the multicast is complete, even if parallel
     * processing is enabled.
     *
     * @return the builder
     */
    public MulticastDefinition synchronous(String synchronous) {
        setSynchronous(synchronous);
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
    public MulticastDefinition parallelAggregate() {
        setParallelAggregate(Boolean.toString(true));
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
    public MulticastDefinition parallelAggregate(boolean parallelAggregate) {
        setParallelAggregate(Boolean.toString(parallelAggregate));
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
    public MulticastDefinition parallelAggregate(String parallelAggregate) {
        setParallelAggregate(parallelAggregate);
        return this;
    }

    /**
     * If enabled then Camel will process replies out-of-order, in the order they come back. If disabled, Camel will
     * process replies in the same order as defined by the multicast.
     *
     * @return the builder
     */
    public MulticastDefinition streaming() {
        setStreaming(Boolean.toString(true));
        return this;
    }

    /**
     * If enabled then stops further multicast processing if an exception or failure occurred during processing of an
     * exchange, and the caused exception will be thrown. It also stops when the exception was handled by the error
     * handler, such as by onException. The default behavior is to not stop but continue processing till the end.
     *
     * @return the builder
     */
    public MulticastDefinition stopOnException() {
        return stopOnException(Boolean.toString(true));
    }

    /**
     * If enabled then stops further multicast processing if an exception or failure occurred during processing of an
     * exchange, and the caused exception will be thrown. It also stops when the exception was handled by the error
     * handler, such as by onException. The default behavior is to not stop but continue processing till the end.
     *
     * @return the builder
     */
    public MulticastDefinition stopOnException(String stopOnException) {
        setStopOnException(stopOnException);
        return this;
    }

    /**
     * To use a custom Thread Pool to be used for parallel processing. Notice if you set this option, then parallel
     * processing is automatically implied, and you do not have to enable that option as well.
     */
    @Override
    public MulticastDefinition executorService(ExecutorService executorService) {
        this.executorServiceBean = executorService;
        return this;
    }

    /**
     * Reference to a custom thread pool to use for parallel processing. Setting this option implies parallel
     * processing.
     */
    @Override
    public MulticastDefinition executorService(String executorService) {
        setExecutorService(executorService);
        return this;
    }

    /**
     * Set the {@link Processor} to use when preparing the {@link org.apache.camel.Exchange} to be send using a fluent
     * builder.
     */
    public ProcessClause<MulticastDefinition> onPrepare() {
        ProcessClause<MulticastDefinition> clause = new ProcessClause<>(this);
        this.onPrepareProcessor = clause;
        return clause;
    }

    /**
     * Uses the {@link Processor} when preparing the {@link org.apache.camel.Exchange} to be send. This can be used to
     * deep-clone messages that should be send, or any custom logic needed before the exchange is send.
     *
     * @param  onPrepare the processor
     * @return           the builder
     */
    public MulticastDefinition onPrepare(Processor onPrepare) {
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
    public MulticastDefinition onPrepare(String onPrepare) {
        setOnPrepare(onPrepare);
        return this;
    }

    /**
     * Total timeout in millis when using parallel processing. If the multicast has not been able to process all replies
     * within the given timeframe, then the timeout triggers and the multicast breaks out and continues. Tasks that are
     * still running when the timeout is reached may continue to run.
     *
     * @param  timeout timeout in millis
     * @return         the builder
     */
    public MulticastDefinition timeout(long timeout) {
        return timeout(Long.toString(timeout));
    }

    /**
     * Total timeout in millis when using parallel processing. If the multicast has not been able to process all replies
     * within the given timeframe, then the timeout triggers and the multicast breaks out and continues. Tasks that are
     * still running when the timeout is reached may continue to run.
     *
     * @param  timeout timeout in millis
     * @return         the builder
     */
    public MulticastDefinition timeout(String timeout) {
        setTimeout(timeout);
        return this;
    }

    /**
     * Shares the unit of work with the parent and each of the multicast exchanges. By default each multicast exchange
     * has its own individual unit of work.
     *
     * @return the builder.
     */
    public MulticastDefinition shareUnitOfWork() {
        setShareUnitOfWork(Boolean.toString(true));
        return this;
    }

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

    public void setAggregationStrategy(AggregationStrategy aggregationStrategy) {
        this.aggregationStrategyBean = aggregationStrategy;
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

    public String getExecutorService() {
        return executorService;
    }

    public void setExecutorService(String executorService) {
        this.executorService = executorService;
    }

    public String getTimeout() {
        return timeout;
    }

    public void setTimeout(String timeout) {
        this.timeout = timeout;
    }

    public String getShareUnitOfWork() {
        return shareUnitOfWork;
    }

    public void setShareUnitOfWork(String shareUnitOfWork) {
        this.shareUnitOfWork = shareUnitOfWork;
    }

    @Deprecated(since = "4.7.0")
    public String getParallelAggregate() {
        return parallelAggregate;
    }

    @Deprecated(since = "4.7.0")
    public void setParallelAggregate(String parallelAggregate) {
        this.parallelAggregate = parallelAggregate;
    }

    public String getOnPrepare() {
        return onPrepare;
    }

    public void setOnPrepare(String onPrepare) {
        this.onPrepare = onPrepare;
    }
}
