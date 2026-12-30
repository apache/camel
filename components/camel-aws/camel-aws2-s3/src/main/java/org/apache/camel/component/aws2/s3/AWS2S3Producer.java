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
package org.apache.camel.component.aws2.s3;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.aws.common.AwsClientBuilderUtil;
import org.apache.camel.component.aws2.s3.utils.AWS2S3Utils;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.PayloadHelper;
import org.apache.camel.trait.message.MessageTrait;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.awscore.AwsResponse;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * A Producer which sends messages to the Amazon Web Service Simple Storage Service
 * <a href="http://aws.amazon.com/s3/">AWS S3</a>
 */
public class AWS2S3Producer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(AWS2S3Producer.class);

    // S3 accepts at most 10,000 parts in a multipart upload
    private static final int MAX_PARTS = 10000;
    // the largest part that a stream of unknown length is read into, which is the largest byte array the JVM allocates
    private static final long MAX_BUFFERED_PART_SIZE = Integer.MAX_VALUE - 8;
    // the largest size of the buffer that the first part of a stream of unknown length starts with, before it grows
    private static final int INITIAL_PART_BUFFER_SIZE = 16 * 1024;

    public AWS2S3Producer(final Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(final Exchange exchange) throws Exception {
        AWS2S3Operations operation = determineOperation(exchange);
        if (ObjectHelper.isEmpty(operation)) {
            if (getConfiguration().isMultiPartUpload()) {
                processMultiPart(exchange);
            } else {
                processSingleOp(exchange);
            }
        } else {
            switch (operation) {
                case copyObject:
                    copyObject(getEndpoint().getS3Client(), exchange);
                    break;
                case deleteObject:
                    deleteObject(getEndpoint().getS3Client(), exchange);
                    break;
                case deleteObjects:
                    deleteObjects(getEndpoint().getS3Client(), exchange);
                    break;
                case listBuckets:
                    listBuckets(getEndpoint().getS3Client(), exchange);
                    break;
                case deleteBucket:
                    deleteBucket(getEndpoint().getS3Client(), exchange);
                    break;
                case listObjects:
                    listObjects(getEndpoint().getS3Client(), exchange);
                    break;
                case getObject:
                    getObject(getEndpoint().getS3Client(), exchange);
                    break;
                case getObjectRange:
                    getObjectRange(getEndpoint().getS3Client(), exchange);
                    break;
                case createDownloadLink:
                    createDownloadLink(exchange);
                    break;
                case createUploadLink:
                    createUploadLink(exchange);
                    break;
                case headBucket:
                    headBucket(getEndpoint().getS3Client(), exchange);
                    break;
                case headObject:
                    headObject(getEndpoint().getS3Client(), exchange);
                    break;
                case restoreObject:
                    restoreObject(getEndpoint().getS3Client(), exchange);
                    break;
                case getObjectTagging:
                    getObjectTagging(getEndpoint().getS3Client(), exchange);
                    break;
                case putObjectTagging:
                    putObjectTagging(getEndpoint().getS3Client(), exchange);
                    break;
                case deleteObjectTagging:
                    deleteObjectTagging(getEndpoint().getS3Client(), exchange);
                    break;
                case getObjectAcl:
                    getObjectAcl(getEndpoint().getS3Client(), exchange);
                    break;
                case putObjectAcl:
                    putObjectAcl(getEndpoint().getS3Client(), exchange);
                    break;
                case createBucket:
                    createBucket(getEndpoint().getS3Client(), exchange);
                    break;
                case getBucketTagging:
                    getBucketTagging(getEndpoint().getS3Client(), exchange);
                    break;
                case putBucketTagging:
                    putBucketTagging(getEndpoint().getS3Client(), exchange);
                    break;
                case deleteBucketTagging:
                    deleteBucketTagging(getEndpoint().getS3Client(), exchange);
                    break;
                case getBucketVersioning:
                    getBucketVersioning(getEndpoint().getS3Client(), exchange);
                    break;
                case putBucketVersioning:
                    putBucketVersioning(getEndpoint().getS3Client(), exchange);
                    break;
                case getBucketPolicy:
                    getBucketPolicy(getEndpoint().getS3Client(), exchange);
                    break;
                case putBucketPolicy:
                    putBucketPolicy(getEndpoint().getS3Client(), exchange);
                    break;
                case deleteBucketPolicy:
                    deleteBucketPolicy(getEndpoint().getS3Client(), exchange);
                    break;
                default:
                    throw new IllegalArgumentException("Unsupported operation");
            }
        }
    }

    public void processMultiPart(final Exchange exchange) throws Exception {
        Object obj = exchange.getIn().getBody();
        InputStream inputStream;
        File filePayload = null;

        // the content-length may already be known
        long contentLength = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_LENGTH, -1, Long.class);

        // Need to check if the message body is WrappedFile
        if (obj instanceof WrappedFile<?> wf) {
            // Get file length from WrappedFile before unwrapping (works for remote files like SFTP)
            if (contentLength <= 0) {
                contentLength = wf.getFileLength();
            }
            obj = wf.getFile();
        }
        if (obj instanceof File f) {
            filePayload = f;
            inputStream = new FileInputStream(f);
            contentLength = f.length();
        } else {
            // okay we use input stream
            inputStream = exchange.getIn().getMandatoryBody(InputStream.class);
            contentLength = bodyLength(obj, inputStream, contentLength);
            if (contentLength <= 0) {
                contentLength = PayloadHelper.getLength(inputStream);
                if (contentLength == -1) {
                    if (getConfiguration().getPartSize() <= MAX_BUFFERED_PART_SIZE) {
                        // upload the stream part by part as it is read, without copying it first to learn its length
                        try {
                            uploadStreamOfUnknownLength(exchange, inputStream);
                        } catch (Throwable e) {
                            closeStream(inputStream, e);
                            throw e;
                        }
                        closeStream(inputStream, null);
                        return;
                    }
                    // a part of partSize bytes does not fit in a byte array: copy the data to calculate the length,
                    // which uses stream caching so big payloads are spooled to disk when spooling is enabled
                    LOG.debug("The content length is not defined. It needs to be determined by copying the data");
                    inputStream = PayloadHelper.cacheStream(exchange, inputStream);
                    contentLength = PayloadHelper.getLength(inputStream);
                }
            }
        }

        Map<String, String> objectMetadata = determineMetadata(exchange);

        long partSize = getConfiguration().getPartSize();
        if (contentLength == 0 || contentLength < partSize) {
            // optimize to do a single op if content length is known and < part size
            LOG.debug("Payload size < partSize ({} > {}). Uploading payload in single operation", contentLength, partSize);
            try {
                doPutObject(exchange, objectMetadata, filePayload, inputStream, contentLength);
            } finally {
                IOHelper.close(inputStream);
            }
            return;
        }

        LOG.debug("Payload size >= partSize ({} > {}). Uploading payload using multi-part operation", contentLength, partSize);

        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        CreateMultipartUploadRequest.Builder createMultipartUploadRequest
                = createMultipartUploadRequest(exchange, bucketName, keyName, objectMetadata);

        LOG.trace("Initiating multipart upload [{}] from exchange [{}]...", createMultipartUploadRequest, exchange);

        CreateMultipartUploadResponse initResponse
                = getEndpoint().getS3Client().createMultipartUpload(createMultipartUploadRequest.build());
        List<CompletedPart> completedParts = new ArrayList<CompletedPart>();
        CompleteMultipartUploadResponse uploadResult;

        long position = 0;
        try {
            for (int part = 1; position < contentLength; part++) {
                partSize = Math.min(partSize, contentLength - position);

                UploadPartRequest uploadRequest = UploadPartRequest.builder().bucket(bucketName)
                        .key(keyName).uploadId(initResponse.uploadId())
                        .partNumber(part).build();

                LOG.debug("Uploading multi-part [{}] at position: [{}] for {}", part, position, keyName);

                String etag = getEndpoint().getS3Client()
                        .uploadPart(uploadRequest, RequestBody.fromInputStream(inputStream, partSize)).eTag();
                CompletedPart partUpload = CompletedPart.builder().partNumber(part).eTag(etag).build();
                completedParts.add(partUpload);
                position += partSize;
            }

            uploadResult = completeMultipartUpload(bucketName, keyName, initResponse.uploadId(), completedParts);
        } catch (Exception e) {
            abortMultipartUpload(bucketName, keyName, initResponse.uploadId(), e);
            throw e;
        } finally {
            IOHelper.close(inputStream);
        }

        setMultipartUploadResult(exchange, uploadResult, bucketName, keyName);

        if (ObjectHelper.isNotEmpty(filePayload) && getConfiguration().isDeleteAfterWrite()) {
            FileUtil.deleteFile(filePayload);
        }
    }

    /**
     * Uploads a stream whose length is not known without copying it first. The stream is read into a buffer of partSize
     * bytes, and each part is uploaded as soon as the buffer is full, so at most one part is held in memory. A stream
     * that ends before the first part is full is uploaded with a single PutObject, as a body of known length smaller
     * than partSize is.
     */
    private void uploadStreamOfUnknownLength(final Exchange exchange, final InputStream body) throws Exception {
        final long partSize = getConfiguration().getPartSize();
        if (partSize <= 0) {
            throw new IllegalArgumentException(
                    "partSize must be greater than 0 to upload a stream of unknown length, but it is " + partSize);
        }

        // resolve the key and the bucket before the stream is read
        final Message in = exchange.getIn();
        final Object originalBody = in.getBody();
        final String keyName;
        final String bucketName;
        final InputStream inputStream;
        if (originalBody == body) {
            // the body is the stream to upload, and an expression of keyName or bucketName can read it: it reads a
            // stream that keeps the bytes, so that they are uploaded too
            final RecordingInputStream recording = new RecordingInputStream(body);
            final boolean dataTypeAware = in.hasTrait(MessageTrait.DATA_AWARE);
            final Object dataType = dataTypeAware ? in.getPayloadForTrait(MessageTrait.DATA_AWARE) : null;
            in.setBody(recording);
            try {
                keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());
                bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
            } finally {
                in.setBody(originalBody);
                if (dataTypeAware) {
                    in.setPayloadForTrait(MessageTrait.DATA_AWARE, dataType);
                }
            }
            inputStream = recording.replay();
        } else {
            // the stream was converted from another body (such as a URL): the expressions see that body, as before
            keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());
            bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
            inputStream = body;
        }
        Map<String, String> objectMetadata = determineMetadata(exchange);

        // read the first part: the buffer doubles up to partSize, so that a small body does not allocate a whole part.
        // It starts at partSize halved as often as needed, so that its last growth is from half of partSize
        int initialSize = (int) partSize;
        while (initialSize > INITIAL_PART_BUFFER_SIZE) {
            initialSize = (initialSize + 1) / 2;
        }
        byte[] buffer = new byte[initialSize];
        int length = inputStream.readNBytes(buffer, 0, buffer.length);
        while (length == buffer.length && buffer.length < partSize) {
            buffer = Arrays.copyOf(buffer, (int) Math.min(2L * buffer.length, partSize));
            length += inputStream.readNBytes(buffer, length, buffer.length - length);
        }

        if (length < partSize) {
            LOG.debug("Payload of unknown length < partSize ({} < {}). Uploading payload in single operation", length,
                    partSize);
            doPutObject(exchange, bucketName, keyName, objectMetadata, null, new ByteArrayInputStream(buffer, 0, length),
                    length);
            return;
        }

        LOG.debug("Payload of unknown length >= partSize ({}). Uploading payload using multi-part operation as it is read",
                partSize);

        CreateMultipartUploadRequest.Builder createMultipartUploadRequest
                = createMultipartUploadRequest(exchange, bucketName, keyName, objectMetadata);

        LOG.trace("Initiating multipart upload [{}] from exchange [{}]...", createMultipartUploadRequest, exchange);

        final S3Client s3Client = getEndpoint().getS3Client();
        final String uploadId = s3Client.createMultipartUpload(createMultipartUploadRequest.build()).uploadId();
        List<CompletedPart> completedParts = new ArrayList<>();
        CompleteMultipartUploadResponse uploadResult;

        long position = 0;
        try {
            for (int part = 1;; part++) {
                UploadPartRequest uploadRequest = UploadPartRequest.builder().bucket(bucketName)
                        .key(keyName).uploadId(uploadId)
                        .partNumber(part).build();

                LOG.debug("Uploading multi-part [{}] at position: [{}] for {}", part, position, keyName);

                String etag = s3Client.uploadPart(uploadRequest, partRequestBody(buffer, length)).eTag();
                completedParts.add(CompletedPart.builder().partNumber(part).eTag(etag).build());
                position += length;

                if (length < buffer.length) {
                    // the stream ended within this part
                    break;
                }
                if (part == MAX_PARTS) {
                    // a single byte more is enough to know that the payload does not fit
                    if (inputStream.read() != -1) {
                        throw new IllegalArgumentException(
                                "The payload is larger than " + MAX_PARTS + " parts of partSize (" + partSize
                                                           + " bytes), and S3 accepts at most " + MAX_PARTS
                                                           + " parts in a multipart upload. Increase partSize to upload"
                                                           + " a payload of unknown length of this size.");
                    }
                    break;
                }
                // the client has sent the part when uploadPart returns, so the buffer can be filled with the next one
                length = inputStream.readNBytes(buffer, 0, buffer.length);
                if (length == 0) {
                    // the stream ended at the end of this part
                    break;
                }
            }

            uploadResult = completeMultipartUpload(bucketName, keyName, uploadId, completedParts);
        } catch (Throwable e) {
            abortMultipartUpload(bucketName, keyName, uploadId, e);
            throw e;
        }

        LOG.debug("Uploaded {} bytes in {} parts for {}", position, completedParts.size(), keyName);

        setMultipartUploadResult(exchange, uploadResult, bucketName, keyName);
    }

    /**
     * The body of a part held in the given buffer. Each call to newStream() starts again at the first byte, so the SDK
     * can send the part again when it retries the request.
     */
    private static RequestBody partRequestBody(byte[] buffer, int length) {
        return RequestBody.fromContentProvider(() -> new ByteArrayInputStream(buffer, 0, length), length,
                "application/octet-stream");
    }

    private CreateMultipartUploadRequest.Builder createMultipartUploadRequest(
            Exchange exchange, String bucketName, String keyName, Map<String, String> objectMetadata) {
        CreateMultipartUploadRequest.Builder createMultipartUploadRequest
                = CreateMultipartUploadRequest.builder().bucket(bucketName).key(keyName).metadata(objectMetadata);

        String storageClass = AWS2S3Utils.determineStorageClass(exchange, getConfiguration());
        if (ObjectHelper.isNotEmpty(storageClass)) {
            createMultipartUploadRequest.storageClass(storageClass);
        }

        String cannedAcl = exchange.getIn().getHeader(AWS2S3Constants.CANNED_ACL, String.class);
        if (ObjectHelper.isNotEmpty(cannedAcl)) {
            ObjectCannedACL objectAcl = AWS2S3Utils.parseObjectCannedAcl(cannedAcl);
            createMultipartUploadRequest.acl(objectAcl);
        }

        String grantFullControl = exchange.getIn().getHeader(AWS2S3Constants.GRANT_FULL_CONTROL, String.class);
        if (ObjectHelper.isNotEmpty(grantFullControl)) {
            createMultipartUploadRequest.grantFullControl(grantFullControl);
        }

        String grantRead = exchange.getIn().getHeader(AWS2S3Constants.GRANT_READ, String.class);
        if (ObjectHelper.isNotEmpty(grantRead)) {
            createMultipartUploadRequest.grantRead(grantRead);
        }

        String grantReadACP = exchange.getIn().getHeader(AWS2S3Constants.GRANT_READ_ACP, String.class);
        if (ObjectHelper.isNotEmpty(grantReadACP)) {
            createMultipartUploadRequest.grantReadACP(grantReadACP);
        }

        String grantWriteACP = exchange.getIn().getHeader(AWS2S3Constants.GRANT_WRITE_ACP, String.class);
        if (ObjectHelper.isNotEmpty(grantWriteACP)) {
            createMultipartUploadRequest.grantWriteACP(grantWriteACP);
        }

        BucketCannedACL acl = exchange.getIn().getHeader(AWS2S3Constants.ACL, BucketCannedACL.class);
        if (ObjectHelper.isNotEmpty(acl)) {
            // note: if cannedacl and acl are both specified the last one will
            // be used. refer to
            // PutObjectRequest#setAccessControlList for more details
            createMultipartUploadRequest.acl(acl.toString());
        }

        String contentType = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_TYPE, String.class);
        if (ObjectHelper.isNotEmpty(contentType)) {
            createMultipartUploadRequest.contentType(contentType);
        }

        String cacheControl = exchange.getIn().getHeader(AWS2S3Constants.CACHE_CONTROL, String.class);
        if (ObjectHelper.isNotEmpty(cacheControl)) {
            createMultipartUploadRequest.cacheControl(cacheControl);
        }

        String contentDisposition = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_DISPOSITION, String.class);
        if (ObjectHelper.isNotEmpty(contentDisposition)) {
            createMultipartUploadRequest.contentDisposition(contentDisposition);
        }

        String contentEncoding = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_ENCODING, String.class);
        if (ObjectHelper.isNotEmpty(contentEncoding)) {
            createMultipartUploadRequest.contentEncoding(contentEncoding);
        }

        AWS2S3Utils.setEncryption(createMultipartUploadRequest, getConfiguration());

        return createMultipartUploadRequest;
    }

    private CompleteMultipartUploadResponse completeMultipartUpload(
            String bucketName, String keyName, String uploadId, List<CompletedPart> completedParts) {
        LOG.debug("Completing multi-part upload for {}", keyName);
        CompletedMultipartUpload completeMultipartUpload = CompletedMultipartUpload.builder().parts(completedParts).build();
        CompleteMultipartUploadRequest.Builder compRequestBuilder = CompleteMultipartUploadRequest.builder()
                .multipartUpload(completeMultipartUpload).bucket(bucketName).key(keyName)
                .uploadId(uploadId);
        if (getConfiguration().isConditionalWritesEnabled()) {
            compRequestBuilder.ifNoneMatch("*");
        }
        return getEndpoint().getS3Client().completeMultipartUpload(compRequestBuilder.build());
    }

    /**
     * Aborts a multipart upload that failed. When the abort fails too, its error is added as suppressed to the error
     * that made the upload fail, which is the one to report.
     */
    private void abortMultipartUpload(String bucketName, String keyName, String uploadId, Throwable cause) {
        // the client does not send a request on an interrupted thread: clear the interrupt for the abort, then
        // restore it
        boolean interrupted = Thread.interrupted();
        try {
            getEndpoint().getS3Client()
                    .abortMultipartUpload(AbortMultipartUploadRequest.builder().bucket(bucketName)
                            .key(keyName).uploadId(uploadId).build());
        } catch (Throwable e) {
            LOG.warn("Cannot abort the multipart upload {} of {} in bucket {}: {}", uploadId, keyName, bucketName,
                    e.getMessage());
            if (e != cause) {
                cause.addSuppressed(e);
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Closes the stream of an upload. When the upload failed, an error of the close is added as suppressed to the error
     * of the upload, which is the one to report. When the object is stored, an exception of the close does not make the
     * upload fail.
     */
    private static void closeStream(InputStream inputStream, Throwable cause) {
        try {
            inputStream.close();
        } catch (Throwable e) {
            if (cause == null) {
                if (e instanceof Error error) {
                    throw error;
                }
                LOG.debug("Cannot close the stream of the uploaded payload: {}", e.getMessage(), e);
            } else if (e != cause) {
                cause.addSuppressed(e);
            }
        }
    }

    /**
     * A stream that keeps the bytes read from it, and is not closed by its readers. {@link #replay()} gives the stream
     * again from its first byte.
     */
    private static final class RecordingInputStream extends InputStream {
        private final InputStream in;
        private final ByteArrayOutputStream recorded = new ByteArrayOutputStream(0);

        RecordingInputStream(InputStream in) {
            this.in = in;
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) {
                recorded.write(b);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            if (n > 0) {
                recorded.write(b, off, n);
            }
            return n;
        }

        @Override
        public int available() throws IOException {
            return in.available();
        }

        @Override
        public void close() {
            // the stream is still to be uploaded
        }

        InputStream replay() {
            if (recorded.size() == 0) {
                return in;
            }
            return new SequenceInputStream(new ByteArrayInputStream(recorded.toByteArray()), in);
        }
    }

    private static void setMultipartUploadResult(
            Exchange exchange, CompleteMultipartUploadResponse uploadResult, String bucketName, String keyName) {
        Message message = getMessageForResponse(exchange);
        message.setHeader(AWS2S3Constants.E_TAG, uploadResult.eTag());
        message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
        message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
        if (ObjectHelper.isNotEmpty(uploadResult.versionId())) {
            message.setHeader(AWS2S3Constants.VERSION_ID, uploadResult.versionId());
        }
        populateHttpResponseCode(uploadResult, message);
    }

    public void processSingleOp(final Exchange exchange) throws Exception {
        // the content-length may already be known
        long contentLength = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_LENGTH, -1, Long.class);

        Object obj = exchange.getIn().getMandatoryBody();
        InputStream inputStream = null;
        File filePayload = null;

        try {
            // Need to check if the message body is WrappedFile
            if (obj instanceof WrappedFile<?> wrappedFile) {
                contentLength = wrappedFile.getFileLength();
                obj = wrappedFile.getFile();
            }
            if (obj instanceof File file) {
                // optimize for file payload
                filePayload = file;
                contentLength = filePayload.length();
            } else {
                // okay we use input stream
                inputStream = exchange.getIn().getMandatoryBody(InputStream.class);
                contentLength = bodyLength(obj, inputStream, contentLength);
                if (contentLength <= 0) {
                    contentLength = PayloadHelper.getLength(inputStream);
                    if (contentLength == -1) {
                        // fallback to copy the data to calculate the length, which uses stream caching
                        // so big payloads are spooled to disk when spooling is enabled
                        LOG.debug("The content length is not defined. It needs to be determined by copying the data");
                        inputStream = PayloadHelper.cacheStream(exchange, inputStream);
                        contentLength = PayloadHelper.getLength(inputStream);
                    }
                }
            }

            Map<String, String> objectMetadata = determineMetadata(exchange);
            doPutObject(exchange, objectMetadata, filePayload, inputStream, contentLength);
        } finally {
            IOHelper.close(inputStream);
        }

        if (getConfiguration().isDeleteAfterWrite() && filePayload != null) {
            FileUtil.deleteFile(filePayload);
        }
    }

    /**
     * The length of the body when it is known without reading it (such as a java.nio.file.Path, byte[], String or
     * stream cache), otherwise the given content-length header. The header is not used for a body of known length, as
     * it can be stale once the route changed the body (for example the length of an object read by the consumer), and
     * the SDK sends exactly that many bytes.
     */
    private static long bodyLength(Object body, InputStream inputStream, long contentLengthHeader) {
        long length = PayloadHelper.getLength(body);
        if (length < 0) {
            length = PayloadHelper.getLength(inputStream);
        }
        return length >= 0 ? length : contentLengthHeader;
    }

    private void doPutObject(
            Exchange exchange, Map<String, String> objectMetadata,
            File file, InputStream inputStream, long contentLength) {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());
        doPutObject(exchange, bucketName, keyName, objectMetadata, file, inputStream, contentLength);
    }

    private void doPutObject(
            Exchange exchange, String bucketName, String keyName, Map<String, String> objectMetadata,
            File file, InputStream inputStream, long contentLength) {
        PutObjectRequest.Builder putObjectRequest = PutObjectRequest.builder();
        putObjectRequest.bucket(bucketName).key(keyName).metadata(objectMetadata);

        String storageClass = AWS2S3Utils.determineStorageClass(exchange, getConfiguration());
        if (ObjectHelper.isNotEmpty(storageClass)) {
            putObjectRequest.storageClass(storageClass);
        }

        String cannedAcl = exchange.getIn().getHeader(AWS2S3Constants.CANNED_ACL, String.class);
        if (ObjectHelper.isNotEmpty(cannedAcl)) {
            ObjectCannedACL objectAcl = AWS2S3Utils.parseObjectCannedAcl(cannedAcl);
            putObjectRequest.acl(objectAcl);
        }

        String grantFullControl = exchange.getIn().getHeader(AWS2S3Constants.GRANT_FULL_CONTROL, String.class);
        if (ObjectHelper.isNotEmpty(grantFullControl)) {
            putObjectRequest.grantFullControl(grantFullControl);
        }

        String grantRead = exchange.getIn().getHeader(AWS2S3Constants.GRANT_READ, String.class);
        if (ObjectHelper.isNotEmpty(grantRead)) {
            putObjectRequest.grantRead(grantRead);
        }

        String grantReadACP = exchange.getIn().getHeader(AWS2S3Constants.GRANT_READ_ACP, String.class);
        if (ObjectHelper.isNotEmpty(grantReadACP)) {
            putObjectRequest.grantReadACP(grantReadACP);
        }

        String grantWriteACP = exchange.getIn().getHeader(AWS2S3Constants.GRANT_WRITE_ACP, String.class);
        if (ObjectHelper.isNotEmpty(grantWriteACP)) {
            putObjectRequest.grantWriteACP(grantWriteACP);
        }

        String contentType = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_TYPE, String.class);
        if (ObjectHelper.isNotEmpty(contentType)) {
            putObjectRequest.contentType(contentType);
        }

        String cacheControl = exchange.getIn().getHeader(AWS2S3Constants.CACHE_CONTROL, String.class);
        if (ObjectHelper.isNotEmpty(cacheControl)) {
            putObjectRequest.cacheControl(cacheControl);
        }

        String contentDisposition = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_DISPOSITION, String.class);
        if (ObjectHelper.isNotEmpty(contentDisposition)) {
            putObjectRequest.contentDisposition(contentDisposition);
        }

        String contentEncoding = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_ENCODING, String.class);
        if (ObjectHelper.isNotEmpty(contentEncoding)) {
            putObjectRequest.contentEncoding(contentEncoding);
        }

        if (contentLength > 0) {
            putObjectRequest.contentLength(contentLength);
        }

        BucketCannedACL acl = exchange.getIn().getHeader(AWS2S3Constants.ACL, BucketCannedACL.class);
        if (ObjectHelper.isNotEmpty(acl)) {
            // note: if cannedacl and acl are both specified the last one will
            // be used. refer to
            // PutObjectRequest#setAccessControlList for more details
            putObjectRequest.acl(acl.toString());
        }

        String contentMd5 = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_MD5, String.class);
        if (ObjectHelper.isNotEmpty(contentMd5)) {
            putObjectRequest.contentMD5(contentMd5);
        }

        if (getConfiguration().isUseAwsKMS()) {
            // without a key id, S3 uses the AWS managed key aws/s3, as for a multipart upload
            putObjectRequest.serverSideEncryption(ServerSideEncryption.AWS_KMS);
            if (ObjectHelper.isNotEmpty(getConfiguration().getAwsKMSKeyId())) {
                putObjectRequest.ssekmsKeyId(getConfiguration().getAwsKMSKeyId());
            }
        }

        if (getConfiguration().isUseSSES3()) {
            putObjectRequest.serverSideEncryption(ServerSideEncryption.AES256);
        }

        if (getConfiguration().isUseCustomerKey()) {
            if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyId())) {
                putObjectRequest.sseCustomerKey(getConfiguration().getCustomerKeyId());
            }
            if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyMD5())) {
                putObjectRequest.sseCustomerKeyMD5(getConfiguration().getCustomerKeyMD5());
            }
            if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerAlgorithm())) {
                putObjectRequest.sseCustomerAlgorithm(getConfiguration().getCustomerAlgorithm());
            }
        }

        if (getConfiguration().isConditionalWritesEnabled()) {
            putObjectRequest.ifNoneMatch("*");
        }

        LOG.trace("Put object [{}] from exchange [{}]...", putObjectRequest, exchange);

        RequestBody rb;
        if (file != null) {
            rb = RequestBody.fromFile(file);
        } else {
            rb = RequestBody.fromInputStream(inputStream, contentLength);
        }

        PutObjectResponse putObjectResult = getEndpoint().getS3Client().putObject(putObjectRequest.build(), rb);

        LOG.trace("Received result [{}]", putObjectResult);

        Message message = getMessageForResponse(exchange);
        message.setHeader(AWS2S3Constants.E_TAG, putObjectResult.eTag());
        message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
        message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
        if (ObjectHelper.isNotEmpty(putObjectResult.versionId())) {
            message.setHeader(AWS2S3Constants.VERSION_ID, putObjectResult.versionId());
        }
        populateHttpResponseCode(putObjectResult, message);
    }

    private void copyObject(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());
        final String destinationKey = exchange.getIn().getHeader(AWS2S3Constants.DESTINATION_KEY, String.class);
        final String bucketNameDestination = exchange.getIn().getHeader(AWS2S3Constants.BUCKET_DESTINATION_NAME, String.class);
        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof CopyObjectRequest req) {
                CopyObjectResponse result = s3Client.copyObject(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "copyObject operation requires CopyObjectRequest in POJO mode");
            }
        } else {
            if (ObjectHelper.isEmpty(bucketNameDestination)) {
                throw new IllegalArgumentException("Bucket Name Destination must be specified for copyObject Operation");
            }
            if (ObjectHelper.isEmpty(destinationKey)) {
                throw new IllegalArgumentException("Destination Key must be specified for copyObject Operation");
            }
            CopyObjectRequest.Builder copyObjectRequest = CopyObjectRequest.builder().destinationBucket(bucketNameDestination)
                    .destinationKey(destinationKey).sourceBucket(bucketName).sourceKey(keyName);

            String storageClass = AWS2S3Utils.determineStorageClass(exchange, getConfiguration());
            if (ObjectHelper.isNotEmpty(storageClass)) {
                copyObjectRequest.storageClass(storageClass);
            }

            String cannedAcl = exchange.getIn().getHeader(AWS2S3Constants.CANNED_ACL, String.class);
            if (ObjectHelper.isNotEmpty(cannedAcl)) {
                copyObjectRequest.acl(AWS2S3Utils.parseObjectCannedAcl(cannedAcl));
            }

            Map<String, String> objectMetadata = determineMetadata(exchange);
            if (!objectMetadata.isEmpty()) {
                copyObjectRequest.metadata(objectMetadata);
                copyObjectRequest.metadataDirective(MetadataDirective.REPLACE);
                String contentType = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_TYPE, String.class);
                if (ObjectHelper.isNotEmpty(contentType)) {
                    copyObjectRequest.contentType(contentType);
                }
                String cacheControl = exchange.getIn().getHeader(AWS2S3Constants.CACHE_CONTROL, String.class);
                if (ObjectHelper.isNotEmpty(cacheControl)) {
                    copyObjectRequest.cacheControl(cacheControl);
                }
                String contentDisposition = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_DISPOSITION, String.class);
                if (ObjectHelper.isNotEmpty(contentDisposition)) {
                    copyObjectRequest.contentDisposition(contentDisposition);
                }
                String contentEncoding = exchange.getIn().getHeader(AWS2S3Constants.CONTENT_ENCODING, String.class);
                if (ObjectHelper.isNotEmpty(contentEncoding)) {
                    copyObjectRequest.contentEncoding(contentEncoding);
                }
            }

            if (getConfiguration().isUseAwsKMS()) {
                // without a key id, S3 uses the AWS managed key aws/s3, as for a multipart upload
                copyObjectRequest.serverSideEncryption(ServerSideEncryption.AWS_KMS);
                if (ObjectHelper.isNotEmpty(getConfiguration().getAwsKMSKeyId())) {
                    copyObjectRequest.ssekmsKeyId(getConfiguration().getAwsKMSKeyId());
                }
            }

            if (getConfiguration().isUseSSES3()) {
                copyObjectRequest.serverSideEncryption(ServerSideEncryption.AES256);
            }

            if (getConfiguration().isUseCustomerKey()) {
                // the source object was stored with SSE-C, so the same customer key must also be supplied as the
                // copy-source key, otherwise S3 cannot decrypt the source and rejects the copy
                if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyId())) {
                    copyObjectRequest.copySourceSSECustomerKey(getConfiguration().getCustomerKeyId());
                    copyObjectRequest.sseCustomerKey(getConfiguration().getCustomerKeyId());
                }
                if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyMD5())) {
                    copyObjectRequest.copySourceSSECustomerKeyMD5(getConfiguration().getCustomerKeyMD5());
                    copyObjectRequest.sseCustomerKeyMD5(getConfiguration().getCustomerKeyMD5());
                }
                if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerAlgorithm())) {
                    copyObjectRequest.copySourceSSECustomerAlgorithm(getConfiguration().getCustomerAlgorithm());
                    copyObjectRequest.sseCustomerAlgorithm(getConfiguration().getCustomerAlgorithm());
                }
            }
            final String ifMatchCondition = exchange.getMessage().getHeader(AWS2S3Constants.IF_MATCH_CONDITION, String.class);
            final Instant ifModifiedSinceCondition
                    = exchange.getMessage().getHeader(AWS2S3Constants.IF_MODIFIED_SINCE_CONDITION, Instant.class);
            final String ifNoneMatchCondition
                    = exchange.getMessage().getHeader(AWS2S3Constants.IF_NONE_MATCH_CONDITION, String.class);
            final Instant ifUnmodifiedSince
                    = exchange.getMessage().getHeader(AWS2S3Constants.IF_UNMODIFIED_SINCE_CONDITION, Instant.class);
            if (ObjectHelper.isNotEmpty(ifMatchCondition)) {
                copyObjectRequest.copySourceIfMatch(ifMatchCondition);
            }
            if (ObjectHelper.isNotEmpty(ifModifiedSinceCondition)) {
                copyObjectRequest.copySourceIfModifiedSince(ifModifiedSinceCondition);
            }
            if (ObjectHelper.isNotEmpty(ifNoneMatchCondition)) {
                copyObjectRequest.copySourceIfNoneMatch(ifNoneMatchCondition);
            }
            if (ObjectHelper.isNotEmpty(ifUnmodifiedSince)) {
                copyObjectRequest.copySourceIfUnmodifiedSince(ifUnmodifiedSince);
            }

            CopyObjectResponse copyObjectResult = s3Client.copyObject(copyObjectRequest.build());

            Message message = getMessageForResponse(exchange);
            if (ObjectHelper.isNotEmpty(copyObjectResult.versionId())) {
                message.setHeader(AWS2S3Constants.VERSION_ID, copyObjectResult.versionId());
            }
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(copyObjectResult, message);
        }
    }

    private void deleteObject(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof DeleteObjectRequest req) {
                DeleteObjectResponse result = s3Client.deleteObject(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(true);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "deleteObject operation requires DeleteObjectRequest in POJO mode");
            }
        } else {
            DeleteObjectRequest.Builder deleteObjectRequest = DeleteObjectRequest.builder().bucket(bucketName).key(keyName);
            DeleteObjectResponse result = s3Client.deleteObject(deleteObjectRequest.build());

            Message message = getMessageForResponse(exchange);
            message.setBody(true);
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void listBuckets(S3Client s3Client, Exchange exchange) {
        ListBucketsRequest.Builder builder = ListBucketsRequest.builder();

        String continuationToken = exchange.getIn().getHeader(AWS2S3Constants.CONTINUATION_TOKEN, String.class);
        if (ObjectHelper.isNotEmpty(continuationToken)) {
            builder.continuationToken(continuationToken);
        }
        Integer maxKeys = exchange.getIn().getHeader(AWS2S3Constants.MAX_KEYS, Integer.class);
        if (ObjectHelper.isNotEmpty(maxKeys)) {
            builder.maxBuckets(maxKeys);
        }

        ListBucketsResponse bucketsList = s3Client.listBuckets(builder.build());

        Message message = getMessageForResponse(exchange);
        message.setBody(bucketsList.buckets());
        setContinuationToken(message, bucketsList.continuationToken());
        populateHttpResponseCode(bucketsList, message);
    }

    /**
     * Sets the token of the next page on the out message, and removes the header when the page just listed is the last
     * one, so that a route that loops on the header stops.
     */
    private static void setContinuationToken(Message message, String nextContinuationToken) {
        boolean truncated = ObjectHelper.isNotEmpty(nextContinuationToken);
        if (truncated) {
            message.setHeader(AWS2S3Constants.CONTINUATION_TOKEN, nextContinuationToken);
        } else {
            message.removeHeader(AWS2S3Constants.CONTINUATION_TOKEN);
        }
        message.setHeader(AWS2S3Constants.IS_TRUNCATED, truncated);
    }

    private void deleteBucket(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof DeleteBucketRequest req) {
                DeleteBucketResponse resp = s3Client.deleteBucket(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(resp);
                populateHttpResponseCode(resp, message);
            } else {
                throw new IllegalArgumentException(
                        "deleteBucket operation requires DeleteBucketRequest in POJO mode");
            }
        } else {
            DeleteBucketRequest.Builder deleteBucketRequest = DeleteBucketRequest.builder().bucket(bucketName);
            DeleteBucketResponse resp = s3Client.deleteBucket(deleteBucketRequest.build());

            Message message = getMessageForResponse(exchange);
            message.setBody(resp);
            populateHttpResponseCode(resp, message);
        }
    }

    private void getObject(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof GetObjectRequest req) {
                Message message = getMessageForResponse(exchange);
                if (getConfiguration().isIgnoreBody()) {
                    // a HEAD request returns the same metadata, without downloading the content of the object
                    populateMetadata(s3Client.headObject(AWS2S3Utils.toHeadObjectRequest(req)), message);
                } else {
                    ResponseInputStream<GetObjectResponse> res
                            = s3Client.getObject(req, ResponseTransformer.toInputStream());
                    message.setBody(res);
                    populateMetadata(res, message);
                }
            } else {
                throw new IllegalArgumentException(
                        "getObject operation requires GetObjectRequest in POJO mode");
            }
        } else {
            final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
            final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());
            final String ifMatchCondition = exchange.getMessage().getHeader(AWS2S3Constants.IF_MATCH_CONDITION, String.class);
            final Instant ifModifiedSinceCondition
                    = exchange.getMessage().getHeader(AWS2S3Constants.IF_MODIFIED_SINCE_CONDITION, Instant.class);
            final String ifNoneMatchCondition
                    = exchange.getMessage().getHeader(AWS2S3Constants.IF_NONE_MATCH_CONDITION, String.class);
            final Instant ifUnmodifiedSince
                    = exchange.getMessage().getHeader(AWS2S3Constants.IF_UNMODIFIED_SINCE_CONDITION, Instant.class);
            GetObjectRequest.Builder req = GetObjectRequest.builder().bucket(bucketName).key(keyName);
            if (ObjectHelper.isNotEmpty(ifMatchCondition)) {
                req.ifMatch(ifMatchCondition);
            }
            if (ObjectHelper.isNotEmpty(ifModifiedSinceCondition)) {
                req.ifModifiedSince(ifModifiedSinceCondition);
            }
            if (ObjectHelper.isNotEmpty(ifNoneMatchCondition)) {
                req.ifNoneMatch(ifNoneMatchCondition);
            }
            if (ObjectHelper.isNotEmpty(ifUnmodifiedSince)) {
                req.ifUnmodifiedSince(ifUnmodifiedSince);
            }
            if (getConfiguration().isUseCustomerKey()) {
                if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyId())) {
                    req.sseCustomerKey(getConfiguration().getCustomerKeyId());
                }
                if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyMD5())) {
                    req.sseCustomerKeyMD5(getConfiguration().getCustomerKeyMD5());
                }
                if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerAlgorithm())) {
                    req.sseCustomerAlgorithm(getConfiguration().getCustomerAlgorithm());
                }
            }
            Message message = getMessageForResponse(exchange);
            if (getConfiguration().isIgnoreBody()) {
                // a HEAD request returns the same metadata, without downloading the content of the object
                populateMetadata(s3Client.headObject(AWS2S3Utils.toHeadObjectRequest(req.build())), message);
            } else {
                ResponseInputStream<GetObjectResponse> res
                        = s3Client.getObject(req.build(), ResponseTransformer.toInputStream());
                message.setBody(res);
                populateMetadata(res, message);
            }
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
        }
    }

    private void getObjectRange(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());
        final String rangeStart = exchange.getIn().getHeader(AWS2S3Constants.RANGE_START, String.class);
        final String rangeEnd = exchange.getIn().getHeader(AWS2S3Constants.RANGE_END, String.class);

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof GetObjectRequest req) {
                ResponseInputStream<GetObjectResponse> res
                        = s3Client.getObject(req, ResponseTransformer.toInputStream());
                Message message = getMessageForResponse(exchange);
                message.setBody(res);
                populateHttpResponseCode(res.response(), message);
            } else {
                throw new IllegalArgumentException(
                        "getObjectRange operation requires GetObjectRequest in POJO mode");
            }
        } else {
            if (ObjectHelper.isEmpty(rangeStart) || ObjectHelper.isEmpty(rangeEnd)) {
                throw new IllegalArgumentException(
                        "A Range start and range end header must be configured to perform a range get operation.");
            }

            GetObjectRequest.Builder req = GetObjectRequest.builder().bucket(bucketName).key(keyName)
                    .range("bytes=" + Long.parseLong(rangeStart) + "-" + Long.parseLong(rangeEnd));
            if (getConfiguration().isUseCustomerKey()) {
                if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyId())) {
                    req.sseCustomerKey(getConfiguration().getCustomerKeyId());
                }
                if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyMD5())) {
                    req.sseCustomerKeyMD5(getConfiguration().getCustomerKeyMD5());
                }
                if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerAlgorithm())) {
                    req.sseCustomerAlgorithm(getConfiguration().getCustomerAlgorithm());
                }
            }
            ResponseInputStream<GetObjectResponse> res = s3Client.getObject(req.build(), ResponseTransformer.toInputStream());

            Message message = getMessageForResponse(exchange);
            message.setBody(res);
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(res.response(), message);
        }
    }

    private void listObjects(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof ListObjectsV2Request req) {
                ListObjectsV2Response objectList = s3Client.listObjectsV2(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(objectList.contents());
                setContinuationToken(message, objectList.nextContinuationToken());
                populateHttpResponseCode(objectList, message);
            } else {
                throw new IllegalArgumentException(
                        "listObjects operation requires ListObjectsV2Request in POJO mode");
            }
        } else {
            final String delimiter
                    = exchange.getIn().getHeader(AWS2S3Constants.DELIMITER, getConfiguration().getDelimiter(), String.class);
            final String prefix
                    = exchange.getIn().getHeader(AWS2S3Constants.PREFIX, getConfiguration().getPrefix(), String.class);

            final ListObjectsV2Request.Builder builder = ListObjectsV2Request
                    .builder()
                    .bucket(bucketName)
                    .delimiter(delimiter)
                    .prefix(prefix);

            String continuationToken = exchange.getIn().getHeader(AWS2S3Constants.CONTINUATION_TOKEN, String.class);
            if (ObjectHelper.isNotEmpty(continuationToken)) {
                builder.continuationToken(continuationToken);
            }
            Integer maxKeys = exchange.getIn().getHeader(AWS2S3Constants.MAX_KEYS, Integer.class);
            if (ObjectHelper.isNotEmpty(maxKeys)) {
                builder.maxKeys(maxKeys);
            }

            ListObjectsV2Response objectList = s3Client.listObjectsV2(builder.build());

            Message message = getMessageForResponse(exchange);
            message.setBody(objectList.contents());
            setContinuationToken(message, objectList.nextContinuationToken());
            populateHttpResponseCode(objectList, message);
        }
    }

    private void createDownloadLink(Exchange exchange) {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());

        long milliSeconds = 0;

        Long expirationMillis = exchange.getIn().getHeader(AWS2S3Constants.DOWNLOAD_LINK_EXPIRATION_TIME, Long.class);
        if (ObjectHelper.isNotEmpty(expirationMillis)) {
            milliSeconds += expirationMillis;
        } else {
            milliSeconds += 1000 * 60 * 60;
        }

        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(bucketName)
                .key(keyName)
                .build();

        GetObjectPresignRequest getObjectPresignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMillis(milliSeconds))
                .getObjectRequest(getObjectRequest)
                .build();

        S3Presigner presigner = getOrCreatePresigner();
        PresignedGetObjectRequest presignedGetObjectRequest;
        try {
            presignedGetObjectRequest = presigner.presignGetObject(getObjectPresignRequest);
        } finally {
            if (ObjectHelper.isEmpty(getConfiguration().getAmazonS3Presigner())) {
                presigner.close();
            }
        }

        Message message = getMessageForResponse(exchange);
        message.setBody(presignedGetObjectRequest.url().toString());
        message.setHeader(AWS2S3Constants.DOWNLOAD_LINK_BROWSER_COMPATIBLE, presignedGetObjectRequest.isBrowserExecutable());
        message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
        message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);

        if (!presignedGetObjectRequest.isBrowserExecutable()) {
            LOG.debug(
                    "The download link url is not browser compatible and please check the option of checksum validations in Amazon S3 client");
            message.setHeader(AWS2S3Constants.DOWNLOAD_LINK_HTTP_REQUEST_HEADERS,
                    presignedGetObjectRequest.httpRequest().headers());
            presignedGetObjectRequest.signedPayload().ifPresent(payload -> {
                message.setHeader(AWS2S3Constants.DOWNLOAD_LINK_SIGNED_PAYLOAD, payload.asUtf8String());
            });
        }
    }

    private void headBucket(S3Client s3Client, Exchange exchange) {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        Message message = getMessageForResponse(exchange);
        boolean exists = true;
        try {
            HeadBucketResponse headBucketResponse = s3Client.headBucket(HeadBucketRequest.builder().bucket(bucketName).build());
            if (!getConfiguration().isIgnoreBody()) {
                message.setBody(headBucketResponse);
            }
            populateHttpResponseCode(headBucketResponse, message);
        } catch (NoSuchBucketException e) {
            exists = false;
        }
        message.setHeader(AWS2S3Constants.BUCKET_EXISTS, exists);
    }

    private void headObject(S3Client s3Client, Exchange exchange) {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());
        HeadObjectRequest.Builder req = HeadObjectRequest.builder().bucket(bucketName).key(keyName);
        if (getConfiguration().isUseCustomerKey()) {
            // S3 answers 400 to a HEAD of an object stored with SSE-C, unless the same customer key is sent
            if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyId())) {
                req.sseCustomerKey(getConfiguration().getCustomerKeyId());
            }
            if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerKeyMD5())) {
                req.sseCustomerKeyMD5(getConfiguration().getCustomerKeyMD5());
            }
            if (ObjectHelper.isNotEmpty(getConfiguration().getCustomerAlgorithm())) {
                req.sseCustomerAlgorithm(getConfiguration().getCustomerAlgorithm());
            }
        }
        HeadObjectResponse headObjectResponse = s3Client.headObject(req.build());

        Message message = getMessageForResponse(exchange);
        message.setBody(headObjectResponse);
        populateHttpResponseCode(headObjectResponse, message);
    }

    private void deleteObjects(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof DeleteObjectsRequest deleteObjectsRequest) {
                DeleteObjectsResponse result = s3Client.deleteObjects(deleteObjectsRequest);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "deleteObjects operation requires DeleteObjectsRequest in POJO mode");
            }
        } else {
            List<String> keysToDelete = exchange.getIn().getHeader(AWS2S3Constants.KEYS_TO_DELETE, List.class);
            if (ObjectHelper.isEmpty(keysToDelete)) {
                throw new IllegalArgumentException("Keys to delete must be specified for deleteObjects Operation");
            }

            List<ObjectIdentifier> objectIdentifiers = new ArrayList<>();
            for (String key : keysToDelete) {
                objectIdentifiers.add(ObjectIdentifier.builder().key(key).build());
            }

            Delete delete = Delete.builder().objects(objectIdentifiers).build();
            DeleteObjectsRequest deleteObjectsRequest = DeleteObjectsRequest.builder()
                    .bucket(bucketName)
                    .delete(delete)
                    .build();

            DeleteObjectsResponse result = s3Client.deleteObjects(deleteObjectsRequest);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            populateHttpResponseCode(result, message);
        }
    }

    private void restoreObject(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof RestoreObjectRequest restoreObjectRequest) {
                RestoreObjectResponse result = s3Client.restoreObject(restoreObjectRequest);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "restoreObject operation requires RestoreObjectRequest in POJO mode");
            }
        } else {
            Integer days = exchange.getIn().getHeader(AWS2S3Constants.RESTORE_DAYS, 1, Integer.class);
            String tier = exchange.getIn().getHeader(AWS2S3Constants.RESTORE_TIER, "Standard", String.class);

            GlacierJobParameters glacierJobParameters = GlacierJobParameters.builder()
                    .tier(Tier.fromValue(tier))
                    .build();

            RestoreRequest restoreRequest = RestoreRequest.builder()
                    .days(days)
                    .glacierJobParameters(glacierJobParameters)
                    .build();

            RestoreObjectRequest.Builder requestBuilder = RestoreObjectRequest.builder()
                    .bucket(bucketName)
                    .key(keyName)
                    .restoreRequest(restoreRequest);

            RestoreObjectResponse result = s3Client.restoreObject(requestBuilder.build());

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void getObjectTagging(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof GetObjectTaggingRequest getObjectTaggingRequest) {
                GetObjectTaggingResponse result = s3Client.getObjectTagging(getObjectTaggingRequest);
                Message message = getMessageForResponse(exchange);
                message.setBody(result.tagSet());
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "getObjectTagging operation requires GetObjectTaggingRequest in POJO mode");
            }
        } else {
            GetObjectTaggingRequest request = GetObjectTaggingRequest.builder()
                    .bucket(bucketName)
                    .key(keyName)
                    .build();

            GetObjectTaggingResponse result = s3Client.getObjectTagging(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result.tagSet());
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void putObjectTagging(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof PutObjectTaggingRequest putObjectTaggingRequest) {
                PutObjectTaggingResponse result = s3Client.putObjectTagging(putObjectTaggingRequest);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "putObjectTagging operation requires PutObjectTaggingRequest in POJO mode");
            }
        } else {
            Map<String, String> tags = exchange.getIn().getHeader(AWS2S3Constants.OBJECT_TAGS, Map.class);
            if (ObjectHelper.isEmpty(tags)) {
                throw new IllegalArgumentException("Object tags must be specified for putObjectTagging Operation");
            }

            List<Tag> tagSet = new ArrayList<>();
            for (Map.Entry<String, String> entry : tags.entrySet()) {
                tagSet.add(Tag.builder().key(entry.getKey()).value(entry.getValue()).build());
            }

            Tagging tagging = Tagging.builder().tagSet(tagSet).build();
            PutObjectTaggingRequest request = PutObjectTaggingRequest.builder()
                    .bucket(bucketName)
                    .key(keyName)
                    .tagging(tagging)
                    .build();

            PutObjectTaggingResponse result = s3Client.putObjectTagging(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void deleteObjectTagging(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof DeleteObjectTaggingRequest deleteObjectTaggingRequest) {
                DeleteObjectTaggingResponse result = s3Client.deleteObjectTagging(deleteObjectTaggingRequest);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "deleteObjectTagging operation requires DeleteObjectTaggingRequest in POJO mode");
            }
        } else {
            DeleteObjectTaggingRequest request = DeleteObjectTaggingRequest.builder()
                    .bucket(bucketName)
                    .key(keyName)
                    .build();

            DeleteObjectTaggingResponse result = s3Client.deleteObjectTagging(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void getObjectAcl(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof GetObjectAclRequest getObjectAclRequest) {
                GetObjectAclResponse result = s3Client.getObjectAcl(getObjectAclRequest);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "getObjectAcl operation requires GetObjectAclRequest in POJO mode");
            }
        } else {
            GetObjectAclRequest request = GetObjectAclRequest.builder()
                    .bucket(bucketName)
                    .key(keyName)
                    .build();

            GetObjectAclResponse result = s3Client.getObjectAcl(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void putObjectAcl(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof PutObjectAclRequest putObjectAclRequest) {
                PutObjectAclResponse result = s3Client.putObjectAcl(putObjectAclRequest);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "putObjectAcl operation requires PutObjectAclRequest in POJO mode");
            }
        } else {
            String cannedAcl = exchange.getIn().getHeader(AWS2S3Constants.CANNED_ACL, String.class);
            if (ObjectHelper.isEmpty(cannedAcl)) {
                throw new IllegalArgumentException("Canned ACL must be specified for putObjectAcl Operation");
            }

            ObjectCannedACL objectCannedACL = AWS2S3Utils.parseObjectCannedAcl(cannedAcl);
            PutObjectAclRequest request = PutObjectAclRequest.builder()
                    .bucket(bucketName)
                    .key(keyName)
                    .acl(objectCannedACL)
                    .build();

            PutObjectAclResponse result = s3Client.putObjectAcl(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void createUploadLink(Exchange exchange) {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());
        final String keyName = AWS2S3Utils.determineKey(exchange, getConfiguration());

        long milliSeconds = 0;

        Long expirationMillis = exchange.getIn().getHeader(AWS2S3Constants.UPLOAD_LINK_EXPIRATION_TIME, Long.class);
        if (ObjectHelper.isNotEmpty(expirationMillis)) {
            milliSeconds += expirationMillis;
        } else {
            milliSeconds += 1000 * 60 * 60;
        }

        PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                .bucket(bucketName)
                .key(keyName)
                .build();

        PutObjectPresignRequest putObjectPresignRequest
                = PutObjectPresignRequest.builder()
                        .signatureDuration(Duration.ofMillis(milliSeconds))
                        .putObjectRequest(putObjectRequest)
                        .build();

        S3Presigner presigner = getOrCreatePresigner();
        PresignedPutObjectRequest presignedPutObjectRequest;
        try {
            presignedPutObjectRequest = presigner.presignPutObject(putObjectPresignRequest);
        } finally {
            if (ObjectHelper.isEmpty(getConfiguration().getAmazonS3Presigner())) {
                presigner.close();
            }
        }

        Message message = getMessageForResponse(exchange);
        message.setBody(presignedPutObjectRequest.url().toString());
        message.setHeader(AWS2S3Constants.UPLOAD_LINK_BROWSER_COMPATIBLE, presignedPutObjectRequest.isBrowserExecutable());
        message.setHeader(AWS2S3Constants.PRODUCED_KEY, keyName);
        message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);

        if (!presignedPutObjectRequest.isBrowserExecutable()) {
            LOG.debug(
                    "The upload link url is not browser compatible and please check the option of checksum validations in Amazon S3 client");
            message.setHeader(AWS2S3Constants.UPLOAD_LINK_HTTP_REQUEST_HEADERS,
                    presignedPutObjectRequest.httpRequest().headers());
            presignedPutObjectRequest.signedPayload().ifPresent(payload -> {
                message.setHeader(AWS2S3Constants.UPLOAD_LINK_SIGNED_PAYLOAD, payload.asUtf8String());
            });
        }
    }

    private S3Presigner getOrCreatePresigner() {
        if (ObjectHelper.isNotEmpty(getConfiguration().getAmazonS3Presigner())) {
            return getConfiguration().getAmazonS3Presigner();
        }

        S3Presigner.Builder builder = S3Presigner.builder();
        // the same credentials as the S3 client that Camel creates: without credentials options, the default chain
        AwsCredentialsProvider credentialsProvider = AwsClientBuilderUtil.resolveCredentialsProvider(getConfiguration());
        if (credentialsProvider != null) {
            builder.credentialsProvider(credentialsProvider);
        }
        if (ObjectHelper.isNotEmpty(getConfiguration().getRegion())) {
            builder.region(Region.of(getConfiguration().getRegion()));
        }

        if (getConfiguration().isForcePathStyle()) {
            builder.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
        }

        String uriEndpointOverride = getConfiguration().getUriEndpointOverride();
        if (getConfiguration().isOverrideEndpoint() && ObjectHelper.isNotEmpty(uriEndpointOverride)) {
            builder.endpointOverride(URI.create(uriEndpointOverride));
        }

        return builder.build();
    }

    private void createBucket(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof CreateBucketRequest req) {
                CreateBucketResponse result = s3Client.createBucket(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "createBucket operation requires CreateBucketRequest in POJO mode");
            }
        } else {
            CreateBucketRequest.Builder requestBuilder = CreateBucketRequest.builder().bucket(bucketName);

            // Add location constraint if region is not us-east-1
            String region = getConfiguration().getRegion();
            if (ObjectHelper.isNotEmpty(region) && !region.equals("us-east-1")) {
                CreateBucketConfiguration bucketConfiguration = CreateBucketConfiguration.builder()
                        .locationConstraint(BucketLocationConstraint.fromValue(region))
                        .build();
                requestBuilder.createBucketConfiguration(bucketConfiguration);
            }

            CreateBucketResponse result = s3Client.createBucket(requestBuilder.build());

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void getBucketTagging(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof GetBucketTaggingRequest req) {
                GetBucketTaggingResponse result = s3Client.getBucketTagging(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result.tagSet());
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "getBucketTagging operation requires GetBucketTaggingRequest in POJO mode");
            }
        } else {
            GetBucketTaggingRequest request = GetBucketTaggingRequest.builder()
                    .bucket(bucketName)
                    .build();

            GetBucketTaggingResponse result = s3Client.getBucketTagging(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result.tagSet());
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void putBucketTagging(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof PutBucketTaggingRequest req) {
                PutBucketTaggingResponse result = s3Client.putBucketTagging(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "putBucketTagging operation requires PutBucketTaggingRequest in POJO mode");
            }
        } else {
            Map<String, String> tags = exchange.getIn().getHeader(AWS2S3Constants.BUCKET_TAGS, Map.class);
            if (ObjectHelper.isEmpty(tags)) {
                throw new IllegalArgumentException("Bucket tags must be specified for putBucketTagging Operation");
            }

            List<Tag> tagSet = new ArrayList<>();
            for (Map.Entry<String, String> entry : tags.entrySet()) {
                tagSet.add(Tag.builder().key(entry.getKey()).value(entry.getValue()).build());
            }

            Tagging tagging = Tagging.builder().tagSet(tagSet).build();
            PutBucketTaggingRequest request = PutBucketTaggingRequest.builder()
                    .bucket(bucketName)
                    .tagging(tagging)
                    .build();

            PutBucketTaggingResponse result = s3Client.putBucketTagging(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void deleteBucketTagging(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof DeleteBucketTaggingRequest req) {
                DeleteBucketTaggingResponse result = s3Client.deleteBucketTagging(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "deleteBucketTagging operation requires DeleteBucketTaggingRequest in POJO mode");
            }
        } else {
            DeleteBucketTaggingRequest request = DeleteBucketTaggingRequest.builder()
                    .bucket(bucketName)
                    .build();

            DeleteBucketTaggingResponse result = s3Client.deleteBucketTagging(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void getBucketVersioning(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof GetBucketVersioningRequest req) {
                GetBucketVersioningResponse result = s3Client.getBucketVersioning(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "getBucketVersioning operation requires GetBucketVersioningRequest in POJO mode");
            }
        } else {
            GetBucketVersioningRequest request = GetBucketVersioningRequest.builder()
                    .bucket(bucketName)
                    .build();

            GetBucketVersioningResponse result = s3Client.getBucketVersioning(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void putBucketVersioning(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof PutBucketVersioningRequest req) {
                PutBucketVersioningResponse result = s3Client.putBucketVersioning(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "putBucketVersioning operation requires PutBucketVersioningRequest in POJO mode");
            }
        } else {
            String versioningStatus = exchange.getIn().getHeader(AWS2S3Constants.VERSIONING_STATUS, String.class);
            if (ObjectHelper.isEmpty(versioningStatus)) {
                throw new IllegalArgumentException("Versioning status must be specified for putBucketVersioning Operation");
            }

            VersioningConfiguration.Builder versioningConfigBuilder = VersioningConfiguration.builder()
                    .status(BucketVersioningStatus.fromValue(versioningStatus));

            String mfaDelete = exchange.getIn().getHeader(AWS2S3Constants.MFA_DELETE, String.class);
            if (ObjectHelper.isNotEmpty(mfaDelete)) {
                versioningConfigBuilder.mfaDelete(MFADelete.fromValue(mfaDelete));
            }

            PutBucketVersioningRequest request = PutBucketVersioningRequest.builder()
                    .bucket(bucketName)
                    .versioningConfiguration(versioningConfigBuilder.build())
                    .build();

            PutBucketVersioningResponse result = s3Client.putBucketVersioning(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void getBucketPolicy(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof GetBucketPolicyRequest req) {
                GetBucketPolicyResponse result = s3Client.getBucketPolicy(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result.policy());
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "getBucketPolicy operation requires GetBucketPolicyRequest in POJO mode");
            }
        } else {
            GetBucketPolicyRequest request = GetBucketPolicyRequest.builder()
                    .bucket(bucketName)
                    .build();

            GetBucketPolicyResponse result = s3Client.getBucketPolicy(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result.policy());
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void putBucketPolicy(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof PutBucketPolicyRequest req) {
                PutBucketPolicyResponse result = s3Client.putBucketPolicy(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "putBucketPolicy operation requires PutBucketPolicyRequest in POJO mode");
            }
        } else {
            String policy = exchange.getIn().getHeader(AWS2S3Constants.BUCKET_POLICY, String.class);
            if (ObjectHelper.isEmpty(policy)) {
                throw new IllegalArgumentException("Bucket policy must be specified for putBucketPolicy Operation");
            }

            PutBucketPolicyRequest request = PutBucketPolicyRequest.builder()
                    .bucket(bucketName)
                    .policy(policy)
                    .build();

            PutBucketPolicyResponse result = s3Client.putBucketPolicy(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private void deleteBucketPolicy(S3Client s3Client, Exchange exchange) throws InvalidPayloadException {
        final String bucketName = AWS2S3Utils.determineBucketName(exchange, getConfiguration());

        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof DeleteBucketPolicyRequest req) {
                DeleteBucketPolicyResponse result = s3Client.deleteBucketPolicy(req);
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
                populateHttpResponseCode(result, message);
            } else {
                throw new IllegalArgumentException(
                        "deleteBucketPolicy operation requires DeleteBucketPolicyRequest in POJO mode");
            }
        } else {
            DeleteBucketPolicyRequest request = DeleteBucketPolicyRequest.builder()
                    .bucket(bucketName)
                    .build();

            DeleteBucketPolicyResponse result = s3Client.deleteBucketPolicy(request);

            Message message = getMessageForResponse(exchange);
            message.setBody(result);
            message.setHeader(AWS2S3Constants.PRODUCED_BUCKET_NAME, bucketName);
            populateHttpResponseCode(result, message);
        }
    }

    private AWS2S3Operations determineOperation(Exchange exchange) {
        AWS2S3Operations operation = exchange.getIn().getHeader(AWS2S3Constants.S3_OPERATION, AWS2S3Operations.class);
        if (operation == null) {
            operation = getConfiguration().getOperation();
        }
        return operation;
    }

    private Map<String, String> determineMetadata(final Exchange exchange) {
        Map<String, String> objectMetadata = new HashMap<>();

        Map<String, String> metadata = exchange.getIn().getHeader(AWS2S3Constants.METADATA, Map.class);
        if (ObjectHelper.isNotEmpty(metadata)) {
            objectMetadata.putAll(metadata);
        }

        return objectMetadata;
    }

    private static void populateMetadata(ResponseInputStream<GetObjectResponse> res, Message message) {
        message.setHeader(AWS2S3Constants.E_TAG, res.response().eTag());
        message.setHeader(AWS2S3Constants.VERSION_ID, res.response().versionId());
        message.setHeader(AWS2S3Constants.CONTENT_TYPE, res.response().contentType());
        message.setHeader(AWS2S3Constants.CONTENT_LENGTH, res.response().contentLength());
        message.setHeader(AWS2S3Constants.CONTENT_ENCODING, res.response().contentEncoding());
        message.setHeader(AWS2S3Constants.CONTENT_DISPOSITION, res.response().contentDisposition());
        message.setHeader(AWS2S3Constants.CACHE_CONTROL, res.response().cacheControl());
        message.setHeader(AWS2S3Constants.SERVER_SIDE_ENCRYPTION, res.response().serverSideEncryption());
        message.setHeader(AWS2S3Constants.EXPIRATION_TIME, res.response().expiration());
        message.setHeader(AWS2S3Constants.REPLICATION_STATUS, res.response().replicationStatus());
        message.setHeader(AWS2S3Constants.STORAGE_CLASS, res.response().storageClass());
        message.setHeader(AWS2S3Constants.METADATA, res.response().metadata());
        populateLastModified(res.response().lastModified(), message);
        populateHttpResponseCode(res.response(), message);
    }

    private static void populateMetadata(HeadObjectResponse res, Message message) {
        message.setHeader(AWS2S3Constants.E_TAG, res.eTag());
        message.setHeader(AWS2S3Constants.VERSION_ID, res.versionId());
        message.setHeader(AWS2S3Constants.CONTENT_TYPE, res.contentType());
        message.setHeader(AWS2S3Constants.CONTENT_LENGTH, res.contentLength());
        message.setHeader(AWS2S3Constants.CONTENT_ENCODING, res.contentEncoding());
        message.setHeader(AWS2S3Constants.CONTENT_DISPOSITION, res.contentDisposition());
        message.setHeader(AWS2S3Constants.CACHE_CONTROL, res.cacheControl());
        message.setHeader(AWS2S3Constants.SERVER_SIDE_ENCRYPTION, res.serverSideEncryption());
        message.setHeader(AWS2S3Constants.EXPIRATION_TIME, res.expiration());
        message.setHeader(AWS2S3Constants.REPLICATION_STATUS, res.replicationStatus());
        message.setHeader(AWS2S3Constants.STORAGE_CLASS, res.storageClass());
        message.setHeader(AWS2S3Constants.METADATA, res.metadata());
        populateLastModified(res.lastModified(), message);
        populateHttpResponseCode(res, message);
    }

    /**
     * Sets the last modified time of the object, and the message timestamp, as the consumer does.
     */
    private static void populateLastModified(Instant lastModified, Message message) {
        if (lastModified != null) {
            message.setHeader(AWS2S3Constants.LAST_MODIFIED, lastModified);
            message.setHeader(AWS2S3Constants.MESSAGE_TIMESTAMP, lastModified.getEpochSecond() * 1000);
        }
    }

    private static void populateHttpResponseCode(AwsResponse response, Message message) {
        if (response != null && response.sdkHttpResponse() != null) {
            message.setHeader(AWS2S3Constants.HTTP_RESPONSE_CODE, response.sdkHttpResponse().statusCode());
        }
    }

    protected AWS2S3Configuration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public AWS2S3Endpoint getEndpoint() {
        return (AWS2S3Endpoint) super.getEndpoint();
    }

    public static Message getMessageForResponse(final Exchange exchange) {
        return exchange.getMessage();
    }

}
