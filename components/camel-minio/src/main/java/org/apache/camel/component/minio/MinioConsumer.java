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
package org.apache.camel.component.minio;

import java.io.InputStream;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.minio.BucketExistsArgs;
import io.minio.CopyObjectArgs;
import io.minio.GetObjectArgs;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.SourceObject;
import io.minio.errors.ErrorResponseException;
import io.minio.errors.MinioException;
import io.minio.messages.Item;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.support.EmptyAsyncCallback;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.URISupport;
import org.apache.commons.compress.utils.IOUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.util.ObjectHelper.cast;
import static org.apache.camel.util.ObjectHelper.isEmpty;
import static org.apache.camel.util.ObjectHelper.isNotEmpty;

/**
 * A Consumer of messages from the Minio Storage Service.
 */
@Deprecated(since = "4.23")
public class MinioConsumer extends ScheduledBatchPollingConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(MinioConsumer.class);

    // objects whose exchanges are being processed, which a later poll must not consume again
    private final Set<String> inProgress = ConcurrentHashMap.newKeySet();
    private long totalCounter;
    private String continuationToken;
    // the largest name of the objects listed by the last poll (set once its listing has been read)
    private String lastListedObjectName;
    // whether the listing of the last poll was read to its end (false when the poll stopped at the limit, and
    // left false when a listing request failed before the end of the listing was known)
    private boolean listingExhausted;
    private transient String minioConsumerToString;

    public MinioConsumer(MinioEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (getConfiguration().isIncludeUserMetadata()
                && (getConfiguration().isUseVersion1() || getConfiguration().isIncludeVersions())) {
            // the listing request rejects this combination, so every poll would fail
            throw new IllegalArgumentException(
                    "includeUserMetadata cannot be used together with useVersion1 or includeVersions: the listing of the "
                                               + "user metadata is only supported by the version 2 listing of the objects");
        }

        if (getConfiguration().isMoveAfterRead()) {
            String destinationBucketName = getConfiguration().getDestinationBucketName();

            if (isNotEmpty(destinationBucketName)) {

                if (bucketExists(destinationBucketName)) {
                    LOG.trace("Bucket {} already exists", destinationBucketName);
                } else {
                    LOG.trace("Destination Bucket {} doesn't exist yet", destinationBucketName);

                    if (getConfiguration().isAutoCreateBucket()) {
                        // creates the new bucket because it doesn't exist yet
                        LOG.trace("Creating Destination bucket {}...", destinationBucketName);
                        makeBucket(destinationBucketName);
                        LOG.trace("Destination Bucket created");
                    } else {
                        throw new IllegalArgumentException(
                                "Destination Bucket does not exist, set autoCreateBucket option for bucket auto creation");
                    }
                }
            } else {
                // without a destination the object can neither be moved nor deleted, so every poll would consume it again
                throw new IllegalArgumentException("The destinationBucketName option must be set when moveAfterRead is true");
            }
        }
    }

    private boolean bucketExists(String bucketName) throws Exception {
        return getMinioClient().bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
    }

    private void makeBucket(String bucketName) throws Exception {
        MakeBucketArgs.Builder makeBucketRequest
                = MakeBucketArgs.builder().bucket(bucketName).objectLock(getConfiguration().isObjectLock());
        if (isNotEmpty(getConfiguration().getRegion())) {
            makeBucketRequest.region(getConfiguration().getRegion());
        }
        getMinioClient().makeBucket(makeBucketRequest.build());
    }

    @Override
    protected int poll() throws Exception {
        // must reset for each poll
        shutdownRunningTask = null;
        pendingExchanges = 0;

        String bucketName = getConfiguration().getBucketName();
        String objectName = getConfiguration().getObjectName();
        Deque<Exchange> exchanges;

        if (isNotEmpty(objectName)) {
            LOG.trace("Getting object in bucket {} with object name {}...", bucketName, objectName);

            exchanges = createExchanges(objectName);
            return processBatch(CastUtils.cast(exchanges));

        } else {

            LOG.trace("Queueing objects in bucket {}...", bucketName);

            ListObjectsArgs.Builder listObjectRequest = ListObjectsArgs.builder()
                    .bucket(bucketName)
                    .includeUserMetadata(getConfiguration().isIncludeUserMetadata())
                    .includeVersions(getConfiguration().isIncludeVersions())
                    .recursive(getConfiguration().isRecursive())
                    .useApiVersion1(getConfiguration().isUseVersion1());

            if (isNotEmpty(getConfiguration().getDelimiter())) {
                listObjectRequest.delimiter(getConfiguration().getDelimiter());
            }

            if (maxMessagesPerPoll > 0) {
                listObjectRequest.maxKeys(maxMessagesPerPoll);
            }

            if (isNotEmpty(getConfiguration().getPrefix())) {
                listObjectRequest.prefix(getConfiguration().getPrefix());
            }

            // if there was a marker from previous poll then use that to continue from where we left last time;
            // the configured startAfter only marks where a pass through the bucket begins, so it is used when
            // there is no marker: if it took precedence on every poll, each poll would start over at the
            // configured value and, with a poll capped at maxMessagesPerPoll, never get past its first page
            if (isNotEmpty(continuationToken)) {
                LOG.trace("Resuming from marker: {}", continuationToken);
                listObjectRequest.startAfter(continuationToken);
            } else if (isNotEmpty(getConfiguration().getStartAfter())) {
                listObjectRequest.startAfter(getConfiguration().getStartAfter());
            }

            Iterator<Result<Item>> listObjects = getMinioClient().listObjects(listObjectRequest.build()).iterator();

            // we have listed some objects so mark the consumer as ready
            forceConsumerAsReady();

            if (listObjects.hasNext()) {
                lastListedObjectName = null;
                // not known to have ended until the listing of this poll has been read, so a listing request
                // that fails leaves the token of the previous poll in place
                listingExhausted = false;
                boolean listingEnded = false;
                try {
                    exchanges = createExchanges(listObjects);
                    listingEnded = listingExhausted;
                } finally {
                    // the next poll continues after the largest name this poll listed, also when objects of this
                    // poll are skipped or none of them could be got: such objects must not hold the consumer
                    // back, and they are listed again when the listing starts over. The token is kept when the
                    // listing has not ended, and cleared when it has, so the next poll starts a new pass through
                    // the bucket (from the configured startAfter, when one is set). A poll that lists nothing
                    // (the object it would continue after was deleted) clears the token in the empty listing
                    // branch below and starts over, as before.
                    // Note on includeVersions: the token is an object name, passed to the next listing as a key
                    // marker without a version marker, so when a page ends partway through the versions of one
                    // object, the remaining versions of that object are listed on the next pass through the
                    // bucket, not by the next poll
                    if (listingEnded) {
                        continuationToken = null;
                    } else if (lastListedObjectName != null) {
                        continuationToken = lastListedObjectName;
                    }
                }
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Found {} objects in bucket {}...", totalCounter, bucketName);
                }
                return processBatch(CastUtils.cast(exchanges));

            } else {
                // no more data so clear marker
                continuationToken = null;
                return 0;
            }
        }
    }

    protected Deque<Exchange> createExchanges(String objectName) throws Exception {
        Deque<Exchange> answer = new LinkedList<>();
        addExchange(objectName, answer, false);
        return answer;
    }

    protected Deque<Exchange> createExchanges(Iterator<Result<Item>> minioObjectSummaries) throws Exception {
        int messageCounter = 0;
        Deque<Exchange> answer = new LinkedList<>();
        // the listed objects whose stat failed, other than those that no longer exist, by object name
        Map<String, Exception> failures = new LinkedHashMap<>();
        // whether the stat of at least one listed object succeeded
        boolean anyGot = false;
        String lastListed = null;
        // whether the listing was read to its end: it is not when the poll stops at the limit (the listing is
        // not probed there, see below). Below the limit the listing is read until the iterator has no more
        // items, paging through pages the server capped below the limit, so its end is only reported once the
        // iterator is exhausted
        boolean exhausted = false;
        try {
            do {
                messageCounter++;
                Item minioObjectSummary = minioObjectSummaries.next().get();
                // ignore if directory, unless folders are included
                if (getConfiguration().isIncludeFolders() || !minioObjectSummary.isDir()) {
                    String objectName = minioObjectSummary.objectName();
                    // a failure to get one listed object does not fail the poll as long as another listed object could
                    // be got: the object is skipped, the other listed objects are consumed, and a later poll tries it
                    // again
                    try {
                        anyGot |= addExchange(objectName, answer, true);
                    } catch (Exception e) {
                        failures.put(objectName, e);
                    }
                }
                // the token of the next poll is the largest name listed by this poll, not simply the last item
                // the iterator returned: the items of a page are not all in name order (a page can end on a
                // folder prefix that sorts before objects the page held), and continuing after a smaller name
                // would list objects of this page again
                String listedName = minioObjectSummary.objectName();
                if (lastListed == null || listedName.compareTo(lastListed) > 0) {
                    lastListed = listedName;
                }
                // a limit above 0 caps the objects listed by a poll, so do not read further pages of the listing:
                // the next poll continues after the last listed object. Do not probe hasNext() to find out
                // whether the listing continues at the limit: the minio client iterator fetches the next page
                // to answer, and that page would be discarded here and fetched again by the next poll (the
                // listing response itself, with its truncated flag, is not exposed by the client). The listing
                // is therefore treated as not ended at the limit; when it did end at a full page, the next poll
                // lists nothing and clears the token, which costs one empty poll per pass through the bucket
                if (maxMessagesPerPoll > 0 && messageCounter >= maxMessagesPerPoll) {
                    break;
                }
                if (!minioObjectSummaries.hasNext()) {
                    exhausted = true;
                    break;
                }
            } while (true);
            lastListedObjectName = lastListed;
            listingExhausted = exhausted;

            if (LOG.isTraceEnabled()) {
                LOG.trace("Received {} messages in this poll", messageCounter);
                totalCounter += messageCounter;
            }

        } catch (Exception e) {
            LOG.warn("Error getting MinioObject due: {}", e.getMessage());
            // none of the objects of this poll is processed
            releaseInProgress(null, answer);
            throw e;
        }

        if (!failures.isEmpty()) {
            if (!anyGot) {
                // none of the listed objects could be got, so this is not about one object (expired credentials, no
                // permission, no connection): the poll fails, and the backoff of the scheduled consumer applies
                releaseInProgress(null, answer);
                Map.Entry<String, Exception> first = failures.entrySet().iterator().next();
                LOG.warn("None of the listed objects of bucket {} could be got ({} failed, the first is {}): the poll fails",
                        getConfiguration().getBucketName(), failures.size(), first.getKey());
                throw first.getValue();
            }
            for (Map.Entry<String, Exception> failure : failures.entrySet()) {
                handleSkippedObject(failure.getKey(), failure.getValue());
            }
        }

        return answer;
    }

    /**
     * Creates the exchange of an object and adds it.
     *
     * @return true if the exchange was added, false if the object is skipped (an exchange of a previous poll is still
     *         processing it, or it no longer exists)
     */
    private boolean addExchange(String objectName, Deque<Exchange> answer, boolean listed) throws Exception {
        // skip the object if an exchange of a previous poll is still processing it
        if (!inProgress.add(objectName)) {
            LOG.trace("Skipping object {} as it is already in progress", objectName);
            return false;
        }
        try {
            answer.add(createExchange(objectName));
            return true;
        } catch (Exception e) {
            inProgress.remove(objectName);
            if (listed && isNoSuchKey(e)) {
                // deleted (for example by another consumer) after it was listed
                LOG.debug("Skipping object {} as it no longer exists", objectName);
                return false;
            }
            throw e;
        }
    }

    private void handleSkippedObject(String objectName, Exception cause) {
        getExceptionHandler().handleException("Error getting object " + objectName + " from bucket "
                                              + getConfiguration().getBucketName()
                                              + ". The object is skipped for this poll.",
                cause);
    }

    private boolean objectNameConfigured() {
        return isNotEmpty(getConfiguration().getObjectName());
    }

    private static boolean isNoSuchKey(Exception e) {
        return e instanceof ErrorResponseException ere && ere.errorResponse() != null
                && "NoSuchKey".equals(ere.errorResponse().code());
    }

    private void releaseInProgress(String objectName, Queue<?> notProcessed) {
        if (objectName != null) {
            inProgress.remove(objectName);
        }
        for (Object exchange : notProcessed) {
            inProgress.remove(((Exchange) exchange).getIn().getHeader(MinioConstants.OBJECT_NAME, String.class));
        }
    }

    private InputStream getObject(String bucketName, MinioClient minioClient, String objectName) throws Exception {
        GetObjectArgs.Builder getObjectRequest = GetObjectArgs.builder().bucket(bucketName).object(objectName);

        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getServerSideEncryptionCustomerKey,
                getObjectRequest::ssec);
        MinioChecks.checkLengthAndSetConfig(getConfiguration()::getOffset, getObjectRequest::offset);
        MinioChecks.checkLengthAndSetConfig(getConfiguration()::getLength, getObjectRequest::length);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getVersionId, getObjectRequest::versionId);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getMatchETag, getObjectRequest::matchETag);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getNotMatchETag, getObjectRequest::notMatchETag);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getModifiedSince,
                getObjectRequest::modifiedSince);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getUnModifiedSince,
                getObjectRequest::unmodifiedSince);

        return minioClient.getObject(getObjectRequest.build());
    }

    @Override
    public int processBatch(Queue<Object> exchanges) throws Exception {
        int total = exchanges.size();
        int skipped = 0;
        // the listed objects whose body could not be got, other than those that no longer exist, by object name
        Map<String, Exception> failures = new LinkedHashMap<>();
        // whether the body of at least one object of the batch could be got
        boolean anyGot = false;

        for (int index = 0; index < total && isBatchAllowed(); index++) {
            // only loop if we are started (allowed to run)
            final Exchange exchange = cast(Exchange.class, exchanges.poll());
            // add current index and total as properties
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);

            // update pending number of exchanges
            pendingExchanges = total - index - 1;

            // the object to get, and to delete or move once the exchange is done. It is taken now, as the route may
            // change or remove the object name header before it ends (the producer takes the name of the object to
            // write from it)
            String srcBucketName = exchange.getIn().getHeader(MinioConstants.BUCKET_NAME, String.class);
            String srcObjectName = exchange.getIn().getHeader(MinioConstants.OBJECT_NAME, String.class);
            if (getConfiguration().isIncludeBody()) {
                try {
                    // the content is read into a byte array, so the stream is closed right away (the route never sees it)
                    try (InputStream minioObject = getObject(srcBucketName, getMinioClient(), srcObjectName)) {
                        exchange.getIn().setBody(IOUtils.toByteArray(minioObject));
                    }
                    anyGot = true;
                } catch (Exception e) {
                    // the exchange is not routed, so nothing else gives it back to the exchange factory
                    releaseExchange(exchange, false);
                    if (isNoSuchKey(e)) {
                        // deleted (for example by another consumer) after it was listed
                        LOG.debug("Skipping object {} as it no longer exists", srcObjectName);
                        inProgress.remove(srcObjectName);
                        skipped++;
                        continue;
                    }
                    if (objectNameConfigured()) {
                        LOG.warn("Error getting MinioObject due: {}", e.getMessage());
                        // the one object of the poll is not processed
                        releaseInProgress(srcObjectName, exchanges);
                        throw e;
                    }
                    // a failure to get one listed object does not stop the other objects of the batch: the object is
                    // skipped, and a later poll tries it again
                    inProgress.remove(srcObjectName);
                    skipped++;
                    failures.put(srcObjectName, e);
                    continue;
                }
            }

            // add on completion to handle after work when the exchange is done
            exchange.getExchangeExtension().addOnCompletion(new Synchronization() {
                public void onComplete(Exchange exchange) {
                    try {
                        processCommit(exchange, srcObjectName);
                    } finally {
                        inProgress.remove(srcObjectName);
                    }
                }

                public void onFailure(Exchange exchange) {
                    try {
                        processRollback(exchange);
                    } finally {
                        inProgress.remove(srcObjectName);
                    }
                }

                @Override
                public String toString() {
                    return "MinioConsumerOnCompletion";
                }
            });

            getAsyncProcessor().process(exchange, EmptyAsyncCallback.get());
        }
        // the remaining exchanges are not processed as the consumer is stopping
        releaseInProgress(null, exchanges);

        if (!failures.isEmpty()) {
            if (!anyGot) {
                // none of the objects of the batch could be got, so this is not about one object: the poll fails, and
                // the backoff of the scheduled consumer applies
                Map.Entry<String, Exception> first = failures.entrySet().iterator().next();
                LOG.warn("None of the objects of bucket {} could be got ({} failed, the first is {}): the poll fails",
                        getConfiguration().getBucketName(), failures.size(), first.getKey());
                throw first.getValue();
            }
            for (Map.Entry<String, Exception> failure : failures.entrySet()) {
                handleSkippedObject(failure.getKey(), failure.getValue());
            }
        }

        // skipped objects were not polled: they must not count for sendEmptyMessageWhenIdle and greedy polling
        return total - skipped;
    }

    /**
     * Strategy to delete or move the object after being processed, the object named by the
     * {@link MinioConstants#OBJECT_NAME} header.
     *
     * @param      exchange the exchange
     * @deprecated          use {@link #processCommit(Exchange, String)}, which the consumer calls instead
     */
    @Deprecated(since = "4.24.0")
    protected void processCommit(Exchange exchange) {
        processCommit(exchange, exchange.getIn().getHeader(MinioConstants.OBJECT_NAME, String.class));
    }

    /**
     * Strategy to delete or move the object after being processed.
     *
     * @param exchange      the exchange
     * @param srcObjectName the name of the object the exchange was created from, in the bucket of the endpoint
     */
    protected void processCommit(Exchange exchange, String srcObjectName) {
        final String srcBucketName = getConfiguration().getBucketName();
        try {
            if (getConfiguration().isDeleteAfterRead() || getConfiguration().isMoveAfterRead()) {
                if (getConfiguration().isMoveAfterRead()) {
                    copyObject(srcBucketName, srcObjectName);
                    LOG.trace("Copied object from bucket {} with objectName {} to bucket {}...",
                            srcBucketName, srcObjectName, getConfiguration().getDestinationBucketName());
                }

                LOG.trace("Deleting object from bucket {} with objectName {}...", srcBucketName, srcObjectName);
                removeObject(srcBucketName, srcObjectName);
                LOG.trace("Deleted object from bucket {} with objectName {}...", srcBucketName, srcObjectName);
            }
        } catch (MinioException e) {
            getExceptionHandler().handleException("Error occurred during moving or deleting object. This exception is ignored.",
                    exchange, e);
        }
    }

    private void removeObject(String srcBucketName, String srcObjectName) throws MinioException {
        RemoveObjectArgs.Builder removeObjectRequest = RemoveObjectArgs.builder()
                .bucket(srcBucketName)
                .object(srcObjectName)
                .bypassGovernanceMode(getConfiguration().isBypassGovernanceMode());

        if (isNotEmpty(getConfiguration().getVersionId())) {
            removeObjectRequest.versionId(getConfiguration().getVersionId());
        }

        getMinioClient().removeObject(removeObjectRequest.build());
    }

    private void copyObject(String srcBucketName, String srcObjectName) throws MinioException {
        String destinationBucketName = getConfiguration().getDestinationBucketName();
        if (isEmpty(destinationBucketName)) {
            throw new IllegalArgumentException("Destination Bucket name must be specified to copy operation");
        }

        // set destination object name as source object name, if not specified
        String destinationObjectName = (isNotEmpty(getConfiguration().getDestinationObjectName()))
                ? getConfiguration().getDestinationObjectName()
                : srcObjectName;

        LOG.trace("Copying object from bucket {} with objectName {} to bucket {}...",
                srcBucketName, srcObjectName, destinationBucketName);

        SourceObject.Builder copySourceBuilder = SourceObject.builder().bucket(srcBucketName).object(srcObjectName);

        // the offset and length options select the part of the object that the consumer reads, not the part that is
        // moved: the whole object is copied, as the source is deleted afterwards
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getServerSideEncryptionCustomerKey,
                copySourceBuilder::ssec);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getVersionId, copySourceBuilder::versionId);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getMatchETag, copySourceBuilder::matchETag);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getNotMatchETag,
                copySourceBuilder::notMatchETag);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getModifiedSince,
                copySourceBuilder::modifiedSince);
        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getUnModifiedSince,
                copySourceBuilder::unmodifiedSince);

        CopyObjectArgs.Builder copyObjectRequest = CopyObjectArgs.builder()
                .source(copySourceBuilder.build())
                .bucket(getConfiguration().getDestinationBucketName())
                .object(destinationObjectName);

        MinioChecks.checkIfConfigIsNotEmptyAndSetAndConfig(getConfiguration()::getServerSideEncryption, copyObjectRequest::sse);

        getMinioClient().copyObject(copyObjectRequest.build());
    }

    /**
     * Strategy when processing the exchange failed.
     *
     * @param exchange the exchange
     */
    protected void processRollback(Exchange exchange) {
        Exception cause = exchange.getException();
        if (isNotEmpty(cause)) {
            LOG.warn("Exchange failed, so rolling back message status: {}", exchange, cause);
        } else {
            LOG.warn("Exchange failed, so rolling back message status: {}", exchange);
        }
    }

    protected MinioConfiguration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    protected MinioClient getMinioClient() {
        return getEndpoint().getMinioClient();
    }

    @Override
    public MinioEndpoint getEndpoint() {
        return (MinioEndpoint) super.getEndpoint();
    }

    private Exchange createExchange(String objectName) throws Exception {
        LOG.trace("Getting object with objectName {} from bucket {}...", objectName, getConfiguration().getBucketName());

        Exchange exchange = createExchange(true);
        exchange.setPattern(getEndpoint().getExchangePattern());
        Message message = exchange.getIn();
        LOG.trace("Got object!");

        getEndpoint().getObjectStat(objectName, message);

        return exchange;
    }

    @Override
    public String toString() {
        if (isEmpty(minioConsumerToString)) {
            minioConsumerToString = "MinioConsumer[" + URISupport.sanitizeUri(getEndpoint().getEndpointUri()) + "]";
        }
        return minioConsumerToString;
    }
}
