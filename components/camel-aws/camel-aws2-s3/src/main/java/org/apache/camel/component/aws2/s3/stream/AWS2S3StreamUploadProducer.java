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
package org.apache.camel.component.aws2.s3.stream;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Message;
import org.apache.camel.component.aws2.s3.AWS2S3Configuration;
import org.apache.camel.component.aws2.s3.AWS2S3Constants;
import org.apache.camel.component.aws2.s3.AWS2S3Endpoint;
import org.apache.camel.component.aws2.s3.utils.AWS2S3Utils;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.LoggingExceptionHandler;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.awscore.AwsResponse;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.BucketCannedACL;
import software.amazon.awssdk.services.s3.model.ChecksumAlgorithm;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadResponse;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.ObjectCannedACL;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.model.UploadPartResponse;
import software.amazon.awssdk.services.s3.paginators.ListObjectsV2Iterable;

/**
 * A Producer which sends messages to the Amazon Web Service Simple Storage Service
 * <a href="http://aws.amazon.com/s3/">AWS S3</a>
 */
public class AWS2S3StreamUploadProducer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(AWS2S3StreamUploadProducer.class);
    private static final String TIMEOUT_CHECKER_EXECUTOR_NAME = "S3_Streaming_Upload_Timeout_Checker";
    // the number of timestamp windows whose completed uploads are counted
    private static final int MAX_COUNTED_WINDOWS = 10000;
    // the runs of the timeout task that try to upload the buffered data of an upload before it is given up
    private static final int TIMEOUT_FLUSH_ATTEMPTS = 3;
    private AtomicInteger part = new AtomicInteger();
    private UploadState uploadAggregate = null;
    private final Map<Long, UploadState> timestampBasedUploads = new ConcurrentHashMap<>();
    // The uploads completed for each timestamp window, guarded by the lock. A window is uploaded again when it gets
    // more messages after its upload was completed (batchMessageNumber, batchSize or streamingUploadTimeout); the new
    // object gets a name of its own, as an object with the name of the first one would replace it. The count of a
    // window starts from the objects of the window already in the bucket (uploaded before a restart). Windows come in
    // time order, so only the windows seen last are kept, and a long-running producer does not keep every window.
    private final Map<Long, Integer> completedUploadsByWindow = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Integer> eldest) {
            return size() > MAX_COUNTED_WINDOWS;
        }
    };
    private final Lock lock = new ReentrantLock();
    private transient String s3ProducerToString;
    private ScheduledExecutorService timeoutCheckerExecutorService;
    private ChecksumAlgorithm algorithm = ChecksumAlgorithm.CRC32;

    public AWS2S3StreamUploadProducer(final Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (getConfiguration().getStreamingUploadTimeout() > 0) {
            timeoutCheckerExecutorService
                    = getEndpoint().getCamelContext().getExecutorServiceManager().newSingleThreadScheduledExecutor(this,
                            TIMEOUT_CHECKER_EXECUTOR_NAME);
            timeoutCheckerExecutorService.scheduleAtFixedRate(new StreamingUploadTimeoutTask(),
                    getConfiguration().getStreamingUploadTimeout(), getConfiguration().getStreamingUploadTimeout(),
                    TimeUnit.MILLISECONDS);
        }
        if (getConfiguration().getRestartingPolicy().equals(AWSS3RestartingPolicyEnum.lastPart)) {
            setStartingPart();
        }
    }

    @Override
    protected void doStop() throws Exception {
        // stop the timeout task first, so that it does not run after the stop whether or not the uploads below fail
        shutdownTimeoutChecker();
        lock.lock();
        try {
            if (ObjectHelper.isNotEmpty(uploadAggregate)) {
                uploadPart(uploadAggregate);
                completeUpload(uploadAggregate);
            }

            // Complete any pending timestamp-based uploads
            for (Map.Entry<Long, UploadState> entry : timestampBasedUploads.entrySet()) {
                UploadState state = entry.getValue();
                if (ObjectHelper.isNotEmpty(state) && state.buffer.size() > 0) {
                    uploadPart(state);
                    completeUpload(state);
                    completedUploadsByWindow.merge(entry.getKey(), 1, Integer::sum);
                }
            }
        } finally {
            // the uploads are completed, or failed and reported by the stop: when started again, the producer
            // starts new uploads and does not add to these
            uploadAggregate = null;
            timestampBasedUploads.clear();
            lock.unlock();
        }
        super.doStop();

    }

    private void shutdownTimeoutChecker() {
        ScheduledExecutorService executor = timeoutCheckerExecutorService;
        if (executor != null) {
            timeoutCheckerExecutorService = null;
            getEndpoint().getCamelContext().getExecutorServiceManager().shutdown(executor);
            // wait for a flush the task is running, so that it ends before the stop uploads what is left. A
            // shutdownAwaitTermination of 0 means no wait: there is then nothing to warn about
            long timeout = getEndpoint().getCamelContext().getExecutorServiceManager().getShutdownAwaitTermination();
            try {
                if (timeout > 0 && !executor.awaitTermination(timeout, TimeUnit.MILLISECONDS)) {
                    LOG.warn("The streamingUploadTimeout task of {} is still running after {} ms, the stop goes on",
                            getConfiguration().getKeyName(), timeout);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Background task that triggers completion based on interval.
     */
    private final class StreamingUploadTimeoutTask implements Runnable {

        @Override
        public void run() {
            lock.lock();
            try {
                if (ObjectHelper.isNotEmpty(uploadAggregate) && flushOnTimeout(uploadAggregate) != TimeoutFlush.KEPT) {
                    uploadAggregate = null;
                }

                // Handle timestamp-based uploads timeout
                if (getConfiguration().isTimestampGroupingEnabled()) {
                    List<Long> keysToRemove = new ArrayList<>();
                    for (Map.Entry<Long, UploadState> entry : timestampBasedUploads.entrySet()) {
                        UploadState state = entry.getValue();
                        if (ObjectHelper.isNotEmpty(state) && state.buffer.size() > 0) {
                            TimeoutFlush flush = flushOnTimeout(state);
                            if (flush == TimeoutFlush.COMPLETED) {
                                completedUploadsByWindow.merge(entry.getKey(), 1, Integer::sum);
                            }
                            if (flush != TimeoutFlush.KEPT) {
                                keysToRemove.add(entry.getKey());
                            }
                        }
                    }
                    keysToRemove.forEach(timestampBasedUploads::remove);
                }
            } finally {
                lock.unlock();
            }
        }
    }

    private enum TimeoutFlush {
        COMPLETED,
        KEPT,
        LOST
    }

    /**
     * Uploads and completes an upload when the streamingUploadTimeout runs. The exchanges of the buffered data have
     * already returned success, so a failure does not drop the data: when uploading it fails, it stays buffered in the
     * open upload, and the next run of the timeout task (or the next exchange) uploads it again. When the upload of the
     * data failed in {@link #TIMEOUT_FLUSH_ATTEMPTS} runs, the multipart upload is aborted. When the data is lost this
     * way, or because completing the upload failed (which aborts it), the failure goes to the exception handler.
     */
    private TimeoutFlush flushOnTimeout(UploadState state) {
        try {
            uploadPart(state);
        } catch (Exception e) {
            state.failedTimeoutFlushes++;
            if (state.failedTimeoutFlushes < TIMEOUT_FLUSH_ATTEMPTS) {
                LOG.warn("Uploading the data buffered for {} when the streamingUploadTimeout ran out failed (attempt {} of {})."
                         + " The data stays buffered and the next run of the timeout uploads it again: {}",
                        state.dynamicKeyName, state.failedTimeoutFlushes, TIMEOUT_FLUSH_ATTEMPTS, e.toString());
                LOG.debug("Uploading the data buffered for {} failed", state.dynamicKeyName, e);
                return TimeoutFlush.KEPT;
            }
            abortUpload(state);
            lostOnTimeout(state, "uploading it failed " + TIMEOUT_FLUSH_ATTEMPTS + " times and the upload was aborted", e);
            return TimeoutFlush.LOST;
        }
        try {
            completeUpload(state);
            return TimeoutFlush.COMPLETED;
        } catch (Exception e) {
            lostOnTimeout(state, "completing the upload failed and the upload was aborted", e);
            return TimeoutFlush.LOST;
        }
    }

    private void lostOnTimeout(UploadState state, String reason, Exception cause) {
        String message = "The data of " + state.index + " exchange(s) buffered for " + state.dynamicKeyName
                         + " (multipart upload " + state.initResponse.uploadId() + ") was not stored when the"
                         + " streamingUploadTimeout ran out: " + reason;
        ExceptionHandler handler = getEndpoint().getExceptionHandler();
        if (handler == null) {
            handler = new LoggingExceptionHandler(getEndpoint().getCamelContext(), getClass(), LoggingLevel.ERROR);
        }
        try {
            handler.handleException(message, cause);
        } catch (Exception e) {
            // the timeout task must keep running (CAMEL-24195), so a failing handler only gets the loss logged
            LOG.error("{} (the exceptionHandler of the endpoint failed: {})", message, e.toString(), cause);
        }
    }

    private void abortUpload(UploadState state) {
        try {
            getEndpoint().getS3Client()
                    .abortMultipartUpload(AbortMultipartUploadRequest.builder().bucket(getConfiguration().getBucketName())
                            .key(state.dynamicKeyName).uploadId(state.initResponse.uploadId()).build());
        } catch (Exception e) {
            LOG.warn("Aborting the multipart upload {} of {} failed: {}", state.initResponse.uploadId(), state.dynamicKeyName,
                    e.toString());
            LOG.debug("Aborting the multipart upload {} failed", state.initResponse.uploadId(), e);
        }
    }

    @Override
    public void process(final Exchange exchange) throws Exception {
        if (getConfiguration().isTimestampGroupingEnabled()) {
            processWithTimestampGrouping(exchange);
        } else {
            processWithoutTimestampGrouping(exchange);
        }
    }

    private void processWithoutTimestampGrouping(final Exchange exchange) throws Exception {
        InputStream is = exchange.getIn().getMandatoryBody(InputStream.class);

        // one exchange at a time: the exchanges share the open upload and the part number of the object names
        lock.lock();
        try {
            writeWithoutTimestampGrouping(exchange, is);
        } finally {
            lock.unlock();
        }
    }

    private void writeWithoutTimestampGrouping(final Exchange exchange, final InputStream is) throws Exception {
        // the open upload before this exchange, to take the exchange out of it again when the exchange fails
        AggregateMark mark = uploadAggregate != null ? new AggregateMark(uploadAggregate) : null;
        try {
            appendWithoutTimestampGrouping(exchange, is, mark);
        } catch (Exception e) {
            if (mark != null && uploadAggregate == mark.state) {
                mark.restore();
            }
            throw e;
        }
    }

    private void appendWithoutTimestampGrouping(final Exchange exchange, final InputStream is, final AggregateMark mark)
            throws Exception {
        UploadState state = null;
        int totalSize = 0;
        byte[] b;
        int maxRead = (getConfiguration().isMultiPartUpload()
                ? Math.toIntExact(getConfiguration().getPartSize()) : getConfiguration().getBufferSize());
        if (uploadAggregate != null) {
            uploadAggregate.index++;
            maxRead -= uploadAggregate.buffer.size();
            maxRead = Math.max(1, maxRead);
        }

        while ((b = AWS2S3Utils.toByteArray(is, maxRead)) != null && b.length > 0) {
            totalSize += b.length;
            if (getConfiguration().isMultiPartUpload())
                maxRead -= b.length;
            // aggregate with previously received exchanges
            if (ObjectHelper.isNotEmpty(uploadAggregate)) {
                uploadAggregate.buffer.write(b);
                if (getConfiguration().isMultiPartUpload() &&
                        uploadAggregate.buffer.size() >= getConfiguration().getPartSize()) {
                    if (mark != null) {
                        mark.beforeUploadPart();
                    }
                    uploadPart(uploadAggregate);
                    maxRead = Math.toIntExact(getConfiguration().getPartSize());
                    continue;
                }
                if (uploadAggregate.buffer.size() >= getConfiguration().getBatchSize()
                        || (uploadAggregate.index >= getConfiguration().getBatchMessageNumber()
                                && uploadAggregate.buffer.size() < getConfiguration().getPartSize())) {

                    if (uploadAggregate.buffer.size() > 0)
                        uploadPart(uploadAggregate);
                    CompleteMultipartUploadResponse uploadResult;
                    try {
                        uploadResult = completeUpload(uploadAggregate);
                    } finally {
                        // completeUpload aborts the upload when it fails: do not append to it any longer
                        this.uploadAggregate = null;
                    }
                    if (getConfiguration().isMultiPartUpload()) {
                        maxRead = Math.toIntExact(getConfiguration().getPartSize());
                    }
                    Message message = getMessageForResponse(exchange);
                    message.setHeader(AWS2S3Constants.E_TAG, uploadResult.eTag());
                    if (uploadResult.versionId() != null) {
                        message.setHeader(AWS2S3Constants.VERSION_ID, uploadResult.versionId());
                    }
                    populateHttpResponseCode(uploadResult, message);
                }
                continue;
            }
            if (state == null) {
                state = new UploadState();
            } else {
                state.index = 1;
            }
            state.buffer.write(b);

            final String keyName = getConfiguration().getKeyName();
            final String fileName = AWS2S3Utils.determineFileName(keyName);
            final String extension = AWS2S3Utils.determineFileExtension(keyName);
            if (state.initResponse == null && getConfiguration().getNamingStrategy().equals(AWSS3NamingStrategyEnum.random)) {
                state.id = UUID.randomUUID();
            }
            if (state.initResponse == null
                    && getConfiguration().getNamingStrategy().equals(AWSS3NamingStrategyEnum.timestamp)) {
                state.timestamp = System.currentTimeMillis();
            }
            state.dynamicKeyName = fileNameToUpload(fileName, getConfiguration().getNamingStrategy(), extension,
                    state.part, state.id, state.timestamp);
            CreateMultipartUploadRequest.Builder createMultipartUploadRequest
                    = CreateMultipartUploadRequest.builder().bucket(getConfiguration().getBucketName())
                            .key(state.dynamicKeyName).checksumAlgorithm(algorithm);

            String storageClass = AWS2S3Utils.determineStorageClass(exchange, getConfiguration());
            if (storageClass != null) {
                createMultipartUploadRequest.storageClass(storageClass);
            }

            String cannedAcl = exchange.getIn().getHeader(AWS2S3Constants.CANNED_ACL, String.class);
            if (cannedAcl != null) {
                ObjectCannedACL objectAcl = AWS2S3Utils.parseObjectCannedAcl(cannedAcl);
                createMultipartUploadRequest.acl(objectAcl);
            }

            BucketCannedACL acl = exchange.getIn().getHeader(AWS2S3Constants.ACL, BucketCannedACL.class);
            if (acl != null) {
                // note: if cannedacl and acl are both specified the last one will
                // be used. refer to
                // PutObjectRequest#setAccessControlList for more details
                createMultipartUploadRequest.acl(acl.toString());
            }

            AWS2S3Utils.setEncryption(createMultipartUploadRequest, getConfiguration());

            LOG.trace("Initiating multipart upload [{}] from exchange [{}]...", createMultipartUploadRequest, exchange);
            if (state.initResponse == null) {
                state.initResponse
                        = getEndpoint().getS3Client().createMultipartUpload(createMultipartUploadRequest.build());
            }

            try {
                if (totalSize >= getConfiguration().getBatchSize()
                        || state.buffer.size() >= getConfiguration().getBatchSize()
                        || state.index >= getConfiguration().getBatchMessageNumber()) {

                    uploadPart(state);
                    CompleteMultipartUploadResponse uploadResult = completeUpload(state);
                    Message message = getMessageForResponse(exchange);
                    message.setHeader(AWS2S3Constants.E_TAG, uploadResult.eTag());
                    if (uploadResult.versionId() != null) {
                        message.setHeader(AWS2S3Constants.VERSION_ID, uploadResult.versionId());
                    }
                    populateHttpResponseCode(uploadResult, message);
                    state = null;
                    if (getConfiguration().isMultiPartUpload()) {
                        maxRead = Math.toIntExact(getConfiguration().getPartSize());
                    }
                    continue;
                }
                if (getConfiguration().isMultiPartUpload() && state.buffer.size() >= getConfiguration().getPartSize()) {
                    uploadPart(state);
                    maxRead = Math.toIntExact(getConfiguration().getPartSize());
                }

            } catch (Exception e) {
                getEndpoint().getS3Client()
                        .abortMultipartUpload(AbortMultipartUploadRequest.builder().bucket(getConfiguration().getBucketName())
                                .key(state.dynamicKeyName).uploadId(state.initResponse.uploadId()).build());
                throw e;
            }
        }

        if (ObjectHelper.isNotEmpty(state)) {
            // exchange wasn't large enough to send, batch it with subsequent exchanges.
            this.uploadAggregate = state;
        }
    }

    private void processWithTimestampGrouping(final Exchange exchange) throws Exception {
        InputStream is = exchange.getIn().getMandatoryBody(InputStream.class);

        // Extract timestamp from exchange
        Long messageTimestamp = extractTimestampFromExchange(exchange);
        if (messageTimestamp == null) {
            LOG.warn("No valid timestamp found in exchange header '{}', falling back to current time",
                    getConfiguration().getTimestampHeaderName());
            messageTimestamp = System.currentTimeMillis();
        }

        // Calculate the timestamp window
        long timestampWindow = getTimestampWindow(messageTimestamp);

        // one exchange at a time, as without timestamp grouping: the bytes of an exchange are written to the upload of
        // its window whole, and neither another exchange nor the timeout flush can write or upload between its chunks
        lock.lock();
        try {
            writeWithTimestampGrouping(exchange, is, timestampWindow);
        } finally {
            lock.unlock();
        }
    }

    private void writeWithTimestampGrouping(final Exchange exchange, final InputStream is, final long timestampWindow)
            throws Exception {
        byte[] b;
        int maxRead = (getConfiguration().isMultiPartUpload()
                ? Math.toIntExact(getConfiguration().getPartSize()) : getConfiguration().getBufferSize());

        // Get or create upload state for this timestamp window
        UploadState state = timestampBasedUploads.get(timestampWindow);
        if (state != null) {
            state.index++;
            maxRead -= state.buffer.size();
            maxRead = Math.max(1, maxRead);
        }

        while ((b = AWS2S3Utils.toByteArray(is, maxRead)) != null && b.length > 0) {
            if (getConfiguration().isMultiPartUpload())
                maxRead -= b.length;

            try {
                // Get or create upload state for this timestamp window
                if (!timestampBasedUploads.containsKey(timestampWindow)) {
                    UploadState newState = new UploadState();

                    // Generate timestamp-based filename
                    final String keyName = getConfiguration().getKeyName();
                    final String fileName = AWS2S3Utils.determineFileName(keyName);
                    final String extension = AWS2S3Utils.determineFileExtension(keyName);
                    newState.dynamicKeyName = generateTimestampBasedFileName(fileName, extension, timestampWindow,
                            completedUploads(timestampWindow, fileName, extension));

                    // Initialize multipart upload
                    CreateMultipartUploadRequest.Builder createMultipartUploadRequest
                            = CreateMultipartUploadRequest.builder().bucket(getConfiguration().getBucketName())
                                    .key(newState.dynamicKeyName).checksumAlgorithm(algorithm);

                    String storageClass = AWS2S3Utils.determineStorageClass(exchange, getConfiguration());
                    if (storageClass != null) {
                        createMultipartUploadRequest.storageClass(storageClass);
                    }

                    String cannedAcl = exchange.getIn().getHeader(AWS2S3Constants.CANNED_ACL, String.class);
                    if (cannedAcl != null) {
                        ObjectCannedACL objectAcl = AWS2S3Utils.parseObjectCannedAcl(cannedAcl);
                        createMultipartUploadRequest.acl(objectAcl);
                    }

                    BucketCannedACL acl = exchange.getIn().getHeader(AWS2S3Constants.ACL, BucketCannedACL.class);
                    if (acl != null) {
                        createMultipartUploadRequest.acl(acl.toString());
                    }

                    AWS2S3Utils.setEncryption(createMultipartUploadRequest, getConfiguration());

                    LOG.trace("Initiating multipart upload [{}] for timestamp window {}", createMultipartUploadRequest,
                            timestampWindow);
                    newState.initResponse
                            = getEndpoint().getS3Client().createMultipartUpload(createMultipartUploadRequest.build());

                    timestampBasedUploads.put(timestampWindow, newState);
                }
                state = timestampBasedUploads.get(timestampWindow);

                state.buffer.write(b);

                if (getConfiguration().isMultiPartUpload() && state.buffer.size() >= getConfiguration().getPartSize()) {
                    uploadPart(state);
                    maxRead = Math.toIntExact(getConfiguration().getPartSize());
                    continue;
                }

                if (state.buffer.size() >= getConfiguration().getBatchSize()
                        || (state.index >= getConfiguration().getBatchMessageNumber()
                                && state.buffer.size() < getConfiguration().getPartSize())) {

                    if (state.buffer.size() > 0)
                        uploadPart(state);
                    CompleteMultipartUploadResponse uploadResult = completeUpload(state);
                    timestampBasedUploads.remove(timestampWindow);
                    completedUploadsByWindow.merge(timestampWindow, 1, Integer::sum);
                    if (getConfiguration().isMultiPartUpload()) {
                        maxRead = Math.toIntExact(getConfiguration().getPartSize());
                    }

                    Message message = getMessageForResponse(exchange);
                    message.setHeader(AWS2S3Constants.E_TAG, uploadResult.eTag());
                    if (uploadResult.versionId() != null) {
                        message.setHeader(AWS2S3Constants.VERSION_ID, uploadResult.versionId());
                    }
                    populateHttpResponseCode(uploadResult, message);
                }

            } catch (Exception e) {
                if (state != null && state.initResponse != null) {
                    getEndpoint().getS3Client()
                            .abortMultipartUpload(
                                    AbortMultipartUploadRequest.builder().bucket(getConfiguration().getBucketName())
                                            .key(state.dynamicKeyName).uploadId(state.initResponse.uploadId()).build());
                    timestampBasedUploads.remove(timestampWindow);
                }
                throw e;
            }
        }
    }

    private CompleteMultipartUploadResponse completeUpload(UploadState state) {
        CompletedMultipartUpload completeMultipartUpload
                = CompletedMultipartUpload.builder().parts(state.completedParts).build();
        CompleteMultipartUploadRequest compRequest
                = CompleteMultipartUploadRequest.builder().multipartUpload(completeMultipartUpload)
                        .bucket(getConfiguration().getBucketName()).key(state.dynamicKeyName)
                        .uploadId(state.initResponse.uploadId())
                        .build();

        try {
            final CompleteMultipartUploadResponse uploadResult
                    = getEndpoint().getS3Client().completeMultipartUpload(compRequest);

            // Converting the index to String can cause extra overhead
            if (LOG.isDebugEnabled()) {
                LOG.debug("Completed upload for the part {}, multipart {} with etag {} at index {}", part, state.multipartIndex,
                        uploadResult.eTag(),
                        state.index);
            }
            part.getAndIncrement();
            return uploadResult;
        } catch (Exception e) {
            LOG.warn("Error completing multipart upload - Multipart upload will be aborted", e);
            getEndpoint().getS3Client()
                    .abortMultipartUpload(AbortMultipartUploadRequest.builder().bucket(getConfiguration().getBucketName())
                            .key(state.dynamicKeyName).uploadId(state.initResponse.uploadId()).build());
            throw e;
        }
    }

    private void uploadPart(UploadState state) {
        UploadPartRequest uploadRequest = UploadPartRequest.builder().bucket(getConfiguration().getBucketName())
                .key(state.dynamicKeyName).uploadId(state.initResponse.uploadId())
                .partNumber(state.multipartIndex).checksumAlgorithm(algorithm).build();

        LOG.trace("Uploading part {}, multipart {} at index {} for {}", state.part, state.multipartIndex, state.index,
                getConfiguration().getKeyName());

        UploadPartResponse partResponse = getEndpoint().getS3Client()
                .uploadPart(uploadRequest, RequestBody.fromBytes(state.buffer.toByteArray()));
        CompletedPart partUpload = CompletedPart.builder().partNumber(state.multipartIndex)
                .checksumCRC32(partResponse.checksumCRC32()).eTag(partResponse.eTag()).build();
        state.completedParts.add(partUpload);
        state.buffer.reset();
        state.multipartIndex++;
        // the data that failed timeout runs kept is uploaded: count the failed runs again from here
        state.failedTimeoutFlushes = 0;
    }

    private String fileNameToUpload(
            String fileName, AWSS3NamingStrategyEnum strategy, String ext, int part, UUID id, long timestamp) {
        String dynamicKeyName;
        switch (strategy) {
            case progressive:
                if (part > 0) {
                    if (ObjectHelper.isNotEmpty(ext)) {
                        dynamicKeyName = fileName + "-" + part + ext;
                    } else {
                        dynamicKeyName = fileName + "-" + part;
                    }
                } else {
                    if (ObjectHelper.isNotEmpty(ext)) {
                        dynamicKeyName = fileName + ext;
                    } else {
                        dynamicKeyName = fileName;
                    }
                }
                break;
            case random:
                // every upload, the first one of the producer too: a producer that is started again, or another
                // producer with the same keyName, would otherwise replace the first object with its own
                if (ObjectHelper.isNotEmpty(ext)) {
                    dynamicKeyName = fileName + "-" + id.toString() + ext;
                } else {
                    dynamicKeyName = fileName + "-" + id.toString();
                }
                break;
            case timestamp:
                // every upload, as for random
                if (ObjectHelper.isNotEmpty(ext)) {
                    dynamicKeyName = fileName + "-" + timestamp + ext;
                } else {
                    dynamicKeyName = fileName + "-" + timestamp;
                }
                break;
            default:
                throw new IllegalArgumentException("Unsupported operation");
        }
        return dynamicKeyName;
    }

    private long getTimestampWindow(long timestamp) {
        long windowSize = getConfiguration().getTimestampWindowSizeMillis();
        return (timestamp / windowSize) * windowSize;
    }

    /**
     * The number of the completed uploads of a timestamp window. The first time this producer sees the window, it is
     * the number of the objects of the window in the bucket, so an upload after a restart does not replace them.
     */
    private int completedUploads(long timestampWindow, String fileName, String extension) {
        Integer completed = completedUploadsByWindow.get(timestampWindow);
        if (completed == null) {
            completed = uploadsInBucket(generateTimestampBasedFileName(fileName, null, timestampWindow, 0), extension);
            completedUploadsByWindow.put(timestampWindow, completed);
        }
        return completed;
    }

    /**
     * The number of the uploads of a timestamp window stored in the bucket: an object named like the first upload of
     * the window counts 1, an object of the later upload number N counts N + 1, and the highest wins. When the bucket
     * cannot be listed (for example without the s3:ListBucket permission), the count starts from 0.
     */
    private int uploadsInBucket(String windowKey, String extension) {
        String ext = extension != null ? extension : "";
        int uploads = 0;
        try {
            String continuationToken = null;
            do {
                ListObjectsV2Request.Builder request
                        = ListObjectsV2Request.builder().bucket(getConfiguration().getBucketName()).prefix(windowKey);
                if (continuationToken != null) {
                    request.continuationToken(continuationToken);
                }
                ListObjectsV2Response response = getEndpoint().getS3Client().listObjectsV2(request.build());
                for (S3Object object : response.contents()) {
                    uploads = Math.max(uploads, uploadNumber(object.key(), windowKey, ext));
                }
                continuationToken = Boolean.TRUE.equals(response.isTruncated()) ? response.nextContinuationToken() : null;
            } while (continuationToken != null);
        } catch (Exception e) {
            LOG.warn("Cannot list the objects of {} in bucket {}, so its uploads are numbered from the first one and may"
                     + " replace objects uploaded before this producer started: {}",
                    windowKey + ext, getConfiguration().getBucketName(), e.getMessage());
            LOG.debug("Listing the objects of {} failed", windowKey + ext, e);
            return 0;
        }
        return uploads;
    }

    /**
     * 1 for the object of the first upload of the window, N + 1 for the object of the later upload number N, 0 for an
     * object that is not an upload of the window.
     */
    private static int uploadNumber(String key, String windowKey, String extension) {
        if (key == null || key.length() < windowKey.length() + extension.length() || !key.startsWith(windowKey)
                || !key.endsWith(extension)) {
            return 0;
        }
        String suffix = key.substring(windowKey.length(), key.length() - extension.length());
        if (suffix.isEmpty()) {
            return 1;
        }
        // at most 9 digits, so the number fits an int
        if (suffix.length() > 1 && suffix.length() <= 10 && suffix.charAt(0) == '-'
                && suffix.substring(1).chars().allMatch(c -> c >= '0' && c <= '9')) {
            return Integer.parseInt(suffix.substring(1)) + 1;
        }
        return 0;
    }

    /**
     * The name of an upload of a timestamp window: the first upload of the window has the name of the window, a later
     * one (the window got more messages after its upload was completed) gets the number of the uploads before it as a
     * suffix, so it does not replace them.
     */
    private String generateTimestampBasedFileName(
            String baseFileName, String extension, long timestampWindow, int completedUploads) {
        Date windowStart = new Date(timestampWindow);
        Date windowEnd = new Date(timestampWindow + getConfiguration().getTimestampWindowSizeMillis());

        // Use seconds precision for windows smaller than 1 minute, minutes precision otherwise
        String datePattern, timePattern;
        if (getConfiguration().getTimestampWindowSizeMillis() < 60000) {
            datePattern = "yyyyMMdd_HHmmss";
            timePattern = "HHmmss";
        } else {
            datePattern = "yyyyMMdd_HHmm";
            timePattern = "HHmm";
        }

        SimpleDateFormat sdf = new SimpleDateFormat(datePattern);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));

        SimpleDateFormat timeFormat = new SimpleDateFormat(timePattern);
        timeFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
        String timeRange = timeFormat.format(windowStart) + "-" + timeFormat.format(windowEnd);
        if (completedUploads > 0) {
            timeRange = timeRange + "-" + completedUploads;
        }

        if (extension != null && !extension.isEmpty()) {
            return baseFileName + "_" + sdf.format(windowStart) + "_" + timeRange + extension;
        } else {
            return baseFileName + "_" + sdf.format(windowStart) + "_" + timeRange;
        }
    }

    private Long extractTimestampFromExchange(Exchange exchange) {
        String headerName = getConfiguration().getTimestampHeaderName();
        Object timestampObj = exchange.getIn().getHeader(headerName);

        if (timestampObj instanceof Long ts) {
            return ts;
        } else if (timestampObj instanceof Date date) {
            return date.getTime();
        } else if (timestampObj instanceof String str) {
            try {
                return Long.parseLong(str);
            } catch (NumberFormatException e) {
                LOG.warn("Cannot parse timestamp header '{}' with value '{}'", headerName, timestampObj);
                return null;
            }
        } else if (timestampObj != null) {
            LOG.warn("Unsupported timestamp header type: {} for header '{}'", timestampObj.getClass(), headerName);
        }

        return null;
    }

    private void setStartingPart() {
        if (getConfiguration().getNamingStrategy().equals(AWSS3NamingStrategyEnum.progressive)) {
            ArrayList<S3Object> list = new ArrayList<>();
            ListObjectsV2Request request = ListObjectsV2Request.builder().bucket(getConfiguration().getBucketName())
                    .prefix(AWS2S3Utils.determineFileName(getConfiguration().getKeyName())).build();
            ListObjectsV2Iterable listRes = getEndpoint().getS3Client().listObjectsV2Paginator(request);
            listRes.stream()
                    .flatMap(r -> r.contents().stream())
                    .forEach(content -> list.add(content));
            if (!list.isEmpty()) {
                list.sort(Comparator.comparing(S3Object::lastModified));
                int listSize = list.size();
                String fileName = AWS2S3Utils.determineFileName(list.get(listSize - 1).key());
                int position = fileName.lastIndexOf("-");
                if (position != -1) {
                    String partString = fileName.substring(position + 1);
                    if (ObjectHelper.isNotEmpty(partString)) {
                        part.getAndSet(Integer.parseInt(partString) + 1);
                    }
                } else {
                    part.getAndSet(1);
                }
            }
        } else {
            LOG.info("lastPart restarting policy can be used only with progressive naming strategy");
        }
    }

    protected AWS2S3Configuration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public String toString() {
        if (s3ProducerToString == null) {
            s3ProducerToString = "AWS2S3StreamUploadProducer[" + URISupport.sanitizeUri(getEndpoint().getEndpointUri()) + "]";
        }
        return s3ProducerToString;
    }

    @Override
    public AWS2S3Endpoint getEndpoint() {
        return (AWS2S3Endpoint) super.getEndpoint();
    }

    public static Message getMessageForResponse(final Exchange exchange) {
        return exchange.getMessage();
    }

    private static void populateHttpResponseCode(AwsResponse response, Message message) {
        if (response != null && response.sdkHttpResponse() != null) {
            message.setHeader(AWS2S3Constants.HTTP_RESPONSE_CODE, response.sdkHttpResponse().statusCode());
        }
    }

    /**
     * The open upload as it was before an exchange was added to it. When the exchange fails, {@link #restore()} takes
     * the data of the exchange out of the upload again: the exchange is redelivered (or reported as failed), so it must
     * not be stored by a later upload of the data buffered before it.
     */
    private static final class AggregateMark {
        private final UploadState state;
        private final int index;
        private final int bufferSize;
        private final int completedParts;
        private final int multipartIndex;
        private final int failedTimeoutFlushes;
        // the data buffered before the exchange, once a part with it was uploaded during the exchange
        private byte[] buffered;

        AggregateMark(UploadState state) {
            this.state = state;
            this.index = state.index;
            this.bufferSize = state.buffer.size();
            this.completedParts = state.completedParts.size();
            this.multipartIndex = state.multipartIndex;
            this.failedTimeoutFlushes = state.failedTimeoutFlushes;
        }

        void beforeUploadPart() {
            if (buffered == null) {
                buffered = state.buffer.copyOf(bufferSize);
            }
        }

        void restore() {
            // a part uploaded again replaces the part with the same number, and the parts after the restored ones are
            // not completed, so S3 discards them
            if (buffered != null) {
                state.buffer.reset();
                state.buffer.write(buffered, 0, buffered.length);
            } else {
                state.buffer.truncate(bufferSize);
            }
            state.completedParts.subList(completedParts, state.completedParts.size()).clear();
            state.multipartIndex = multipartIndex;
            state.index = index;
            state.failedTimeoutFlushes = failedTimeoutFlushes;
        }
    }

    private class UploadState {
        int index;
        int multipartIndex;
        int part;
        // the runs of the timeout task that failed to upload the buffered data
        int failedTimeoutFlushes;
        List<CompletedPart> completedParts = new ArrayList<>();
        UploadBuffer buffer;
        String dynamicKeyName;
        UUID id;
        long timestamp;
        CreateMultipartUploadResponse initResponse;

        UploadState() {
            index = 1;
            multipartIndex = 1;
            part = AWS2S3StreamUploadProducer.this.part.get();
            buffer = new UploadBuffer();
        }
    }

    /**
     * The buffered data of an upload. {@link AggregateMark} keeps or restores the data buffered before an exchange with
     * at most one copy of it.
     */
    private static final class UploadBuffer extends ByteArrayOutputStream {

        // the first bytes of the buffer, in one copy (toByteArray() would copy the whole buffer first)
        synchronized byte[] copyOf(int length) {
            return Arrays.copyOf(buf, Math.min(length, count));
        }

        // drops the bytes after the given length, without a copy
        synchronized void truncate(int length) {
            count = Math.min(length, count);
        }
    }
}
