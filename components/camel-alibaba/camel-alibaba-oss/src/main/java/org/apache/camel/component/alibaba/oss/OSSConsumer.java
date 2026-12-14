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

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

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
    // objects that a poll took and has not released yet, which a later poll must not consume again
    private final Set<String> inProgress;
    private OSSClient ossClient;
    private String continuationToken;
    // whether the endpoint counts this consumer, so that doStop releases the client only after doStart retained it
    private volatile boolean clientRetained;

    public OSSConsumer(OSSEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
        this.inProgress = endpoint.getInProgress();
    }

    @Override
    protected void doStart() throws Exception {
        if (ObjectHelper.isEmpty(endpoint.getBucketName())) {
            throw new IllegalArgumentException("Bucket name is mandatory to consume objects");
        }

        endpoint.retainClient();
        clientRetained = true;
        // the client must be set before super.doStart() starts the scheduler, which may poll right away
        this.ossClient = this.endpoint.initClient();

        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        try {
            super.doStop();
        } finally {
            if (clientRetained) {
                clientRetained = false;
                endpoint.releaseClient();
            }
        }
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

        Queue<ObjectSummary> listed = takeListedObjects(listing.contents());
        try {
            return processBatch(CastUtils.cast(listed));
        } finally {
            // the batch ends early when the consumer stops or suspends, or when it fails with an exception or an Error.
            // A later poll, or the consumer of a restarted route, can take the objects that the batch did not take
            releaseNotProcessed(listed);
        }
    }

    /**
     * Gets each object that the poll took, right before it routes the exchange of the object. The batch properties
     * count the objects that the poll took. So an object that the consumer skips leaves a gap in
     * {@code CamelBatchIndex}. When the consumer skips the last object, no exchange of the poll has
     * {@code CamelBatchComplete} set to true.
     */
    @Override
    public int processBatch(Queue<Object> exchanges) throws Exception {
        int total = exchanges.size();
        // the listed objects that this poll skipped
        int skipped = 0;
        // the listed objects that could not be got, other than those that no longer exist, by key
        Map<String, Exception> failures = new LinkedHashMap<>();
        // whether at least one listed object could be got
        boolean anyGot = false;

        for (int index = 0; index < total && isBatchAllowed(); index++) {
            final String key = ObjectHelper.cast(ObjectSummary.class, exchanges.poll()).key();

            pendingExchanges = total - index - 1;

            // a failure to get one listed object does not fail the poll as long as another listed object could be
            // got: the object is skipped, the other listed objects are consumed, and a later poll tries it again
            Exchange exchange;
            try {
                exchange = getListedObject(endpoint.getBucketName(), key);
            } catch (Exception e) {
                failures.put(key, e);
                exchange = null;
            } catch (Error e) {
                // the Error fails the poll, and a later poll can take the object again
                inProgress.remove(key);
                throw e;
            }
            if (exchange == null) {
                // this poll does not consume the object: a later poll can take it
                inProgress.remove(key);
                skipped++;
                continue;
            }
            anyGot = true;

            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);

            // the object to delete once the exchange is done. Its key comes from the listing, and its bucket from the
            // endpoint. The consumer reads neither from a header, as the route may change or remove the headers
            final String bucketName = endpoint.getBucketName();
            exchange.getExchangeExtension().addOnCompletion(new Synchronization() {
                @Override
                public void onComplete(Exchange exchange) {
                    try {
                        processComplete(exchange, bucketName, key);
                    } finally {
                        inProgress.remove(key);
                    }
                }

                @Override
                public void onFailure(Exchange exchange) {
                    try {
                        processFailure(exchange);
                    } finally {
                        inProgress.remove(key);
                    }
                }
            });

            AsyncCallback callback = defaultConsumerCallback(exchange, true);
            getAsyncProcessor().process(exchange, callback);
        }

        if (!failures.isEmpty()) {
            String bucketName = endpoint.getBucketName();
            if (!anyGot) {
                // none of the listed objects could be got, so this is not about one object (expired credentials, no
                // permission to get, no connection): the poll fails, and the backoff of the scheduled consumer applies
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
        // the poll counts only the objects that it did not skip
        return total - skipped;
    }

    /**
     * Takes the listed objects that are not folders and not in progress, and marks them as in progress.
     * {@link #processBatch(Queue)} gets each of them right before it routes its exchange. So only the objects of the
     * exchanges in flight are in memory, or open as streams with includeBody=false.
     */
    private Queue<ObjectSummary> takeListedObjects(List<ObjectSummary> summaries) {
        Queue<ObjectSummary> answer = new LinkedList<>();
        if (summaries == null) {
            return answer;
        }

        for (ObjectSummary summary : summaries) {
            String key = summary.key();
            if (key == null || key.endsWith("/")) {
                continue;
            }
            // skip the object if an exchange of a previous poll is still processing it
            if (!inProgress.add(key)) {
                LOG.trace("Skipping object {} as it is already in progress", key);
                continue;
            }
            answer.add(summary);
        }
        return answer;
    }

    /**
     * Gets a listed object and creates its exchange.
     *
     * @return the exchange of the object, or null if the object no longer exists
     */
    private Exchange getListedObject(String bucketName, String key) throws Exception {
        try {
            GetObjectResult result = ossClient.getObject(GetObjectRequest.newBuilder()
                    .bucket(bucketName)
                    .key(key)
                    .build());

            if (endpoint.isIncludeBody()) {
                byte[] body;
                InputStream stream = result.body();
                try {
                    body = IOUtils.toByteArray(stream);
                } catch (Exception | Error e) {
                    // the read failed part way, also with an Error such as an OutOfMemoryError for an object that does
                    // not fit in memory: abort the stream before the close, as the close of the HTTP client reads the
                    // rest of the object
                    abortAndClose(key, result, stream);
                    throw e;
                }
                // a successful read reached the end of the stream, so the close returns the connection to the pool,
                // without an abort
                if (stream != null) {
                    stream.close();
                }

                Exchange exchange = createExchange(true);
                exchange.setPattern(endpoint.getExchangePattern());
                OSSUtils.mapOssObject(exchange, bucketName, key, result, body);
                return exchange;
            } else {
                return createStreamExchange(bucketName, key, result);
            }
        } catch (Exception e) {
            if (isNotFound(e)) {
                // deleted (for example by another consumer) after it was listed
                LOG.debug("Skipping object {} as it no longer exists", key);
                return null;
            }
            throw e;
        }
    }

    /**
     * Creates the exchange of an object whose body is the stream of its content. The consumer does not read the stream
     * into memory. When the exchange is done, the consumer aborts the stream and then closes it. It does the same when
     * the creation of the exchange fails with a RuntimeException or an Error.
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
                    abortAndClose(key, result, stream);
                }
            });
            return exchange;
        } catch (RuntimeException | Error e) {
            abortAndClose(key, result, stream);
            throw e;
        }
    }

    /**
     * Aborts the stream of an object, and then closes it, also when the abort fails. The SDK drops the connection of a
     * stream that the consumer aborts before the end of the stream. So the SDK does not read the rest of the object.
     * With the default HTTP client of the SDK, this needs alibabacloud-oss-v2 0.6.2 or later. An older version reads
     * the rest of the object on the abort. abort() does nothing to the stream of a small object, which the SDK reads
     * into memory.
     */
    private static void abortAndClose(String key, GetObjectResult result, InputStream stream) {
        try {
            result.abort();
        } catch (RuntimeException e) {
            LOG.debug("Cannot abort the stream of object {}. Reason: {}", key, e.getMessage(), e);
        } finally {
            IOHelper.close(stream);
        }
    }

    private static boolean isNotFound(Exception e) {
        ServiceException se = ObjectHelper.getException(ServiceException.class, e);
        return se != null && se.statusCode() == 404;
    }

    private void releaseNotProcessed(Queue<?> exchanges) {
        for (Object o : exchanges) {
            ObjectSummary summary = (ObjectSummary) o;
            inProgress.remove(summary.key());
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
