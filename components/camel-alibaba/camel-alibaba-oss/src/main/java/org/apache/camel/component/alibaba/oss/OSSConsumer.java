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
package org.apache.camel.component.alibaba.oss;

import java.io.Closeable;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.exceptions.ServiceException;
import com.aliyun.sdk.service.oss2.models.DeleteObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import com.aliyun.sdk.service.oss2.utils.IOUtils;
import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OSSConsumer extends ScheduledBatchPollingConsumer {
    private static final Logger LOG = LoggerFactory.getLogger(OSSConsumer.class);

    private final OSSEndpoint endpoint;
    // objects whose exchanges are being processed, which a later poll must not consume again
    private final Set<String> inProgress = ConcurrentHashMap.newKeySet();
    private OSSClient ossClient;
    private String continuationToken;

    public OSSConsumer(OSSEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        if (ObjectHelper.isEmpty(endpoint.getBucketName())) {
            throw new IllegalArgumentException("Bucket name is mandatory to consume objects");
        }

        // the client must be set before super.doStart() starts the scheduler, which may poll right away
        this.ossClient = this.endpoint.initClient();

        super.doStart();
    }

    @Override
    protected int poll() throws Exception {
        shutdownRunningTask = null;
        pendingExchanges = 0;

        String bucketName = endpoint.getBucketName();
        ListObjectsV2Request.Builder requestBuilder = ListObjectsV2Request.newBuilder()
                .bucket(bucketName);

        if (ObjectHelper.isNotEmpty(endpoint.getPrefix())) {
            requestBuilder.prefix(endpoint.getPrefix());
        }

        int maxKeys = maxMessagesPerPoll > 0 ? maxMessagesPerPoll : 10;
        requestBuilder.maxKeys((long) maxKeys);

        if (continuationToken != null) {
            LOG.trace("Resuming from continuation token: {}", continuationToken);
            requestBuilder.continuationToken(continuationToken);
        }

        ListObjectsV2Result listing = ossClient.listObjectsV2(requestBuilder.build());

        forceConsumerAsReady();

        // the next poll lists the next page, also when the objects of this page cannot be got: such a page must not
        // hold the consumer back, and its objects are listed again when the listing starts over
        if (Boolean.TRUE.equals(listing.isTruncated()) && listing.nextContinuationToken() != null) {
            continuationToken = listing.nextContinuationToken();
        } else {
            continuationToken = null;
        }

        Queue<Exchange> exchanges = createExchanges(bucketName, listing.contents());
        return processBatch(CastUtils.cast(exchanges));
    }

    @Override
    public int processBatch(Queue<Object> exchanges) throws Exception {
        int total = exchanges.size();

        for (int index = 0; index < total && isBatchAllowed(); index++) {
            final Exchange exchange = ObjectHelper.cast(Exchange.class, exchanges.poll());

            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);

            pendingExchanges = total - index - 1;

            // the object to delete once the exchange is done. It is taken now, as the route may change or remove the
            // bucket and key headers before it ends (the producer takes the bucket to write to from the bucket header)
            final String bucketName = exchange.getIn().getHeader(OSSHeaders.BUCKET_NAME, String.class);
            final String objectKey = exchange.getIn().getHeader(OSSHeaders.OBJECT_KEY, String.class);
            exchange.getExchangeExtension().addOnCompletion(new Synchronization() {
                @Override
                public void onComplete(Exchange exchange) {
                    try {
                        processComplete(exchange, bucketName, objectKey);
                    } finally {
                        inProgress.remove(objectKey);
                    }
                }

                @Override
                public void onFailure(Exchange exchange) {
                    try {
                        processFailure(exchange);
                    } finally {
                        inProgress.remove(objectKey);
                    }
                }
            });

            AsyncCallback callback = defaultConsumerCallback(exchange, true);
            getAsyncProcessor().process(exchange, callback);
        }
        // the remaining exchanges are not processed as the consumer is stopping
        releaseNotProcessed(exchanges);

        return total;
    }

    private Queue<Exchange> createExchanges(String bucketName, List<ObjectSummary> summaries) throws Exception {
        Queue<Exchange> answer = new LinkedList<>();
        if (summaries == null) {
            return answer;
        }

        // the listed objects that could not be got, other than those that no longer exist, by key
        Map<String, Exception> failures = new LinkedHashMap<>();
        // whether at least one listed object could be got
        boolean anyGot = false;
        for (ObjectSummary summary : summaries) {
            String key = summary.key();
            if (key == null || key.endsWith("/")) {
                continue;
            }
            // a failure to get one listed object does not fail the poll as long as another listed object could be
            // got: the object is skipped, the other listed objects are consumed, and a later poll tries it again
            try {
                anyGot |= addExchange(bucketName, key, answer);
            } catch (Exception e) {
                failures.put(key, e);
            }
        }

        if (!failures.isEmpty()) {
            if (!anyGot) {
                // none of the listed objects could be got, so this is not about one object (expired credentials, no
                // permission to get, no connection): the poll fails, and the backoff of the scheduled consumer applies
                releaseNotProcessed(answer);
                Map.Entry<String, Exception> first = failures.entrySet().iterator().next();
                LOG.warn("None of the listed objects of bucket {} could be got ({} failed, the first is {}): the poll fails",
                        bucketName, failures.size(), first.getKey());
                throw first.getValue();
            }
            for (Map.Entry<String, Exception> failure : failures.entrySet()) {
                getExceptionHandler().handleException("Error getting object " + failure.getKey() + " from bucket "
                                                      + bucketName + ". The object is skipped for this poll.",
                        failure.getValue());
            }
        }
        return answer;
    }

    /**
     * Gets a listed object and adds its exchange.
     *
     * @return true if the object was got and its exchange added, false if it is skipped (an exchange of a previous poll
     *         is still processing it, or it no longer exists)
     */
    private boolean addExchange(String bucketName, String key, Queue<Exchange> answer) throws Exception {
        // skip the object if an exchange of a previous poll is still processing it
        if (!inProgress.add(key)) {
            LOG.trace("Skipping object {} as it is already in progress", key);
            return false;
        }
        try {
            GetObjectResult result = ossClient.getObject(GetObjectRequest.newBuilder()
                    .bucket(bucketName)
                    .key(key)
                    .build());

            if (endpoint.isIncludeBody()) {
                byte[] body;
                try (var stream = result.body()) {
                    body = IOUtils.toByteArray(stream);
                }

                Exchange exchange = createExchange(true);
                exchange.setPattern(endpoint.getExchangePattern());
                OSSUtils.mapOssObject(exchange, bucketName, key, result, body);
                answer.add(exchange);
            } else {
                answer.add(createStreamExchange(bucketName, key, result));
            }
            return true;
        } catch (Exception e) {
            inProgress.remove(key);
            if (isNotFound(e)) {
                // deleted (for example by another consumer) after it was listed
                LOG.debug("Skipping object {} as it no longer exists", key);
                return false;
            }
            throw e;
        }
    }

    /**
     * Creates the exchange of an object whose body is the stream of its content, which is not read into memory. The
     * stream is closed when the exchange is done, or by {@link #releaseNotProcessed(Queue)} when the exchange is not
     * processed.
     */
    private Exchange createStreamExchange(String bucketName, String key, GetObjectResult result) {
        InputStream stream = result.body();
        try {
            Exchange exchange = createExchange(true);
            exchange.setPattern(endpoint.getExchangePattern());
            OSSUtils.mapOssObject(exchange, bucketName, key, result, stream);
            exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
                @Override
                public void onDone(Exchange exchange) {
                    IOHelper.close(stream);
                }
            });
            return exchange;
        } catch (RuntimeException e) {
            IOHelper.close(stream);
            throw e;
        }
    }

    private static boolean isNotFound(Exception e) {
        ServiceException se = ObjectHelper.getException(ServiceException.class, e);
        return se != null && se.statusCode() == 404;
    }

    private void releaseNotProcessed(Queue<?> exchanges) {
        for (Object o : exchanges) {
            Exchange exchange = (Exchange) o;
            String key = exchange.getIn().getHeader(OSSHeaders.OBJECT_KEY, String.class);
            if (key != null) {
                inProgress.remove(key);
            }
            // with includeBody=false the body is the stream of the object, which nothing else closes as the exchange
            // is not processed
            if (exchange.getIn().getBody() instanceof Closeable body) {
                IOHelper.close(body);
            }
            releaseExchange(exchange, true);
        }
        exchanges.clear();
    }

    /**
     * Deletes the consumed object, with {@code deleteAfterRead}. A failed delete goes to the exception handler of the
     * consumer.
     *
     * @param exchange   the exchange of the consumed object
     * @param bucketName the bucket the object was consumed from
     * @param objectKey  the key of the consumed object
     */
    private void processComplete(Exchange exchange, String bucketName, String objectKey) {
        if (endpoint.isDeleteAfterRead()) {
            if (ObjectHelper.isNotEmpty(bucketName) && ObjectHelper.isNotEmpty(objectKey)) {
                try {
                    ossClient.deleteObject(DeleteObjectRequest.newBuilder()
                            .bucket(bucketName)
                            .key(objectKey)
                            .build());
                } catch (Exception e) {
                    getExceptionHandler().handleException("Error deleting object " + objectKey + " from bucket "
                                                          + bucketName + ". A later poll may consume the object again.",
                            exchange, e);
                }
            }
        }
    }

    private void processFailure(Exchange exchange) {
        Exception exception = exchange.getException();
        if (exception != null) {
            LOG.warn("Exchange failed, so rolling back message status: {}", exchange, exception);
        } else {
            LOG.warn("Exchange failed, so rolling back message status: {}", exchange);
        }
    }
}
