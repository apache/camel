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

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.OSSClientBuilder;
import com.aliyun.sdk.service.oss2.credentials.StaticCredentialsProvider;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.utils.IOUtils;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.component.alibaba.common.OpenApiClientSupport;
import org.apache.camel.component.alibaba.oss.constants.OSSConstants;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.alibaba.oss.constants.OSSOperations;
import org.apache.camel.component.alibaba.oss.constants.OSSProperties;
import org.apache.camel.component.alibaba.oss.models.ClientConfigurations;
import org.apache.camel.util.ObjectHelper;

public final class OSSUtils {

    static final String REGION_MANDATORY
            = "Region is mandatory to create the client, also when the endpoint option is set";

    private OSSUtils() {
    }

    public static ClientConfigurations createClientConfigurations(OSSEndpoint endpoint, Exchange exchange) {
        String operation = OpenApiClientSupport.resolveString(exchange, OSSProperties.OPERATION, endpoint.getOperation());
        if (ObjectHelper.isEmpty(operation)) {
            throw new IllegalArgumentException("Operation name not found");
        }

        String bucketName = OpenApiClientSupport.resolveString(exchange, OSSProperties.BUCKET_NAME, endpoint.getBucketName());
        String objectName = OpenApiClientSupport.resolveString(exchange, OSSProperties.OBJECT_NAME, endpoint.getObjectName());
        String sourceBucketName = OpenApiClientSupport.resolveString(exchange, OSSProperties.SOURCE_BUCKET_NAME, null);
        String sourceObjectName = OpenApiClientSupport.resolveString(exchange, OSSProperties.SOURCE_OBJECT_NAME, null);
        String prefix = OpenApiClientSupport.resolveString(exchange, OSSProperties.PREFIX, endpoint.getPrefix());
        // only listObjects uses maxKeys, so another operation does not fail on its value
        Integer maxKeys = OSSOperations.LIST_OBJECTS.equals(operation)
                ? resolveNumber(exchange, OSSProperties.MAX_KEYS, endpoint.getMaxKeys()) : null;

        return new ClientConfigurations(
                operation,
                bucketName,
                objectName,
                sourceBucketName,
                sourceObjectName,
                prefix,
                maxKeys);
    }

    /**
     * The number of the header, of the exchange property of the same name, or of the option, in that order. An empty or
     * blank text counts as not set. A value that does not convert fails with a message that names the header or the
     * exchange property. KMSUtils does the same for the numberOfBytes header.
     */
    private static Integer resolveNumber(Exchange exchange, String name, Integer endpointValue) {
        Integer value = toNumber(exchange, exchange.getIn().getHeader(name), name, "header");
        if (value == null) {
            value = toNumber(exchange, exchange.getProperty(name), name, "exchange property");
        }
        return value != null ? value : endpointValue;
    }

    private static Integer toNumber(Exchange exchange, Object value, String name, String where) {
        if (ObjectHelper.isEmpty(value)) {
            return null;
        }
        Integer number = exchange.getContext().getTypeConverter().tryConvertTo(Integer.class, exchange, value);
        if (number == null) {
            throw new IllegalArgumentException(
                    "The " + name + " " + where + " must be a number of type Integer, but it is " + value);
        }
        return number;
    }

    /**
     * Reads the content of the object into a byte array, and sets it as the body, with the headers of the object.
     */
    public static void mapOssObject(Exchange exchange, String bucketName, String objectKey, GetObjectResult result)
            throws IOException {
        byte[] body;
        try (InputStream stream = result.body()) {
            body = IOUtils.toByteArray(stream);
        }
        mapOssObject(exchange, bucketName, objectKey, result, body);
    }

    /**
     * Sets the given content of the object as the body, with the headers of the object.
     */
    public static void mapOssObject(
            Exchange exchange, String bucketName, String objectKey, GetObjectResult result,
            byte[] body) {
        doMapOssObject(exchange, bucketName, objectKey, result, body);
    }

    /**
     * Sets the stream of the content of the object as the body, with the headers of the object. The caller must close
     * the stream.
     */
    public static void mapOssObject(
            Exchange exchange, String bucketName, String objectKey, GetObjectResult result,
            InputStream body) {
        doMapOssObject(exchange, bucketName, objectKey, result, body);
    }

    private static void doMapOssObject(
            Exchange exchange, String bucketName, String objectKey, GetObjectResult result,
            Object body) {
        Message message = exchange.getIn();
        message.setBody(body);

        message.setHeader(OSSHeaders.OBJECT_BUCKET, bucketName);
        message.setHeader(OSSHeaders.OBJECT_KEY, objectKey);
        message.setHeader(OSSHeaders.LAST_MODIFIED, result.lastModified());
        message.setHeader(OSSHeaders.CONTENT_LENGTH, result.contentLength());
        // putObject reads these five headers. None of them is null: for a value that the object does not have, the
        // header is an empty text, and the Map is empty. So a merge that puts an old header back for a null one, as
        // the default merge of pollEnrich does, cannot bring back the value of an object that the route read
        // before. GetObjectResult has no method for the cache control.
        message.setHeader(OSSHeaders.CONTENT_TYPE, Objects.toString(result.contentType(), ""));
        message.setHeader(OSSHeaders.CONTENT_ENCODING, Objects.toString(result.contentEncoding(), ""));
        message.setHeader(OSSHeaders.CONTENT_DISPOSITION, Objects.toString(result.contentDisposition(), ""));
        message.setHeader(OSSHeaders.CACHE_CONTROL, Objects.toString(result.headers().get("Cache-Control"), ""));
        message.setHeader(OSSHeaders.METADATA, result.metadata());
        message.setHeader(OSSHeaders.ETAG, result.eTag());
        message.setHeader(OSSHeaders.CONTENT_MD5, result.contentMd5());
        message.setHeader(OSSHeaders.FILE_NAME, objectKey);

        if (objectKey != null && objectKey.endsWith("/")) {
            message.setHeader(OSSHeaders.OBJECT_TYPE, OSSConstants.FOLDER);
        } else {
            message.setHeader(OSSHeaders.OBJECT_TYPE, OSSConstants.FILE);
        }
    }

    public static OSSClient createClient(OSSEndpoint endpoint) {
        String accessKey = OpenApiClientSupport.resolveAccessKey(endpoint.getAccessKey(), endpoint.getServiceKeys());
        String secretKey = OpenApiClientSupport.resolveSecretKey(endpoint.getSecretKey(), endpoint.getServiceKeys());
        String region = endpoint.getRegion();
        String endpointUrl = endpoint.getEndpoint();

        if (ObjectHelper.isEmpty(region)) {
            throw new IllegalArgumentException(REGION_MANDATORY);
        }

        OSSClientBuilder clientBuilder = OSSClient.newBuilder()
                .credentialsProvider(new StaticCredentialsProvider(accessKey, secretKey));

        clientBuilder.region(region);
        if (ObjectHelper.isNotEmpty(endpointUrl)) {
            clientBuilder.endpoint(endpointUrl);
        }

        return clientBuilder.build();
    }
}
