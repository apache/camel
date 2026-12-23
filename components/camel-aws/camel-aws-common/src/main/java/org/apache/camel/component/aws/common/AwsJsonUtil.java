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
package org.apache.camel.component.aws.common;

import java.io.File;
import java.io.InputStream;
import java.io.Reader;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.StreamCache;
import org.apache.camel.WrappedFile;
import org.apache.camel.spi.MimeType;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.SdkPojo;

/**
 * Writes AWS SDK v2 model objects, and lists of them, as JSON with Gson for the application-json data type transformers
 * of the AWS components.
 * <p>
 * Any {@link SdkPojo} is written, which covers the SDK model objects such as {@code S3Object} or {@code Message} as
 * well as the service responses and requests. {@code Instant} fields are written as epoch milliseconds,
 * {@link SdkBytes} fields as Base64 strings, null fields are omitted and an empty list is written as an empty JSON
 * array.
 * <p>
 * The transport metadata that the SDK adds to its response objects ({@code sdkHttpResponse} and
 * {@code responseMetadata}) is left out: it is not part of the response payload, and every service response declares
 * its own {@code responseMetadata} field on top of the one of {@code AwsResponse}, which Gson rejects as a duplicate
 * field.
 *
 * @since 4.25
 */
public final class AwsJsonUtil {

    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(Instant.class,
                    (JsonSerializer<Instant>) (instant, type, context) -> new JsonPrimitive(instant.toEpochMilli()))
            .registerTypeAdapter(SdkBytes.class,
                    (JsonSerializer<SdkBytes>) (bytes, type, context) -> new JsonPrimitive(
                            Base64.getEncoder().encodeToString(bytes.asByteArray())))
            .disableHtmlEscaping()
            // the exclusion applies to deserialization too: Gson rejects duplicate field names in both directions
            .setExclusionStrategies(new ExclusionStrategy() {
                @Override
                public boolean shouldSkipField(FieldAttributes field) {
                    return "sdkHttpResponse".equals(field.getName()) || "responseMetadata".equals(field.getName());
                }

                @Override
                public boolean shouldSkipClass(Class<?> clazz) {
                    return false;
                }
            })
            .create();

    private AwsJsonUtil() {
    }

    /**
     * Writes the body as JSON and sets the Content-Type header to application/json when the body is an AWS SDK v2 model
     * object or a list of them. A null, String, byte[], stream, file or any other body is left unchanged.
     *
     * @param message the message whose body to transform
     */
    public static void transform(Message message) {
        Object body = message.getBody();
        if (body == null || body instanceof String || body instanceof byte[] || isStreamOrFile(body)) {
            return;
        }
        if (!isAwsModel(body) && !isAwsModelList(body)) {
            return;
        }
        message.setBody(GSON.toJson(body));
        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    private static boolean isAwsModel(Object body) {
        return body instanceof SdkPojo;
    }

    private static boolean isAwsModelList(Object body) {
        if (!(body instanceof List<?> list)) {
            return false;
        }
        return list.isEmpty() || list.stream().allMatch(SdkPojo.class::isInstance);
    }

    private static boolean isStreamOrFile(Object body) {
        return body instanceof InputStream || body instanceof Reader || body instanceof StreamCache
                || body instanceof File || body instanceof Path || body instanceof WrappedFile;
    }
}
