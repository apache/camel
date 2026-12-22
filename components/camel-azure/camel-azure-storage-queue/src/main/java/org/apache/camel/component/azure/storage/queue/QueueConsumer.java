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
package org.apache.camel.component.azure.storage.queue;

import java.io.InputStream;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;
import java.util.stream.Collectors;

import com.azure.core.util.BinaryData;
import com.azure.storage.queue.QueueServiceClient;
import com.azure.storage.queue.models.QueueMessageItem;
import com.azure.storage.queue.models.QueueStorageException;
import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.component.azure.storage.queue.client.QueueClientWrapper;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class QueueConsumer extends ScheduledBatchPollingConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(QueueConsumer.class);

    private QueueClientWrapper clientWrapper;
    // whether the WARN that the queue does not exist is logged, so it is logged once until the queue exists again
    private volatile boolean queueNotFoundLogged;

    public QueueConsumer(final QueueEndpoint endpoint, final Processor processor) {
        super(endpoint, processor);
    }

    @Override
    protected void doStart() throws Exception {
        // the client must be there before super.doStart() schedules the first poll
        clientWrapper = new QueueClientWrapper(getServiceClient().getQueueClient(getConfiguration().getQueueName()));

        super.doStart();
    }

    @Override
    protected int poll() throws Exception {
        // must reset for each poll
        shutdownRunningTask = null;
        pendingExchanges = 0;

        try {
            final List<QueueMessageItem> messageItems = clientWrapper.receiveMessages(getConfiguration().getMaxMessages(),
                    getConfiguration().getVisibilityTimeout(),
                    getConfiguration().getTimeout());

            // okay we have some response from azure so lets mark the consumer as ready
            forceConsumerAsReady();
            if (queueNotFoundLogged) {
                queueNotFoundLogged = false;
                LOG.info("The queue {} exists now, and the consumer receives its messages", getConfiguration().getQueueName());
            }

            LOG.trace("Receiving messages [{}]...", messageItems);

            final Queue<Exchange> exchanges = createExchanges(messageItems);

            return processBatch(CastUtils.cast(exchanges));
        } catch (QueueStorageException ex) {
            if (404 == ex.getStatusCode()) {
                if (!queueNotFoundLogged) {
                    queueNotFoundLogged = true;
                    LOG.warn("The queue {} does not exist (status code 404). The consumer receives no messages until the"
                             + " queue is created. This is logged once until the queue exists.",
                            getConfiguration().getQueueName());
                }
                return 0;
            } else {
                throw ex;
            }
        }
    }

    private Queue<Exchange> createExchanges(final List<QueueMessageItem> messageItems) {
        return messageItems
                .stream()
                .map(this::createExchange)
                .collect(Collectors.toCollection(LinkedList::new));
    }

    private QueueServiceClient getServiceClient() {
        return getEndpoint().getQueueServiceClient();
    }

    private QueueConfiguration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public QueueEndpoint getEndpoint() {
        return (QueueEndpoint) super.getEndpoint();
    }

    @Override
    public int processBatch(Queue<Object> exchanges) {
        final int total = exchanges.size();

        for (int index = 0; index < total && isBatchAllowed(); index++) {
            // only loop if we are started (allowed to run)
            final Exchange exchange = ObjectHelper.cast(Exchange.class, exchanges.poll());

            // add current index and total as properties
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);

            // update pending number of exchanges
            pendingExchanges = total - index - 1;

            // the message to delete once the exchange is done. It is taken now, as the route may change these headers
            // before it ends: an azure-storage-queue producer sets them to the message it sent, and a route may remove
            // the Camel headers before it calls another system
            final String messageId = QueueExchangeHeaders.getMessageIdFromHeaders(exchange);
            final String popReceipt = QueueExchangeHeaders.getPopReceiptFromHeaders(exchange);

            // add on completion to handle after work when the exchange is done
            exchange.getExchangeExtension().addOnCompletion(new Synchronization() {
                @Override
                public void onComplete(Exchange exchange) {
                    processCommit(exchange, messageId, popReceipt);
                }

                @Override
                public void onFailure(Exchange exchange) {
                    processRollback(exchange);
                }
            });

            LOG.trace("Processing exchange [{}]...", exchange);
            // use default consumer callback
            AsyncCallback cb = defaultConsumerCallback(exchange, true);
            getAsyncProcessor().process(exchange, cb);
        }
        return total;
    }

    private Exchange createExchange(final QueueMessageItem messageItem) {
        final Exchange exchange = createExchange(true);
        final Message message = exchange.getIn();

        BinaryData data = messageItem.getBody();
        InputStream is = data == null ? null : data.toStream();
        message.setBody(is);
        message.setHeaders(QueueExchangeHeaders.createQueueExchangeHeadersFromQueueMessageItem(messageItem).toMap());
        // the queue the message comes from, which names the CloudEvent source. It is not the QUEUE_NAME header, as that
        // header overrides the queue of a producer, which would then send to this queue
        message.setHeader(QueueConstants.CONSUMED_QUEUE_NAME, getConfiguration().getQueueName());

        exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
            @Override
            public void onDone(Exchange exchange) {
                IOHelper.close(is);
            }
        });

        return exchange;
    }

    /**
     * Strategy to delete the message after being processed.
     *
     * @param exchange   the exchange
     * @param messageId  the id of the message the exchange was created from
     * @param popReceipt the pop receipt the message was received with
     */
    private void processCommit(final Exchange exchange, final String messageId, final String popReceipt) {
        // a route that updates the message (operation=updateMessage) gets a new pop receipt for it, and the receipt it
        // was received with is no longer valid: the header then has the new receipt, along with the same message id
        String receipt = popReceipt;
        if (messageId != null && messageId.equals(QueueExchangeHeaders.getMessageIdFromHeaders(exchange))) {
            final String current = QueueExchangeHeaders.getPopReceiptFromHeaders(exchange);
            if (current != null) {
                receipt = current;
            }
        }
        try {
            if (LOG.isTraceEnabled()) {
                LOG.trace("Deleting message {} with pop receipt handle {}...", messageId, receipt);
            }
            clientWrapper.deleteMessage(messageId, receipt, getConfiguration().getTimeout());
        } catch (QueueStorageException ex) {
            getExceptionHandler().handleException("Error occurred during deleting message. This exception is ignored.",
                    exchange, ex);
        }
    }

    /**
     * Strategy when processing the exchange failed.
     *
     * @param exchange the exchange
     */
    private void processRollback(Exchange exchange) {
        final Exception cause = exchange.getException();
        if (cause != null) {
            getExceptionHandler().handleException(
                    "Error during processing exchange. Will attempt to process the message on next poll.", exchange, cause);
        }
    }
}
