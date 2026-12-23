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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.spi.MimeType;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.SdkField;
import software.amazon.awssdk.core.SdkPojo;
import software.amazon.awssdk.core.util.SdkAutoConstructList;
import software.amazon.awssdk.core.util.SdkAutoConstructMap;

/**
 * Writes AWS SDK v2 model objects, and lists of them, as JSON for the application-json data type transformers of the
 * AWS components.
 * <p>
 * Any {@link SdkPojo} is written, which covers the SDK model objects such as {@code S3Object} or {@code Message} as
 * well as the service responses and requests. The fields are the ones the SDK describes with
 * {@link SdkPojo#sdkFields()}, keyed by their AWS member name ({@code Contents}, {@code IsTruncated}, ...), the names
 * of the AWS API and CLI output. Fields without a value are omitted, including the lists and maps that the SDK leaves
 * unset ({@link SdkAutoConstructList} and {@link SdkAutoConstructMap}); a list or map that is set to an empty value is
 * written as {@code []} or {@code {}}. {@link Instant} fields are written as epoch milliseconds, {@link SdkBytes}
 * fields as Base64 strings, and enum fields as their name.
 * <p>
 * The transport metadata that the SDK adds to its response objects ({@code sdkHttpResponse} and
 * {@code responseMetadata}) is not a modeled field, so it is not written.
 *
 * @since 4.25
 */
public final class AwsJsonUtil {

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
        if (body instanceof SdkPojo pojo) {
            message.setBody(toJson(pojo).toJson());
        } else if (body instanceof Iterable<?> iterable) {
            // copy once: the Iterable may only be iterated a single time
            List<Object> elements = new ArrayList<>();
            iterable.forEach(elements::add);
            if (!elements.stream().allMatch(SdkPojo.class::isInstance)) {
                return;
            }
            JsonArray array = new JsonArray();
            for (Object element : elements) {
                array.add(toJson((SdkPojo) element));
            }
            message.setBody(array.toJson());
        } else {
            return;
        }
        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    private static JsonObject toJson(SdkPojo pojo) {
        JsonObject json = new JsonObject();
        for (SdkField<?> field : pojo.sdkFields()) {
            Object value = field.getValueOrDefault(pojo);
            if (value == null || value instanceof SdkAutoConstructList || value instanceof SdkAutoConstructMap) {
                continue;
            }
            json.put(field.memberName(), toJsonValue(value));
        }
        return json;
    }

    private static Object toJsonValue(Object value) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (value instanceof SdkPojo pojo) {
            return toJson(pojo);
        }
        if (value instanceof SdkBytes bytes) {
            return Base64.getEncoder().encodeToString(bytes.asByteArray());
        }
        if (value instanceof Instant instant) {
            return instant.toEpochMilli();
        }
        if (value instanceof Enum<?> e) {
            return e.name();
        }
        if (value instanceof byte[] bytes) {
            return Base64.getEncoder().encodeToString(bytes);
        }
        if (value instanceof Map<?, ?> map) {
            JsonObject json = new JsonObject();
            map.forEach((key, val) -> json.put(String.valueOf(key), toJsonValue(val)));
            return json;
        }
        if (value instanceof Iterable<?> iterable) {
            JsonArray array = new JsonArray();
            for (Object element : iterable) {
                array.add(toJsonValue(element));
            }
            return array;
        }
        return String.valueOf(value);
    }
}
