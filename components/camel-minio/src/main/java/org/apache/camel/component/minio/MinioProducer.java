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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.minio.CopyObjectArgs;
import io.minio.GetObjectArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.Http;
import io.minio.ListObjectsArgs;
import io.minio.MinioClient;
import io.minio.ObjectWriteResponse;
import io.minio.PutObjectArgs;
import io.minio.RemoveBucketArgs;
import io.minio.RemoveObjectArgs;
import io.minio.RemoveObjectsArgs;
import io.minio.Result;
import io.minio.SourceObject;
import io.minio.errors.MinioException;
import io.minio.messages.DeleteResult;
import io.minio.messages.Item;
import io.minio.messages.ListAllMyBucketsResult;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.WrappedFile;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.PayloadHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.util.ObjectHelper.isEmpty;
import static org.apache.camel.util.ObjectHelper.isNotEmpty;

/**
 * A Producer which sends messages to the Minio Simple Storage
 */
@Deprecated(since = "4.23")
public class MinioProducer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(MinioProducer.class);

    public MinioProducer(final Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (getConfiguration().getServerSideEncryption() != null
                && getConfiguration().getServerSideEncryptionCustomerKey() != null) {
            throw new IllegalArgumentException(
                    "Only one of serverSideEncryption or serverSideEncryptionCustomerKey can be configured");
        }
    }

    public static Message getMessageForResponse(final Exchange exchange) {
        return exchange.getMessage();
    }

    @Override
    public void process(final Exchange exchange) throws Exception {
        MinioOperations operation = determineOperation(exchange);
        MinioClient minioClient = getEndpoint().getMinioClient();
        if (isEmpty(operation)) {
            putObject(minioClient, exchange);
        } else {
            switch (operation) {
                case copyObject:
                    copyObject(minioClient, exchange);
                    break;
                case deleteObject:
                    deleteObject(minioClient, exchange);
                    break;
                case deleteObjects:
                    deleteObjects(minioClient, exchange);
                    break;
                case listBuckets:
                    listBuckets(minioClient, exchange);
                    break;
                case deleteBucket:
                    deleteBucket(minioClient, exchange);
                    break;
                case listObjects:
                    listObjects(minioClient, exchange);
                    break;
                case getObject:
                    getObject(minioClient, exchange);
                    break;
                case getObjectRange, getPartialObject:
                    getObjectRange(minioClient, exchange);
                    break;
                case createDownloadLink:
                    createPresignedUrl(minioClient, exchange, Http.Method.GET);
                    break;
                case createUploadLink:
                    createPresignedUrl(minioClient, exchange, Http.Method.PUT);
                    break;
                default:
                    throw new IllegalArgumentException("Unsupported operation");
            }
        }
    }

    public void putObject(MinioClient minioClient, final Exchange exchange) throws Exception {
        if (getConfiguration().isPojoRequest()) {
            PutObjectArgs.Builder payload = exchange.getIn().getMandatoryBody(PutObjectArgs.Builder.class);
            if (isNotEmpty(payload)) {
                ObjectWriteResponse putObjectResult = minioClient.putObject(payload.build());
                Message message = getMessageForResponse(exchange);
                message.setHeader(MinioConstants.E_TAG, putObjectResult.etag());
                if (isNotEmpty(putObjectResult.versionId())) {
                    message.setHeader(MinioConstants.VERSION_ID, putObjectResult.versionId());
                }
            }
        } else {
            final String bucketName = determineBucketName(exchange);
            final String objectName = determineObjectName(exchange);
            Map<String, String> objectMetadata = determineMetadata(exchange);
            Map<String, String> objectHeaders = determineObjectHeaders(exchange);
            Map<String, String> extraHeaders = determineExtraHeaders(exchange);

            // the content-length may already be known
            Long knownLength = exchange.getIn().getHeader(MinioConstants.CONTENT_LENGTH, Long.class);
            long contentLength = knownLength != null ? knownLength : -1;

            // Use getBody() first to check for WrappedFile before any type conversion
            Object object = exchange.getIn().getBody();
            InputStream inputStream = null;
            File filePayload = null;
            try {
                // Need to check if the message body is WrappedFile
                if (object instanceof WrappedFile<?> wf) {
                    // Get file length from WrappedFile before unwrapping (works for remote files like SFTP)
                    contentLength = wf.getFileLength();
                    object = wf.getFile();
                }
                if (object == null) {
                    throw new IllegalArgumentException("Message body is null");
                }
                if (object instanceof File file) {
                    filePayload = file;
                    inputStream = new FileInputStream(filePayload);
                    contentLength = bodyLength(filePayload, inputStream, contentLength);
                } else {
                    inputStream = exchange.getMessage().getMandatoryBody(InputStream.class);
                    contentLength = bodyLength(object, inputStream, contentLength);
                    if (contentLength == -1) {
                        // fallback to copy the data to calculate the length, which uses stream caching
                        // so big payloads are spooled to disk when spooling is enabled
                        LOG.debug("The content length is not defined. It needs to be determined by copying the data");
                        inputStream = PayloadHelper.cacheStream(exchange, inputStream);
                        contentLength = PayloadHelper.getLength(inputStream);
                    }
                }
                doPutObject(exchange, bucketName, objectName, objectMetadata, objectHeaders, extraHeaders, inputStream,
                        contentLength);
            } finally {
                IOHelper.close(inputStream);
            }

            if (getConfiguration().isDeleteAfterWrite() && isNotEmpty(filePayload)) {
                FileUtil.deleteFile(filePayload);
            }
        }
    }

    /**
     * The length of the body when it is known without reading it: the body is a file, java.nio.file.Path, byte[] or
     * stream cache, or its input stream is backed by a byte array or a file (a String body is converted to a
     * ByteArrayInputStream). Otherwise the given content length (the content-length header, or the length of a
     * WrappedFile) when it is positive, else -1. The header is not used for a body of known length, as it can be stale
     * once the route changed the body (for example the length of an object read by the consumer), and the client sends
     * exactly that many bytes.
     */
    private static long bodyLength(Object body, InputStream inputStream, long contentLength) {
        long length = PayloadHelper.getLength(body);
        if (length < 0) {
            length = PayloadHelper.getLength(inputStream);
        }
        if (length >= 0) {
            return length;
        }
        return contentLength > 0 ? contentLength : -1;
    }

    private void doPutObject(
            Exchange exchange, String bucketName, String objectName, Map<String, String> objectMetadata,
            Map<String, String> objectHeaders, Map<String, String> extraHeaders, InputStream inputStream,
            long contentLength)
            throws IOException, MinioException {
        PutObjectArgs.Builder putObjectRequest = PutObjectArgs.builder()
                .stream(inputStream, contentLength, -1L)
                .bucket(bucketName)
                .object(objectName)
                .userMetadata(objectMetadata);

        String contentType = exchange.getIn().getHeader(MinioConstants.CONTENT_TYPE, String.class);
        if (isNotEmpty(contentType)) {
            putObjectRequest.contentType(contentType);
        }
        if (!objectHeaders.isEmpty()) {
            putObjectRequest.headers(objectHeaders);
        }

        if (getConfiguration().getServerSideEncryptionCustomerKey() != null) {
            putObjectRequest.sse(getConfiguration().getServerSideEncryptionCustomerKey());
        } else if (getConfiguration().getServerSideEncryption() != null) {
            putObjectRequest.sse(getConfiguration().getServerSideEncryption());
        }

        if (!extraHeaders.isEmpty()) {
            putObjectRequest.extraHeaders(extraHeaders);
        }

        LOG.trace("Put object from exchange...");

        ObjectWriteResponse putObjectResult = getEndpoint().getMinioClient().putObject(putObjectRequest.build());

        LOG.trace("Received result...");

        Message message = getMessageForResponse(exchange);
        message.setHeader(MinioConstants.E_TAG, putObjectResult.etag());
        if (isNotEmpty(putObjectResult.versionId())) {
            message.setHeader(MinioConstants.VERSION_ID, putObjectResult.versionId());
        }
    }

    private Map<String, String> determineExtraHeaders(Exchange exchange) {
        Map<String, String> extraHeaders = new HashMap<>();
        String storageClass = determineStorageClass(exchange);
        if (isNotEmpty(storageClass)) {
            extraHeaders.put("X-Amz-Storage-Class", storageClass);
        }

        String cannedAcl = exchange.getIn().getHeader(MinioConstants.CANNED_ACL, String.class);
        if (isNotEmpty(cannedAcl)) {
            extraHeaders.put("x-amz-acl", cannedAcl);
        }

        return extraHeaders;
    }

    private void copyObject(MinioClient minioClient, Exchange exchange) throws Exception {

        if (getConfiguration().isPojoRequest()) {
            CopyObjectArgs.Builder payload = exchange.getIn().getMandatoryBody(CopyObjectArgs.Builder.class);
            if (isNotEmpty(payload)) {
                ObjectWriteResponse result = minioClient.copyObject(payload.build());
                Message message = getMessageForResponse(exchange);
                message.setBody(result);
            }
        } else {

            final String bucketName = determineBucketName(exchange);
            final String sourceKey = determineObjectName(exchange);
            final String destinationKey = exchange.getIn().getHeader(MinioConstants.DESTINATION_OBJECT_NAME, String.class);
            final String destinationBucketName
                    = exchange.getIn().getHeader(MinioConstants.DESTINATION_BUCKET_NAME, String.class);

            if (isEmpty(destinationBucketName)) {
                throw new IllegalArgumentException("Bucket Name Destination must be specified for copyObject Operation");
            }
            if (isEmpty(destinationKey)) {
                throw new IllegalArgumentException("Destination Key must be specified for copyObject Operation");
            }

            SourceObject.Builder copySourceBuilder = SourceObject.builder()
                    .bucket(bucketName)
                    .object(sourceKey);

            if (getConfiguration().getServerSideEncryptionCustomerKey() != null) {
                copySourceBuilder.ssec(getConfiguration().getServerSideEncryptionCustomerKey());
            }

            CopyObjectArgs.Builder copyObjectRequest = CopyObjectArgs.builder()
                    .bucket(destinationBucketName)
                    .object(destinationKey)
                    .source(copySourceBuilder.build());

            if (getConfiguration().getServerSideEncryptionCustomerKey() != null) {
                copyObjectRequest.sse(getConfiguration().getServerSideEncryptionCustomerKey());
            } else if (getConfiguration().getServerSideEncryption() != null) {
                copyObjectRequest.sse(getConfiguration().getServerSideEncryption());
            }

            ObjectWriteResponse copyObjectResult = minioClient.copyObject(copyObjectRequest.build());

            Message message = getMessageForResponse(exchange);
            if (isNotEmpty(copyObjectResult.versionId())) {
                message.setHeader(MinioConstants.VERSION_ID, copyObjectResult.versionId());
            }
        }
    }

    private void deleteObject(MinioClient minioClient, Exchange exchange) throws Exception {
        if (getConfiguration().isPojoRequest()) {
            RemoveObjectArgs.Builder payload = exchange.getIn().getMandatoryBody(RemoveObjectArgs.Builder.class);
            if (isNotEmpty(payload)) {
                minioClient.removeObject(payload.build());
                Message message = getMessageForResponse(exchange);
                message.setBody(true);
            }
        } else {
            final String bucketName = determineBucketName(exchange);
            final String sourceKey = determineObjectName(exchange);
            minioClient.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucketName)
                    .object(sourceKey).build());

            Message message = getMessageForResponse(exchange);
            message.setBody(true);
        }
    }

    private void deleteObjects(MinioClient minioClient, Exchange exchange) throws Exception {
        if (getConfiguration().isPojoRequest()) {
            RemoveObjectsArgs.Builder payload = exchange.getIn().getMandatoryBody(RemoveObjectsArgs.Builder.class);
            if (isNotEmpty(payload)) {
                // the client sends the delete requests (1000 objects each) while the results are read, and reports
                // each object that could not be deleted as a result, after which it sends no further requests; a
                // failed request is thrown by Result.get()
                RemoveObjectsArgs args = payload.build();
                List<String> errors = new ArrayList<>();
                for (Result<DeleteResult.Error> result : minioClient.removeObjects(args)) {
                    DeleteResult.Error error = result.get();
                    errors.add(error.objectName() + " (" + error.code() + ": " + error.message() + ")");
                }
                if (!errors.isEmpty()) {
                    throw new CamelExchangeException(
                            "Failed to delete " + errors.size() + " object(s) from bucket " + args.bucket()
                                                     + ": " + String.join(", ", errors),
                            exchange);
                }
                Message message = getMessageForResponse(exchange);
                message.setBody(true);
            }
        } else {
            throw new IllegalArgumentException("Cannot delete multiple objects without a POJO request");
        }
    }

    private void listBuckets(MinioClient minioClient, Exchange exchange) throws Exception {
        List<ListAllMyBucketsResult.Bucket> bucketsList = minioClient.listBuckets();
        Message message = getMessageForResponse(exchange);
        //returns iterator of bucketList
        message.setBody(bucketsList.iterator());
    }

    private void deleteBucket(MinioClient minioClient, Exchange exchange) throws Exception {
        final String bucketName = determineBucketName(exchange);

        if (getConfiguration().isPojoRequest()) {
            RemoveBucketArgs.Builder payload = exchange.getIn().getMandatoryBody(RemoveBucketArgs.Builder.class);
            if (isNotEmpty(payload)) {
                minioClient.removeBucket(payload.build());
                Message message = getMessageForResponse(exchange);
                message.setBody("ok");
            }
        } else {

            minioClient.removeBucket(RemoveBucketArgs.builder().bucket(bucketName).build());
            Message message = getMessageForResponse(exchange);
            message.setBody("ok");
        }
    }

    private void getObject(MinioClient minioClient, Exchange exchange) throws Exception {

        if (getConfiguration().isPojoRequest()) {
            GetObjectArgs.Builder payload = exchange.getIn().getMandatoryBody(GetObjectArgs.Builder.class);
            if (isNotEmpty(payload)) {
                InputStream respond = minioClient.getObject(payload.build());
                Message message = getMessageForResponse(exchange);
                message.setBody(respond);
            }
        } else {
            final String bucketName = determineBucketName(exchange);
            final String sourceKey = determineObjectName(exchange);

            GetObjectArgs.Builder getObjectRequest = GetObjectArgs.builder()
                    .bucket(bucketName)
                    .object(sourceKey);

            if (getConfiguration().getServerSideEncryptionCustomerKey() != null) {
                getObjectRequest.ssec(getConfiguration().getServerSideEncryptionCustomerKey());
            }

            InputStream respond = minioClient.getObject(getObjectRequest.build());

            Message message = getMessageForResponse(exchange);
            message.setBody(respond);
        }
    }

    private void getObjectRange(MinioClient minioClient, Exchange exchange) throws Exception {

        if (getConfiguration().isPojoRequest()) {
            GetObjectArgs.Builder payload = exchange.getIn().getMandatoryBody(GetObjectArgs.Builder.class);
            if (isNotEmpty(payload)) {
                InputStream respond = minioClient.getObject(payload.build());
                Message message = getMessageForResponse(exchange);
                message.setBody(respond);
            }
        } else {
            final String bucketName = determineBucketName(exchange);
            final String sourceKey = determineObjectName(exchange);
            final String offset = exchange.getIn().getHeader(MinioConstants.OFFSET, String.class);
            final String length = exchange.getIn().getHeader(MinioConstants.LENGTH, String.class);

            if (isEmpty(offset) || isEmpty(length)) {
                throw new IllegalArgumentException(
                        "A Offset and length header must be configured to perform a partial get operation.");
            }

            GetObjectArgs.Builder getObjectRequest = GetObjectArgs.builder()
                    .bucket(bucketName)
                    .object(sourceKey)
                    .offset(Long.parseLong(offset))
                    .length(Long.parseLong(length));

            if (getConfiguration().getServerSideEncryptionCustomerKey() != null) {
                getObjectRequest.ssec(getConfiguration().getServerSideEncryptionCustomerKey());
            }

            InputStream respond = minioClient.getObject(getObjectRequest.build());

            Message message = getMessageForResponse(exchange);
            message.setBody(respond);
        }
    }

    private void listObjects(MinioClient minioClient, Exchange exchange) throws InvalidPayloadException {

        if (getConfiguration().isPojoRequest()) {
            ListObjectsArgs.Builder payload = exchange.getIn().getMandatoryBody(ListObjectsArgs.Builder.class);
            if (isNotEmpty(payload)) {
                Iterable<Result<Item>> objectList = minioClient.listObjects(payload.build());
                Message message = getMessageForResponse(exchange);
                message.setBody(objectList);
            }
        } else {
            final String bucketName = determineBucketName(exchange);

            Iterable<Result<Item>> objectList = minioClient.listObjects(ListObjectsArgs.builder()
                    .bucket(bucketName)
                    .build());

            Message message = getMessageForResponse(exchange);
            message.setBody(objectList);
        }
    }

    private void createPresignedUrl(MinioClient minioClient, Exchange exchange, Http.Method method) throws Exception {
        int expiry = 60 * 60;
        Integer expirationInSeconds = exchange.getIn().getHeader(MinioConstants.PRESIGNED_URL_EXPIRATION_TIME, Integer.class);
        Message message = getMessageForResponse(exchange);
        if (expirationInSeconds != null) {
            expiry = expirationInSeconds;
        }
        if (getConfiguration().isPojoRequest()) {
            GetPresignedObjectUrlArgs.Builder payload
                    = exchange.getIn().getMandatoryBody(GetPresignedObjectUrlArgs.Builder.class);
            if (isNotEmpty(payload)) {
                // the method follows the operation (GET for createDownloadLink, PUT for createUploadLink). The expiry
                // set in the builder is kept: the header (or one hour) only applies when the builder does not set one
                // (the builder starts with the maximum, 7 days, so setting that value in the builder is the same as not
                // setting it)
                GetPresignedObjectUrlArgs args = payload.method(method).build();
                if (args.expiry() == GetPresignedObjectUrlArgs.DEFAULT_EXPIRY_TIME) {
                    args = payload.expiry(expiry).build();
                }
                String response = minioClient.getPresignedObjectUrl(args);
                message.setBody(response);
            }
        } else {
            final String bucketName = determineBucketName(exchange);
            final String objectName = determineObjectName(exchange);
            GetPresignedObjectUrlArgs args = GetPresignedObjectUrlArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .expiry(expiry)
                    .method(method)
                    .build();
            String response = minioClient.getPresignedObjectUrl(args);
            message.setBody(response);
        }
    }

    private MinioOperations determineOperation(Exchange exchange) {
        MinioOperations operation = exchange.getIn().getHeader(MinioConstants.MINIO_OPERATION, MinioOperations.class);
        if (isEmpty(operation)) {
            operation = getConfiguration().getOperation();
        }
        return operation;
    }

    /**
     * The HTTP headers of the object that the producer uploads (the content type is passed on its own).
     */
    private Map<String, String> determineObjectHeaders(final Exchange exchange) {
        Map<String, String> objectHeaders = new HashMap<>();

        String cacheControl = exchange.getIn().getHeader(MinioConstants.CACHE_CONTROL, String.class);
        if (isNotEmpty(cacheControl)) {
            objectHeaders.put("Cache-Control", cacheControl);
        }

        String contentDisposition = exchange.getIn().getHeader(MinioConstants.CONTENT_DISPOSITION, String.class);
        if (isNotEmpty(contentDisposition)) {
            objectHeaders.put("Content-Disposition", contentDisposition);
        }

        String contentEncoding = exchange.getIn().getHeader(MinioConstants.CONTENT_ENCODING, String.class);
        if (isNotEmpty(contentEncoding)) {
            objectHeaders.put("Content-Encoding", contentEncoding);
        }

        return objectHeaders;
    }

    /**
     * The user metadata (x-amz-meta-*) of the object that the producer uploads.
     */
    private Map<String, String> determineMetadata(final Exchange exchange) {
        Map<String, String> objectMetadata = new HashMap<>();

        // the Content-MD5 of the whole object cannot be sent as the HTTP header of the request: the client uploads an
        // object larger than 5 MiB in parts, and the header would be sent with the request that starts the upload
        String contentMD5 = exchange.getIn().getHeader(MinioConstants.CONTENT_MD5, String.class);
        if (isNotEmpty(contentMD5)) {
            objectMetadata.put("Content-Md5", contentMD5);
        }

        return objectMetadata;
    }

    /**
     * Reads the bucket name from the header of the given exchange. If not provided, it's read from the endpoint
     * configuration.
     *
     * @param  exchange                 The exchange to read the header from.
     * @return                          The bucket name.
     * @throws IllegalArgumentException if the header could not be determined.
     */
    private String determineBucketName(final Exchange exchange) {
        String bucketName = exchange.getIn().getHeader(MinioConstants.OVERRIDE_BUCKET_NAME, String.class);

        if (isEmpty(bucketName)) {
            if (isNotEmpty(getConfiguration().getBucketName())) {
                bucketName = getConfiguration().getBucketName();
                LOG.trace("Minio Bucket name header is missing, using default one {}", bucketName);
            } else {
                throw new IllegalArgumentException("Minio Bucket name header is missing or not configured.");
            }
        }
        return bucketName;
    }

    private String determineObjectName(final Exchange exchange) {
        String objectName = exchange.getIn().getHeader(MinioConstants.OBJECT_NAME, String.class);
        if (isEmpty(objectName)) {
            objectName = getConfiguration().getKeyName();
        }
        if (isEmpty(objectName)) {
            throw new IllegalArgumentException("Minio Key header is missing.");
        }
        return objectName;
    }

    private String determineStorageClass(final Exchange exchange) {
        String storageClass = exchange.getIn().getHeader(MinioConstants.STORAGE_CLASS, String.class);
        if (isEmpty(storageClass)) {
            storageClass = getConfiguration().getStorageClass();
        }

        return storageClass;
    }

    protected MinioConfiguration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public MinioEndpoint getEndpoint() {
        return (MinioEndpoint) super.getEndpoint();
    }
}
