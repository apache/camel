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
package org.apache.camel.component.alibaba.mns;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;

import com.aliyun.mns.client.CloudQueue;
import com.aliyun.mns.client.MNSClient;
import com.aliyun.mns.model.Message;
import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.component.alibaba.mns.constants.MNSHeaders;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MNSConsumer extends ScheduledBatchPollingConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(MNSConsumer.class);

    // whether the endpoint counts this consumer, so that doStop releases the client only after doStart retained it
    private volatile boolean clientRetained;

    public MNSConsumer(MNSEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
    }

    @Override
    protected void doStart() throws Exception {
        getEndpoint().retainClient();
        clientRetained = true;
        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        try {
            super.doStop();
        } finally {
            if (clientRetained) {
                clientRetained = false;
                getEndpoint().releaseClient();
            }
        }
    }

    @Override
    protected int poll() throws Exception {
        shutdownRunningTask = null;
        pendingExchanges = 0;

        MNSEndpoint endpoint = getEndpoint();
        MNSClient client = endpoint.initClient();

        CloudQueue queue = client.getQueueRef(endpoint.getQueueName());
        List<Message> messages = receiveMessages(queue, endpoint.getMaxMessagesPerPoll(), endpoint.getWaitSeconds());

        forceConsumerAsReady();

        if (messages.isEmpty()) {
            return 0;
        }

        Queue<Exchange> exchanges = createExchanges(messages);
        return processBatch(CastUtils.cast(exchanges));
    }

    private List<Message> receiveMessages(CloudQueue queue, int maxMessagesPerPoll, int waitSeconds) throws Exception {
        int maxMessages = Math.max(1, maxMessagesPerPoll);
        List<Message> messages = new ArrayList<>();

        if (maxMessages == 1) {
            Message message = waitSeconds > 0 ? queue.popMessage(waitSeconds) : queue.popMessage();
            if (message != null) {
                messages.add(message);
            }
            return messages;
        }

        List<Message> batch = waitSeconds > 0
                ? queue.batchPopMessage(maxMessages, waitSeconds)
                : queue.batchPopMessage(maxMessages);
        if (batch != null) {
            messages.addAll(batch);
        }
        return messages;
    }

    protected Queue<Exchange> createExchanges(List<Message> messages) {
        Queue<Exchange> answer = new LinkedList<>();
        for (Message message : messages) {
            if (ObjectHelper.isNotEmpty(message)) {
                answer.add(createExchange(message));
            }
        }
        return answer;
    }

    private Exchange createExchange(Message message) {
        Exchange exchange = createExchange(true);
        org.apache.camel.Message camelMessage = exchange.getIn();
        // the text of the message, or its bytes when they are not UTF-8 text, such as a byte[] or a file the producer sent
        camelMessage.setBody(MNSUtils.resolveReceivedBody(message));
        camelMessage.setHeader(MNSHeaders.MESSAGE_ID, message.getMessageId());
        camelMessage.setHeader(MNSHeaders.RECEIPT_HANDLE, message.getReceiptHandle());
        camelMessage.setHeader(MNSHeaders.MESSAGE_BODY_MD5, message.getMessageBodyMD5());
        camelMessage.setHeader(MNSHeaders.DEQUEUE_COUNT, message.getDequeueCount());
        camelMessage.setHeader(MNSHeaders.ENQUEUE_TIME, message.getEnqueueTime());
        camelMessage.setHeader(MNSHeaders.NEXT_VISIBLE_TIME, message.getNextVisibleTime());
        camelMessage.setHeader(MNSHeaders.FIRST_DEQUEUE_TIME, message.getFirstDequeueTime());
        camelMessage.setHeader(MNSHeaders.PRIORITY, message.getPriority());
        return exchange;
    }

    @Override
    public int processBatch(Queue<Object> exchanges) throws Exception {
        int total = exchanges.size();

        for (int index = 0; index < total && isBatchAllowed(); index++) {
            final Exchange exchange = ObjectHelper.cast(Exchange.class, exchanges.poll());
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);

            pendingExchanges = total - index - 1;

            // the receipt handle to delete the message with once the exchange is done. It is taken now, as the route
            // may remove the headers or replace the message before it ends
            final String receiptHandle = exchange.getIn().getHeader(MNSHeaders.RECEIPT_HANDLE, String.class);
            exchange.getExchangeExtension().addOnCompletion(new Synchronization() {
                @Override
                public void onComplete(Exchange exchange) {
                    processCommit(exchange, receiptHandle);
                }

                @Override
                public void onFailure(Exchange exchange) {
                    processRollback(exchange);
                }

                @Override
                public String toString() {
                    return "MNSConsumerOnCompletion";
                }
            });

            AsyncCallback callback = defaultConsumerCallback(exchange, true);
            getAsyncProcessor().process(exchange, callback);
        }

        return total;
    }

    /**
     * Strategy to delete the message after being processed, with the receipt handle of the
     * {@link MNSHeaders#RECEIPT_HANDLE} header.
     *
     * @param      exchange the exchange
     * @deprecated          use {@link #processCommit(Exchange, String)}, which the consumer calls instead
     */
    @Deprecated(since = "4.24.0")
    protected void processCommit(Exchange exchange) {
        processCommit(exchange, exchange.getIn().getHeader(MNSHeaders.RECEIPT_HANDLE, String.class));
    }

    /**
     * Strategy to delete the message after being processed.
     *
     * @param exchange      the exchange
     * @param receiptHandle the receipt handle the message of the exchange was received with
     */
    protected void processCommit(Exchange exchange, String receiptHandle) {
        if (!getEndpoint().isDeleteAfterRead()) {
            return;
        }
        try {
            if (ObjectHelper.isEmpty(receiptHandle)) {
                return;
            }
            // the delete does not create a client, as a client created on a stopped endpoint could stay open
            MNSClient client = getEndpoint().getMnsClient();
            if (client == null) {
                throw new IllegalStateException(
                        "The endpoint has no client to delete the message with. The message becomes visible again after"
                                                + " the visibility timeout of the queue.");
            }
            CloudQueue queue = client.getQueueRef(getEndpoint().getQueueName());
            queue.deleteMessage(receiptHandle);
        } catch (Exception e) {
            getExceptionHandler().handleException("Error occurred during deleting MNS message. This exception is ignored.",
                    exchange, e);
        }
    }

    protected void processRollback(Exchange exchange) {
        Exception cause = exchange.getException();
        if (ObjectHelper.isNotEmpty(cause)) {
            getExceptionHandler().handleException(
                    "Error during processing MNS exchange. Will attempt to process the message on next poll.", exchange,
                    cause);
        }
    }

    @Override
    public MNSEndpoint getEndpoint() {
        return (MNSEndpoint) super.getEndpoint();
    }
}
