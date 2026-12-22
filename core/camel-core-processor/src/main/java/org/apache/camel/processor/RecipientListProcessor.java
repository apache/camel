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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProducer;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Expression;
import org.apache.camel.Message;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.Route;
import org.apache.camel.StreamCache;
import org.apache.camel.spi.DataTypeAware;
import org.apache.camel.spi.NormalizedEndpointUri;
import org.apache.camel.spi.ProducerCache;
import org.apache.camel.support.AsyncProcessorConverterHelper;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.StopWatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Implements a dynamic <a href="http://camel.apache.org/recipient-list.html">Recipient List</a> pattern where the list
 * of actual endpoints to send a message exchange to is dependent on some dynamic expression.
 * <p>
 * This implementation is a specialized {@link org.apache.camel.processor.MulticastProcessor} which is based on
 * recipient lists. This implementation has to handle the fact the processors are not known at design time but evaluated
 * at runtime from the dynamic recipient list. Therefore this implementation has to at runtime lookup endpoints and
 * create producers which should act as the processors for the multicast processors which runs under the hood. Also this
 * implementation supports the asynchronous routing engine which makes the code trickier.
 */
public class RecipientListProcessor extends MulticastProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(RecipientListProcessor.class);

    private static final String IGNORE_DELIMITER_MARKER = "false";

    private boolean ignoreInvalidEndpoints;
    private final Expression expression;
    private Set<String> allowedSchemes;
    private final String delimiter;
    private final ProducerCache producerCache;
    private int cacheSize;
    // the normalized uris of the recent recipients (none when caching is disabled), created on start and detached on
    // stop, so a stopped processor keeps no uri. Each recipient reads it once and adds its uri to the cache it read. The
    // cache only saves the normalization: the allowed schemes and the endpoint are still checked on every exchange
    private volatile RecipientUriCache uriCache;

    /**
     * Class that represents each step in the recipient list to do
     * <p>
     * This implementation ensures the provided producer is being released back in the producer cache when it's done
     * using it.
     */
    static final class RecipientProcessorExchangePair implements ProcessorExchangePair {
        private static final int NEW = 0;
        private static final int BEGUN = 1;
        private static final int DONE = 2;
        private static final int RELEASED = 3;
        // used instead of the prepared processor when the pair was released before it could begin
        private static final Processor SKIP = exchange -> {
            // noop
        };

        private final AtomicInteger state = new AtomicInteger(NEW);
        private final int index;
        private final Endpoint endpoint;
        private final AsyncProducer producer;
        private final Processor prepared;
        private final Exchange exchange;
        private final ProducerCache producerCache;
        private final ExchangePattern pattern;
        private volatile ExchangePattern originalPattern;
        private final boolean prototypeEndpoint;

        private RecipientProcessorExchangePair(int index, ProducerCache producerCache, Endpoint endpoint, Producer producer,
                                               Processor prepared, Exchange exchange, ExchangePattern pattern,
                                               boolean prototypeEndpoint) {
            this.index = index;
            this.producerCache = producerCache;
            this.endpoint = endpoint;
            this.producer = AsyncProcessorConverterHelper.convert(producer);
            this.prepared = prepared;
            this.exchange = exchange;
            this.pattern = pattern;
            this.prototypeEndpoint = prototypeEndpoint;
        }

        @Override
        public int getIndex() {
            return index;
        }

        @Override
        public Exchange getExchange() {
            return exchange;
        }

        @Override
        public Producer getProducer() {
            return producer;
        }

        @Override
        public Processor getProcessor() {
            // the recipient list completed (and released the producer) before this pair could begin,
            // so it must not be sent anymore
            return state.get() == RELEASED ? SKIP : prepared;
        }

        /**
         * Claims this pair to be sent, before any event is emitted for it. Fails when the recipient list is already
         * done and has released the pair, as then it must not be sent anymore.
         */
        boolean claim() {
            if (state.compareAndSet(NEW, BEGUN)) {
                return true;
            }
            LOG.trace("RecipientProcessorExchangePair #{} not sent as the recipient list is already done: {}", index,
                    exchange);
            return false;
        }

        @Override
        public void begin() {
            // the pair has been claimed (see beforeSend), and we have already acquired and prepare the producer
            LOG.trace("RecipientProcessorExchangePair #{} begin: {}", index, exchange);
            exchange.setProperty(ExchangePropertyKey.RECIPIENT_LIST_ENDPOINT, endpoint.getEndpointUri());
            // ensure stream caching is reset
            MessageHelper.resetStreamCache(exchange.getIn());
            // if the MEP on the endpoint is different then
            if (pattern != null) {
                originalPattern = exchange.getPattern();
                LOG.trace("Using exchangePattern: {} on exchange: {}", pattern, exchange);
                exchange.setPattern(pattern);
            }
        }

        @Override
        public void done() {
            if (!state.compareAndSet(BEGUN, DONE)) {
                // not begun (released already), or done already
                return;
            }
            LOG.trace("RecipientProcessorExchangePair #{} done: {}", index, exchange);
            // preserve original MEP
            if (originalPattern != null) {
                exchange.setPattern(originalPattern);
            }
            releaseProducer(producerCache, endpoint, producer, prototypeEndpoint);
        }

        /**
         * Releases the producer of this pair when the recipient list is done before the pair was begun (such as
         * stopOnException or timeout), as then {@link #done()} is not called. If the pair has not begun yet, it will
         * not be sent anymore.
         */
        void releaseIfNotBegun() {
            if (state.compareAndSet(NEW, RELEASED)) {
                LOG.trace("RecipientProcessorExchangePair #{} released as not sent: {}", index, exchange);
                releaseProducer(producerCache, endpoint, producer, prototypeEndpoint);
            }
        }

    }

    public RecipientListProcessor(CamelContext camelContext, Route route, Expression expression, String delimiter,
                                  ProducerCache producerCache,
                                  AggregationStrategy aggregationStrategy,
                                  boolean parallelProcessing, ExecutorService executorService, boolean shutdownExecutorService,
                                  boolean streaming, boolean stopOnException,
                                  long timeout, Processor onPrepare, boolean shareUnitOfWork, boolean parallelAggregate,
                                  int cacheSize) {
        super(camelContext, route, null, aggregationStrategy, parallelProcessing, executorService, shutdownExecutorService,
              streaming, stopOnException, timeout, onPrepare,
              shareUnitOfWork, parallelAggregate, cacheSize);
        this.expression = expression;
        this.delimiter = delimiter;
        this.producerCache = producerCache;
    }

    @Override
    public int getCacheSize() {
        return cacheSize;
    }

    public void setCacheSize(int cacheSize) {
        this.cacheSize = cacheSize;
    }

    public boolean isIgnoreInvalidEndpoints() {
        return ignoreInvalidEndpoints;
    }

    public void setIgnoreInvalidEndpoints(boolean ignoreInvalidEndpoints) {
        this.ignoreInvalidEndpoints = ignoreInvalidEndpoints;
    }

    public void setAllowedSchemes(String allowedSchemes) {
        this.allowedSchemes = ProcessorHelper.parseAllowedSchemes(allowedSchemes);
    }

    @Override
    protected Iterable<ProcessorExchangePair> createProcessorExchangePairs(Exchange exchange)
            throws Exception {

        // use the evaluate expression result if exists
        Object recipientList = exchange.removeProperty(ExchangePropertyKey.EVALUATE_EXPRESSION_RESULT);
        if (recipientList == null && expression != null) {
            // fallback and evaluate the expression
            recipientList = expression.evaluate(exchange, Object.class);
        }

        // each exchange (transaction) has its own transaction context data, shared by its copies
        Map<String, Object> txData = exchange.isTransacted() ? new ConcurrentHashMap<>() : null;

        List<ProcessorExchangePair> result = new ArrayList<>();
        try {
            if (isParallelProcessing() && exchange.getIn().getBody() instanceof StreamCache) {
                recipientList = readRecipients(exchange, recipientList);
            }
            int index = 0;
            // optimize for recipient without need for using delimiter
            // (if its collection/array type)
            if (recipientList instanceof Collection<?> col) {
                for (Object recipient : col) {
                    index = doCreateProcessorExchangePairs(exchange, recipient, result, index, txData);
                }
            } else if (recipientList != null && recipientList.getClass().isArray()) {
                for (Object recipient : (Object[]) recipientList) {
                    index = doCreateProcessorExchangePairs(exchange, recipient, result, index, txData);
                }
            } else {
                // okay we have to use iterator based separated by delimiter
                Iterator<?> iter = createDelimitedIterator(recipientList);
                while (iter.hasNext()) {
                    index = doCreateProcessorExchangePairs(exchange, iter.next(), result, index, txData);
                }
            }
        } catch (Throwable e) {
            // a recipient could not be resolved (or its stream cache body not copied), so release the producers
            // acquired for the recipients before it, as the recipient list is not sent to any of them
            for (ProcessorExchangePair pair : result) {
                if (pair instanceof RecipientProcessorExchangePair rpair) {
                    rpair.releaseIfNotBegun();
                }
            }
            throw e;
        }
        return result;
    }

    private Iterator<?> createDelimitedIterator(Object recipientList) {
        if (delimiter != null && delimiter.equalsIgnoreCase(IGNORE_DELIMITER_MARKER)) {
            return ObjectHelper.createIterator(recipientList, null);
        } else {
            return ObjectHelper.createIterator(recipientList, delimiter);
        }
    }

    /**
     * Reads all the recipients before any pair is created. The stream cache body is rewound to be copied for the
     * parallel recipients, and the recipients may be read from that body (such as a tokenized body, or a lazy
     * collection), which would then be read again. Each recipient is prepared as it is read, as an iterator may reuse
     * the object it returns.
     */
    private List<Object> readRecipients(Exchange exchange, Object recipientList) throws NoTypeConversionAvailableException {
        Iterator<?> iter;
        if (recipientList instanceof Collection<?> col) {
            iter = col.iterator();
        } else if (recipientList != null && recipientList.getClass().isArray()) {
            iter = Arrays.asList((Object[]) recipientList).iterator();
        } else {
            iter = createDelimitedIterator(recipientList);
        }
        List<Object> answer = new ArrayList<>();
        while (iter.hasNext()) {
            answer.add(ProcessorHelper.prepareRecipient(exchange, iter.next(), uriCache));
        }
        return answer;
    }

    private int doCreateProcessorExchangePairs(
            Exchange exchange, Object recipient, List<ProcessorExchangePair> result, int index,
            Map<String, Object> txData)
            throws NoTypeConversionAvailableException, IOException {
        boolean prototype = cacheSize < 0;

        Endpoint endpoint;
        Producer producer;
        ExchangePattern pattern;
        final RecipientUriCache cache = uriCache;
        recipient = ProcessorHelper.prepareRecipient(exchange, recipient, cache);
        // enforce the optional allowed-schemes allow-list before the ignoreInvalidEndpoints catch (CAMEL-24298)
        ProcessorHelper.checkAllowedSchemes(allowedSchemes, recipient);
        try {
            Endpoint existing = getExistingEndpoint(exchange, recipient);
            if (existing == null) {
                endpoint = resolveEndpoint(exchange, recipient, prototype);
            } else {
                endpoint = existing;
                // we have an existing endpoint then its not a prototype scope
                prototype = false;
            }
            pattern = resolveExchangePattern(recipient);
            producer = producerCache.acquireProducer(endpoint);
        } catch (Exception e) {
            if (isIgnoreInvalidEndpoints()) {
                LOG.debug("Endpoint uri is invalid: {}. This exception will be ignored.", recipient, e);
                return index;
            } else {
                // failure so break out
                throw e;
            }
        }
        if (cache != null) {
            // keep only a uri that passed the allowed schemes and resolved to an endpoint
            cache.put(recipient);
        }

        // only an accepted recipient gets a copy, and a failing copy is not an invalid endpoint to ignore
        StreamCache streamCacheCopy;
        try {
            streamCacheCopy = copyStreamCacheForParallelRecipient(exchange, index);
        } catch (Throwable e) {
            // the producer cache gave an AsyncProducer, which the conversion returns as it is
            releaseProducer(producerCache, endpoint, AsyncProcessorConverterHelper.convert(producer), prototype);
            throw e;
        }

        // then create the exchange pair
        result.add(createProcessorExchangePair(index++, endpoint, producer, exchange, pattern, prototype, txData,
                streamCacheCopy));
        return index;
    }

    private static void releaseProducer(
            ProducerCache producerCache, Endpoint endpoint, AsyncProducer producer, boolean prototypeEndpoint) {
        try {
            // when we are done we should release back in pool
            producerCache.releaseProducer(endpoint, producer);
            // and stop prototype endpoints
            if (prototypeEndpoint) {
                ServiceHelper.stopAndShutdownService(endpoint);
            }
        } catch (Exception e) {
            LOG.debug("Error releasing producer: {}. This exception will be ignored.", producer, e);
        }
    }

    /**
     * In parallel processing the recipients run at the same time, and they cannot read one stream cache together: each
     * one would read part of it, and rewind it when it begins. So, as the Multicast EIP does, the first recipient reads
     * the stream cache of the exchange, and every other recipient reads a copy of it, with its own position
     * (CAMEL-28410).
     *
     * @return the copy for the recipient with this index, or <tt>null</tt> when it reads the body of the exchange
     */
    private StreamCache copyStreamCacheForParallelRecipient(Exchange exchange, int index) throws IOException {
        if (index > 0 && isParallelProcessing() && exchange.getIn().getBody() instanceof StreamCache streamCache) {
            // the onPrepare of an earlier recipient may have read the stream cache, and some copies start where the
            // stream cache is: no recipient has begun yet, so the stream cache can be rewound
            streamCache.reset();
            // the copy is registered with the exchange, not with the copy of the exchange the recipient gets, so that
            // the resources of a spooled stream cache are released when the exchange is done, after all the recipients
            return streamCache.copy(exchange);
        }
        return null;
    }

    /**
     * This logic is similar to MulticastProcessor but we have to return a RecipientProcessorExchangePair instead
     */
    protected ProcessorExchangePair createProcessorExchangePair(
            int index, Endpoint endpoint, Producer producer,
            Exchange exchange, ExchangePattern pattern, boolean prototypeEndpoint) {
        return createProcessorExchangePair(index, endpoint, producer, exchange, pattern, prototypeEndpoint,
                exchange.isTransacted() ? new ConcurrentHashMap<>() : null, null);
    }

    private ProcessorExchangePair createProcessorExchangePair(
            int index, Endpoint endpoint, Producer producer,
            Exchange exchange, ExchangePattern pattern, boolean prototypeEndpoint, Map<String, Object> txData,
            StreamCache streamCacheCopy) {
        // copy exchange, and do not share the unit of work
        Exchange copy = processorExchangeFactory.createCorrelatedCopy(exchange, false);
        copy.getExchangeExtension().setTransacted(exchange.isTransacted());
        if (streamCacheCopy != null) {
            // keep the data type of the body, which setBody would replace with the type of the stream cache
            Message in = copy.getIn();
            if (in instanceof DataTypeAware dataTypeAware && dataTypeAware.hasDataType()) {
                dataTypeAware.setBody(streamCacheCopy, dataTypeAware.getDataType());
            } else {
                in.setBody(streamCacheCopy);
            }
        }
        if (isParallelProcessing()) {
            // do not share JPA EntityManager in parallel mode as it is not thread-safe (CAMEL-22534)
            copy.removeProperty(Exchange.JPA_ENTITY_MANAGER);
        }

        // If we are in a transaction, set TRANSACTION_CONTEXT_DATA property for new exchanges to share txData
        // during the transaction.
        if (txData != null && copy.getProperty(Exchange.TRANSACTION_CONTEXT_DATA) == null) {
            copy.setProperty(Exchange.TRANSACTION_CONTEXT_DATA, txData);
        }

        // if we share unit of work, we need to prepare the child exchange
        if (isShareUnitOfWork()) {
            prepareSharedUnitOfWork(copy, exchange);
        }

        // set property which endpoint we send to
        setToEndpoint(copy, endpoint);

        // rework error handling to support fine grained error handling
        Route route = ExchangeHelper.getRoute(exchange);
        Processor prepared = wrapInErrorHandler(route, copy, producer);

        // invoke on prepare on the exchange if specified
        if (onPrepare != null) {
            try {
                onPrepare.process(copy);
                if (streamCacheCopy != null) {
                    // the recipient reads its body from the start anyway: rewinding the copy now closes a spool file
                    // the onPrepare opened, which would otherwise stay open until all the recipients are prepared
                    MessageHelper.resetStreamCache(copy.getIn());
                }
            } catch (Throwable e) {
                // also an Error, as for an exception: only this part fails (thrown on, it would fail the whole exchange)
                copy.setException(e);
            }
        }

        // and create the pair
        return new RecipientProcessorExchangePair(
                index, producerCache, endpoint, producer, prepared, copy, pattern, prototypeEndpoint);
    }

    @Override
    protected StopWatch beforeSend(ProcessorExchangePair pair) {
        if (pair instanceof RecipientProcessorExchangePair rpair && !rpair.claim()) {
            // the recipient list is already done and has released this pair, so it is skipped: it is not begun, its
            // processor does nothing, and no exchange sending or sent event is emitted as nothing is sent
            return null;
        }
        return super.beforeSend(pair);
    }

    @Override
    protected void doDone(
            Exchange original, Exchange subExchange, Iterable<ProcessorExchangePair> pairs,
            AsyncCallback callback, boolean doneSync, boolean forceExhaust) {
        if (pairs != null) {
            // the producers are acquired up front for all recipients, so release the producers of the recipients
            // that were not sent to, as the recipient list may be done before (such as stopOnException or timeout)
            for (ProcessorExchangePair pair : pairs) {
                if (pair instanceof RecipientProcessorExchangePair rpair) {
                    rpair.releaseIfNotBegun();
                }
            }
        }
        super.doDone(original, subExchange, pairs, callback, doneSync, forceExhaust);
    }

    protected static Object prepareRecipient(Exchange exchange, Object recipient) throws NoTypeConversionAvailableException {
        return ProcessorHelper.prepareRecipient(exchange, recipient);
    }

    protected static Endpoint getExistingEndpoint(Exchange exchange, Object recipient) {
        return ProcessorHelper.getExistingEndpoint(exchange, recipient);
    }

    protected static Endpoint resolveEndpoint(Exchange exchange, Object recipient, boolean prototype) {
        return prototype
                ? ExchangeHelper.resolvePrototypeEndpoint(exchange, recipient)
                : ExchangeHelper.resolveEndpoint(exchange, recipient);
    }

    protected ExchangePattern resolveExchangePattern(Object recipient) {
        String s = null;

        if (recipient instanceof NormalizedEndpointUri normalizedEndpointUri) {
            s = normalizedEndpointUri.getUri();
        } else if (recipient instanceof String str) {
            // trim strings as end users might have added spaces between separators
            s = str.trim();
        }
        if (s != null) {
            return EndpointHelper.resolveExchangePatternFromUrl(s);
        }

        return null;
    }

    protected static void setToEndpoint(Exchange exchange, Endpoint endpoint) {
        exchange.setProperty(ExchangePropertyKey.TO_ENDPOINT, endpoint.getEndpointUri());
    }

    @Override
    protected void doBuild() throws Exception {
        super.doBuild();
        ServiceHelper.buildService(producerCache);
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        ServiceHelper.initService(producerCache);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        ServiceHelper.startService(producerCache);
        uriCache = cacheSize < 0 ? null : new RecipientUriCache();
    }

    @Override
    protected void doStop() throws Exception {
        uriCache = null;
        ServiceHelper.stopService(producerCache);
        super.doStop();
    }

    @Override
    protected void doShutdown() throws Exception {
        ServiceHelper.stopAndShutdownService(producerCache);
        super.doShutdown();
    }

    @Override
    public String getTraceLabel() {
        return "recipientList";
    }
}
