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
package org.apache.camel.component.xchange.transform;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Transforms XChange response payloads to JSON strings. An XChange DTO body (such as a {@code Ticker},
 * {@code AccountInfo}, {@code Wallet} or currency metadata) is serialized with Jackson, and a {@code List} or
 * {@code Iterable} body is encoded as a JSON array and a {@code Map} body as a JSON object (DTOs and plain values
 * alike, mirroring the MongoDB JSON transformer). A {@link String} or {@code byte[]} body passes through unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "xchange:application-json",
                     description = "Transforms XChange DTO payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.LIST, Carrier.MAP, Carrier.POJO },
                                     description = "An XChange DTO, a List or Iterable of DTOs or values, a Map,"
                                                   + " a String or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class XChangeJsonDataTypeTransformer extends Transformer {

    // Jackson's ObjectMapper is thread-safe, so no need to create a pool nor synchronize access to it
    private static final ObjectMapper OBJECT_MAPPER = JsonMapper.builderWithJackson2Defaults().build();

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        if (body == null || body instanceof String || body instanceof byte[]) {
            return;
        }

        Object value = body;
        if (body instanceof Iterable<?> iterable && !(body instanceof List<?>)) {
            List<Object> list = new ArrayList<>();
            iterable.forEach(list::add);
            value = list;
        } else if (!isXChangeDto(body) && !(body instanceof List<?>) && !(body instanceof Map<?, ?>)) {
            return;
        }

        try {
            message.setBody(OBJECT_MAPPER.writeValueAsString(value));
        } catch (JacksonException e) {
            throw new RuntimeCamelException("Failed to transform XChange payload to JSON", e);
        }
        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    // XChange DTOs share no common interface or base class (only Serializable, which is far too broad to test
    // for), so a DTO is identified by its package. The class hierarchy is walked so that a subclass of an XChange
    // type defined outside the org.knowm.xchange packages is still recognised.
    private static boolean isXChangeDto(Object body) {
        for (Class<?> type = body.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getPackageName().startsWith("org.knowm.xchange")) {
                return true;
            }
        }
        return false;
    }
}
