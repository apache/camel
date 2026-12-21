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
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Date;
import java.util.Objects;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.OSSClientBuilder;
import com.aliyun.sdk.service.oss2.credentials.StaticCredentialsProvider;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.component.alibaba.common.OpenApiClientSupport;
import org.apache.camel.component.alibaba.oss.constants.OSSConstants;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.alibaba.oss.constants.OSSOperations;
import org.apache.camel.component.alibaba.oss.constants.OSSProperties;
import org.apache.camel.component.alibaba.oss.models.ClientConfigurations;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class OSSUtils {

    static final String REGION_MANDATORY
            = "Region is mandatory to create the client, also when the endpoint option is set";

    private static final Logger LOG = LoggerFactory.getLogger(OSSUtils.class);

    // the largest content length that the read takes, as a JVM can refuse an array of a length close to Integer.MAX_VALUE
    private static final long MAX_ARRAY_LENGTH = Integer.MAX_VALUE - 8;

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
        byte[] body = readContent(objectKey, result);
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
        message.setHeader(OSSHeaders.LAST_MODIFIED, toDate(result.lastModified()));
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

    /**
     * The time of the last change of an object, from a text of the service, as a Date. The method reads the form of the
     * HTTP header Last-Modified, as in Tue, 15 Dec 2026 10:00:00 GMT. It also reads the form of the XML, as in
     * 2026-12-15T10:00:00.000Z. Null, an empty or a blank text gives null. A text that the method cannot read gives
     * null too, and so does a time that a Date cannot hold. For such a text, the method logs one line at DEBUG. No text
     * makes the method throw.
     */
    static Date toDate(String lastModified) {
        if (lastModified == null || lastModified.isBlank()) {
            return null;
        }
        try {
            return Date.from(parseLastModified(lastModified));
        } catch (DateTimeParseException | IllegalArgumentException e) {
            LOG.debug("The last-modified value {} is no time that the component can read", lastModified);
            return null;
        }
    }

    /**
     * The time of the last change of an object, from the Instant of a listing, as a Date. Null gives null. So does an
     * Instant that a Date cannot hold, and the method logs one line at DEBUG for it.
     */
    static Date toDate(Instant lastModified) {
        if (lastModified == null) {
            return null;
        }
        try {
            return Date.from(lastModified);
        } catch (IllegalArgumentException e) {
            LOG.debug("The last-modified value {} is no time that the component can read", lastModified);
            return null;
        }
    }

    // the form of the HTTP header Last-Modified, or else the form of the XML
    private static Instant parseLastModified(String lastModified) {
        try {
            return DateTimeFormatter.RFC_1123_DATE_TIME.parse(lastModified, Instant::from);
        } catch (DateTimeParseException e) {
            return Instant.parse(lastModified);
        }
    }

    /**
     * Sets the stream of the content of the object as the body, with the headers of the object. The component does not
     * read the stream into memory. When the exchange is done, it aborts the stream and then closes it. It does the same
     * when this method fails with a RuntimeException or an Error.
     */
    static void mapOssObjectAsStream(Exchange exchange, String bucketName, String objectKey, GetObjectResult result) {
        InputStream stream = result.body();
        try {
            mapOssObject(exchange, bucketName, objectKey, result, stream);
            exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
                @Override
                public void onDone(Exchange exchange) {
                    abortAndClose(objectKey, result, stream);
                }
            });
        } catch (RuntimeException | Error e) {
            abortAndClose(objectKey, result, stream);
            throw e;
        }
    }

    /**
     * Reads the content of the object into a byte array, and closes its stream. The array has the content length of the
     * object, so that the read needs no second copy. The read goes on to the end of the stream, also when the stream is
     * shorter or longer than the content length. After a failure, also an Error such as an OutOfMemoryError, it aborts
     * the stream before the close, so that the close does not download the rest of the object. Then it throws that
     * failure.
     */
    static byte[] readContent(String objectKey, GetObjectResult result) throws IOException {
        InputStream stream = result.body();
        if (stream == null) {
            return new byte[0];
        }
        byte[] content;
        try {
            content = readFully(objectKey, stream, result.contentLength());
        } catch (Exception | Error e) {
            try {
                result.abort();
            } catch (RuntimeException | Error abortFailure) {
                addSuppressed(e, abortFailure);
            }
            try {
                stream.close();
            } catch (IOException | RuntimeException | Error closeFailure) {
                addSuppressed(e, closeFailure);
            }
            throw e;
        }
        // the read reached the end of the stream, so the close needs no abort
        stream.close();
        return content;
    }

    private static byte[] readFully(String objectKey, InputStream stream, Long contentLength) throws IOException {
        if (contentLength == null || contentLength < 0) {
            return stream.readAllBytes();
        }
        if (contentLength > MAX_ARRAY_LENGTH) {
            throw new IllegalArgumentException(
                    "The object " + objectKey + " has " + contentLength + " bytes, which is too much for a byte array."
                                               + " Set includeBody=false to get its content as a stream");
        }
        byte[] content = new byte[contentLength.intValue()];
        int length = stream.readNBytes(content, 0, content.length);
        if (length < content.length) {
            // the stream is shorter than the content length
            return Arrays.copyOf(content, length);
        }
        int next = stream.read();
        if (next == -1) {
            return content;
        }
        // the stream is longer than the content length
        byte[] rest = stream.readAllBytes();
        byte[] all = Arrays.copyOf(content, Math.addExact(content.length + 1, rest.length));
        all[content.length] = (byte) next;
        System.arraycopy(rest, 0, all, content.length + 1, rest.length);
        return all;
    }

    private static void addSuppressed(Throwable failure, Throwable other) {
        // addSuppressed fails with an IllegalArgumentException for the failure itself, which would hide the failure
        if (other != failure) {
            failure.addSuppressed(other);
        }
    }

    /**
     * Aborts the stream of an object, and then closes it, also when the abort fails. The SDK drops the connection of a
     * stream that the component aborts before the end of the stream. So the SDK does not read the rest of the object.
     * With the default HTTP client of the SDK, this needs alibabacloud-oss-v2 0.6.2 or later. An older version reads
     * the rest of the object on the abort. abort() does nothing to the stream of a small object, which the SDK reads
     * into memory.
     */
    static void abortAndClose(String key, GetObjectResult result, InputStream stream) {
        try {
            result.abort();
        } catch (RuntimeException e) {
            LOG.debug("Cannot abort the stream of object {}. Reason: {}", key, e.getMessage(), e);
        } finally {
            IOHelper.close(stream);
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
