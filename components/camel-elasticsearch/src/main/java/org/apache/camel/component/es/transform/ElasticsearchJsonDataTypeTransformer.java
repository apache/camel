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
package org.apache.camel.component.es.transform;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import jakarta.json.stream.JsonGenerator;

import co.elastic.clients.json.JsonEnum;
import co.elastic.clients.json.JsonpSerializable;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;

/**
 * Transforms Elasticsearch Java client response payloads to JSON strings. A {@link JsonpSerializable} body (such as
 * {@code SearchResponse}, {@code GetResponse}, {@code BulkResponse}, etc.) is serialized via the JSONP SPI. A
 * {@code List} or {@code Iterable} of {@link JsonpSerializable} elements is serialized as a JSON array; elements that
 * are not {@code JsonpSerializable} are serialized via Jackson's standard {@code ObjectMapper}. A {@link String} or
 * {@code byte[]} body passes through unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "elasticsearch:application-json",
                     description = "Transforms Elasticsearch response payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.LIST, Carrier.POJO },
                                     description = "A JsonpSerializable object, a List or Iterable of JsonpSerializable objects"
                                                   + " (non-JsonpSerializable elements are serialized via Jackson),"
                                                   + " a String or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class ElasticsearchJsonDataTypeTransformer extends Transformer {

    private static final JacksonJsonpMapper MAPPER = new JacksonJsonpMapper();

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        if (body == null || body instanceof String || body instanceof byte[]) {
            return;
        }

        if (body instanceof JsonEnum) {
            return;
        }

        if (body instanceof JsonpSerializable serializable) {
            message.setBody(toJson(serializable));
        } else if (body instanceof List<?> list) {
            message.setBody(listToJson(list));
        } else if (body instanceof Iterable<?> iterable) {
            List<Object> list = new ArrayList<>();
            iterable.forEach(list::add);
            message.setBody(listToJson(list));
        } else {
            return;
        }

        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    private static String toJson(JsonpSerializable serializable) {
        StringWriter writer = new StringWriter();
        try (JsonGenerator generator = MAPPER.jsonProvider().createGenerator(writer)) {
            serializable.serialize(generator, MAPPER);
        }
        return writer.toString();
    }

    private static String listToJson(List<?> list) {
        StringWriter writer = new StringWriter();
        try (JsonGenerator generator = MAPPER.jsonProvider().createGenerator(writer)) {
            generator.writeStartArray();
            for (Object element : list) {
                if (element instanceof JsonpSerializable serializable) {
                    serializable.serialize(generator, MAPPER);
                } else {
                    MAPPER.serialize(element, generator);
                }
            }
            generator.writeEnd();
        }
        return writer.toString();
    }
}
