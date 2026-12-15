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

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.BucketSummary;
import com.aliyun.sdk.service.oss2.models.CopyObjectRequest;
import com.aliyun.sdk.service.oss2.models.CopyObjectResult;
import com.aliyun.sdk.service.oss2.models.DeleteObjectRequest;
import com.aliyun.sdk.service.oss2.models.DeleteObjectResult;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.HeadObjectRequest;
import com.aliyun.sdk.service.oss2.models.HeadObjectResult;
import com.aliyun.sdk.service.oss2.models.ListBucketsRequest;
import com.aliyun.sdk.service.oss2.models.ListBucketsResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import com.aliyun.sdk.service.oss2.models.PutObjectRequest;
import com.aliyun.sdk.service.oss2.models.PutObjectResult;
import com.aliyun.sdk.service.oss2.transport.BinaryData;
import org.apache.camel.Exchange;
import org.apache.camel.TypeConverter;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.alibaba.common.OpenApiClientSupport;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.alibaba.oss.constants.OSSOperations;
import org.apache.camel.component.alibaba.oss.constants.OSSProperties;
import org.apache.camel.component.alibaba.oss.models.ClientConfigurations;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OSSProducer extends DefaultProducer {
    private static final Logger LOG = LoggerFactory.getLogger(OSSProducer.class);
    // the ListBuckets API reference and the Javadoc of ListBucketsRequest.maxKeys give 1 to 1000
    private static final long MAX_KEYS_PER_LIST_BUCKETS = 1000L;
    // the ListObjectsV2 API reference gives 1 to 1000, and the Javadoc of ListObjectsV2Request.maxKeys gives 1 to 999,
    // so 999 is the largest value that both allow
    private static final long MAX_KEYS_PER_LIST_OBJECTS = 999L;

    private final OSSEndpoint endpoint;
    // whether the endpoint counts this producer, so that doStop releases the client only after doStart retained it
    private volatile boolean clientRetained;

    public OSSProducer(OSSEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        endpoint.retainClient();
        clientRetained = true;
    }

    @Override
    protected void doStop() throws Exception {
        try {
            if (clientRetained) {
                clientRetained = false;
                endpoint.releaseClient();
            }
        } finally {
            super.doStop();
        }
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        ClientConfigurations clientConfigurations = OSSUtils.createClientConfigurations(endpoint, exchange);

        OSSClient ossClient = endpoint.initClient();

        switch (clientConfigurations.operation()) {
            case OSSOperations.LIST_BUCKETS:
                listBuckets(ossClient, exchange);
                break;
            case OSSOperations.LIST_OBJECTS:
                listObjects(ossClient, exchange, clientConfigurations);
                break;
            case OSSOperations.PUT_OBJECT:
                putObject(ossClient, exchange, clientConfigurations);
                break;
            case OSSOperations.GET_OBJECT:
                getObject(ossClient, exchange, clientConfigurations);
                break;
            case OSSOperations.DELETE_OBJECT:
                deleteObject(ossClient, exchange, clientConfigurations);
                break;
            case OSSOperations.COPY_OBJECT:
                copyObject(ossClient, exchange, clientConfigurations);
                break;
            case OSSOperations.HEAD_OBJECT:
                headObject(ossClient, exchange, clientConfigurations);
                break;
            default:
                throw new UnsupportedOperationException(
                        String.format("%s is not a supported operation", clientConfigurations.operation()));
        }
    }

    private void putObject(OSSClient ossClient, Exchange exchange, ClientConfigurations clientConfigurations) throws Exception {
        Object body = exchange.getMessage().getBody();

        if (ObjectHelper.isEmpty(clientConfigurations.bucketName())) {
            throw new IllegalArgumentException("Bucket name is mandatory to put objects into bucket");
        }

        // a GenericFile of the file component names its file in the CamelFileName header
        boolean genericFile = body instanceof WrappedFile;
        if (body instanceof WrappedFile<?> wf) {
            body = wf.getFile();
        }

        if (ObjectHelper.isEmpty(clientConfigurations.objectName()) && !(body instanceof File)) {
            throw new IllegalArgumentException("Object name is mandatory when body is not a file");
        }

        PutObjectRequest.Builder requestBuilder = PutObjectRequest.newBuilder()
                .bucket(clientConfigurations.bucketName());
        setObjectMetadata(requestBuilder, exchange);

        if (body instanceof File file) {
            String objectName = clientConfigurations.objectName();
            if (ObjectHelper.isEmpty(objectName) && genericFile) {
                objectName = objectNameOf(exchange.getMessage().getHeader(OSSHeaders.FILE_NAME), file.getName(),
                        File.separatorChar);
            }
            if (ObjectHelper.isEmpty(objectName)) {
                objectName = file.getName();
            }
            requestBuilder.key(objectName);
            PutObjectResult result = ossClient.putObjectFromFile(requestBuilder.build(), file);
            exchange.getMessage()
                    .setBody(toPutObjectMap(result, clientConfigurations.bucketName(), objectName));
        } else {
            InputStream is = null;
            boolean closeStream = false;
            try {
                BinaryData data;
                if (body instanceof String stringBody) {
                    data = BinaryData.fromString(stringBody);
                } else if (body instanceof InputStream inputStream) {
                    data = BinaryData.fromStream(inputStream);
                } else if (body instanceof byte[] bytes) {
                    data = BinaryData.fromBytes(bytes);
                } else {
                    is = exchange.getMessage().getMandatoryBody(InputStream.class);
                    // the stream that is the body of a file belongs to the consumer of the file, which closes it
                    closeStream = !(exchange.getMessage().getBody() instanceof WrappedFile<?> wf && wf.getBody() == is);
                    data = BinaryData.fromStream(is);
                }
                PutObjectResult result = ossClient.putObject(requestBuilder.key(clientConfigurations.objectName())
                        .body(data)
                        .build());
                exchange.getMessage().setBody(toPutObjectMap(result, clientConfigurations.bucketName(),
                        clientConfigurations.objectName()));
            } finally {
                if (closeStream) {
                    IOHelper.close(is);
                }
            }
        }
    }

    /**
     * Sets on the request what the headers of the message say about the object: the content type, the content encoding,
     * the content disposition, the cache control and the user metadata. A header that is not set, or that is empty,
     * sets nothing.
     */
    private static void setObjectMetadata(PutObjectRequest.Builder requestBuilder, Exchange exchange) {
        String contentType = exchange.getMessage().getHeader(OSSHeaders.CONTENT_TYPE, String.class);
        if (ObjectHelper.isNotEmpty(contentType)) {
            requestBuilder.contentType(contentType);
        }
        String contentEncoding = exchange.getMessage().getHeader(OSSHeaders.CONTENT_ENCODING, String.class);
        if (ObjectHelper.isNotEmpty(contentEncoding)) {
            requestBuilder.contentEncoding(contentEncoding);
        }
        String contentDisposition = exchange.getMessage().getHeader(OSSHeaders.CONTENT_DISPOSITION, String.class);
        if (ObjectHelper.isNotEmpty(contentDisposition)) {
            requestBuilder.contentDisposition(contentDisposition);
        }
        String cacheControl = exchange.getMessage().getHeader(OSSHeaders.CACHE_CONTROL, String.class);
        if (ObjectHelper.isNotEmpty(cacheControl)) {
            requestBuilder.cacheControl(cacheControl);
        }
        Map<String, String> metadata = userMetadataOf(exchange);
        if (!metadata.isEmpty()) {
            requestBuilder.metadata(metadata);
        }
    }

    /**
     * Returns the user metadata of the CamelAlibabaOssMetadata header, with each name and each value as a text. Returns
     * an empty Map when the header is not set or empty. Fails when the header has another value that is no Map, or an
     * entry without a name or without a value.
     */
    private static Map<String, String> userMetadataOf(Exchange exchange) {
        Object header = exchange.getMessage().getHeader(OSSHeaders.METADATA);
        if (ObjectHelper.isEmpty(header)) {
            return Map.of();
        }
        if (!(header instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(
                    "The " + OSSHeaders.METADATA + " header must be a Map, but it is a "
                                               + header.getClass().getTypeName());
        }
        TypeConverter typeConverter = exchange.getContext().getTypeConverter();
        Map<String, String> metadata = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String name = typeConverter.convertTo(String.class, exchange, entry.getKey());
            if (ObjectHelper.isEmpty(name)) {
                throw new IllegalArgumentException("The " + OSSHeaders.METADATA + " header has an entry without a name");
            }
            String value = typeConverter.convertTo(String.class, exchange, entry.getValue());
            if (value == null) {
                throw new IllegalArgumentException(
                        "The " + OSSHeaders.METADATA + " header has no value for the name " + name);
            }
            metadata.put(name, value);
        }
        return metadata;
    }

    /**
     * Returns the object name of a file from the CamelFileName header of its GenericFile. Returns null when the header
     * does not name that file. To name the file, the header must be a text with a relative path. The last part of the
     * path must be the name of the file. No part may be empty, "." or "..". The object name is that path, with a
     * forward slash in place of each separator of the file system. On Linux and macOS, the file component can turn a
     * backslash of a name into a separator in this header. Such a header does not name its file.
     */
    static String objectNameOf(Object fileName, String name, char separator) {
        if (!(fileName instanceof String text) || text.isBlank() || new File(text).isAbsolute()) {
            return null;
        }
        String path = text.replace(separator, '/');
        String[] parts = path.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                return null;
            }
        }
        return name.equals(parts[parts.length - 1]) ? path : null;
    }

    private Map<String, Object> toPutObjectMap(PutObjectResult result, String bucketName, String objectName) {
        Map<String, Object> map = new HashMap<>();
        map.put("bucketName", bucketName);
        map.put("objectKey", objectName);
        map.put("eTag", result.eTag());
        map.put("contentMd5", result.contentMd5());
        map.put("versionId", result.versionId());
        map.put("statusCode", result.statusCode());
        return map;
    }

    private void getObject(OSSClient ossClient, Exchange exchange, ClientConfigurations clientConfigurations) throws Exception {
        if (ObjectHelper.isEmpty(clientConfigurations.bucketName())
                || ObjectHelper.isEmpty(clientConfigurations.objectName())) {
            throw new IllegalArgumentException("Bucket and object names are mandatory to get objects");
        }

        LOG.debug("Downloading OSS object {} from bucket {}", clientConfigurations.objectName(),
                clientConfigurations.bucketName());

        GetObjectResult result = ossClient.getObject(GetObjectRequest.newBuilder()
                .bucket(clientConfigurations.bucketName())
                .key(clientConfigurations.objectName())
                .build());

        if (endpoint.isIncludeBody()) {
            OSSUtils.mapOssObject(exchange, clientConfigurations.bucketName(), clientConfigurations.objectName(), result);
        } else {
            OSSUtils.mapOssObjectAsStream(exchange, clientConfigurations.bucketName(), clientConfigurations.objectName(),
                    result);
        }
    }

    private void listBuckets(OSSClient ossClient, Exchange exchange) {
        ListBucketsRequest request = ListBucketsRequest.newBuilder().maxKeys(MAX_KEYS_PER_LIST_BUCKETS).build();
        List<Map<String, Object>> buckets = new ArrayList<>();
        ListBucketsResult response;
        while (true) {
            response = ossClient.listBuckets(request);
            if (response.buckets() != null) {
                for (BucketSummary bucket : response.buckets()) {
                    Map<String, Object> bucketMap = new HashMap<>();
                    bucketMap.put("name", bucket.name());
                    bucketMap.put("region", bucket.region());
                    bucketMap.put("storageClass", bucket.storageClass());
                    buckets.add(bucketMap);
                }
            }
            if (Boolean.TRUE.equals(response.isTruncated()) && ObjectHelper.isNotEmpty(response.nextMarker())) {
                request = request.toBuilder().marker(response.nextMarker()).build();
            } else {
                break;
            }
        }
        exchange.getMessage().setBody(buckets);
    }

    private void listObjects(OSSClient ossClient, Exchange exchange, ClientConfigurations clientConfigurations) {
        // the header of an earlier listObjects must not stay, also when this one fails
        exchange.getMessage().removeHeader(OSSHeaders.NEXT_CONTINUATION_TOKEN);
        if (ObjectHelper.isEmpty(clientConfigurations.bucketName())) {
            throw new IllegalArgumentException("Bucket name is mandatory to list objects");
        }

        ListObjectsV2Request.Builder requestBuilder = ListObjectsV2Request.newBuilder()
                .bucket(clientConfigurations.bucketName());

        if (ObjectHelper.isNotEmpty(clientConfigurations.prefix())) {
            requestBuilder.prefix(clientConfigurations.prefix());
        }
        String continuationToken = OpenApiClientSupport.resolveString(exchange, OSSProperties.CONTINUATION_TOKEN, null);
        if (ObjectHelper.isNotEmpty(continuationToken)) {
            requestBuilder.continuationToken(continuationToken);
        }

        List<Map<String, Object>> objects = new ArrayList<>();
        ListObjectsV2Result result;
        long maxKeysLimit = clientConfigurations.maxKeys() != null
                ? clientConfigurations.maxKeys().longValue()
                : Long.MAX_VALUE;
        // each request asks for at most 999 objects, and for no more than the producer still has to return
        ListObjectsV2Request request = requestBuilder.maxKeys(Math.min(MAX_KEYS_PER_LIST_OBJECTS, maxKeysLimit)).build();
        String nextContinuationToken;
        while (true) {
            result = ossClient.listObjectsV2(request);
            if (result.contents() != null) {
                for (ObjectSummary summary : result.contents()) {
                    if (objects.size() >= maxKeysLimit) {
                        break;
                    }
                    Map<String, Object> objectMap = new HashMap<>();
                    objectMap.put("bucketName", clientConfigurations.bucketName());
                    objectMap.put("objectKey", summary.key());
                    objectMap.put("size", summary.size());
                    objectMap.put("eTag", summary.eTag());
                    objectMap.put("lastModified", summary.lastModified() != null ? summary.lastModified().toString() : null);
                    objects.add(objectMap);
                }
            }
            nextContinuationToken = Boolean.TRUE.equals(result.isTruncated()) ? result.nextContinuationToken() : null;
            if (objects.size() >= maxKeysLimit) {
                break;
            }
            if (ObjectHelper.isNotEmpty(nextContinuationToken)) {
                request = request.toBuilder()
                        .continuationToken(nextContinuationToken)
                        .maxKeys(Math.min(MAX_KEYS_PER_LIST_OBJECTS, maxKeysLimit - objects.size()))
                        .build();
            } else {
                break;
            }
        }

        exchange.getMessage().setBody(objects);
        if (ObjectHelper.isNotEmpty(nextContinuationToken)) {
            exchange.getMessage().setHeader(OSSHeaders.NEXT_CONTINUATION_TOKEN, nextContinuationToken);
        }
    }

    private void deleteObject(OSSClient ossClient, Exchange exchange, ClientConfigurations clientConfigurations) {
        if (ObjectHelper.isEmpty(clientConfigurations.bucketName())
                || ObjectHelper.isEmpty(clientConfigurations.objectName())) {
            throw new IllegalArgumentException("Bucket and object names are mandatory to delete objects");
        }

        DeleteObjectResult result = ossClient.deleteObject(DeleteObjectRequest.newBuilder()
                .bucket(clientConfigurations.bucketName())
                .key(clientConfigurations.objectName())
                .build());

        Map<String, Object> map = new HashMap<>();
        map.put("statusCode", result.statusCode());
        map.put("requestId", result.requestId());
        map.put("deleteMarker", result.deleteMarker());
        map.put("versionId", result.versionId());
        exchange.getMessage().setBody(map);
    }

    private void copyObject(OSSClient ossClient, Exchange exchange, ClientConfigurations clientConfigurations) {
        if (ObjectHelper.isEmpty(clientConfigurations.sourceBucketName())
                || ObjectHelper.isEmpty(clientConfigurations.sourceObjectName())
                || ObjectHelper.isEmpty(clientConfigurations.bucketName())
                || ObjectHelper.isEmpty(clientConfigurations.objectName())) {
            throw new IllegalArgumentException(
                    "Source bucket, source object, destination bucket and destination object names are mandatory to copy objects");
        }

        CopyObjectResult result = ossClient.copyObject(CopyObjectRequest.newBuilder()
                .sourceBucket(clientConfigurations.sourceBucketName())
                .sourceKey(clientConfigurations.sourceObjectName())
                .bucket(clientConfigurations.bucketName())
                .key(clientConfigurations.objectName())
                .build());

        Map<String, Object> map = new HashMap<>();
        map.put("eTag", result.eTag());
        map.put("lastModified", result.lastModified());
        map.put("statusCode", result.statusCode());
        map.put("requestId", result.requestId());
        exchange.getMessage().setBody(map);
    }

    private void headObject(OSSClient ossClient, Exchange exchange, ClientConfigurations clientConfigurations) {
        if (ObjectHelper.isEmpty(clientConfigurations.bucketName())
                || ObjectHelper.isEmpty(clientConfigurations.objectName())) {
            throw new IllegalArgumentException("Bucket and object names are mandatory to head objects");
        }

        HeadObjectResult result = ossClient.headObject(HeadObjectRequest.newBuilder()
                .bucket(clientConfigurations.bucketName())
                .key(clientConfigurations.objectName())
                .build());

        Map<String, Object> map = new HashMap<>();
        map.put("eTag", result.eTag());
        map.put("contentLength", result.contentLength());
        map.put("contentType", result.contentType());
        map.put("contentEncoding", result.contentEncoding());
        map.put("contentDisposition", result.contentDisposition());
        map.put("cacheControl", result.cacheControl());
        map.put("contentMd5", result.contentMd5());
        map.put("lastModified", result.lastModified());
        map.put("storageClass", result.storageClass());
        map.put("metadata", result.metadata());
        map.put("statusCode", result.statusCode());
        map.put("requestId", result.requestId());
        exchange.getMessage().setBody(map);
    }
}
