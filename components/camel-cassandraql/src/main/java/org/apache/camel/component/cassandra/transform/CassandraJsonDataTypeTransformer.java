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
package org.apache.camel.component.cassandra.transform;

import java.lang.reflect.Array;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.datastax.oss.driver.api.core.cql.ColumnDefinitions;
import com.datastax.oss.driver.api.core.cql.Row;
import com.datastax.oss.driver.api.core.data.CqlDuration;
import com.datastax.oss.driver.api.core.data.TupleValue;
import com.datastax.oss.driver.api.core.data.UdtValue;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.util.json.Jsoner;

/**
 * Transforms Cassandra query results to JSON strings. A {@link Row} body becomes a JSON object keyed by column name,
 * and a {@code List} or {@code Iterable} body (such as a {@code List<Row>} or a {@code ResultSet}) becomes a JSON
 * array. User defined type values become JSON objects, tuples, collections and arrays become JSON arrays, blobs become
 * Base64 strings, inet addresses become IP address strings, and UUID, date, time and duration values use their string
 * representation. Map keys are converted the same way and then written as strings. A value of any other type (for
 * example a POJO returned by a custom codec) fails the transformation instead of being written as an unusable string. A
 * {@code null}, {@link String} or {@code byte[]} body, or a body of any other type, passes through unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "cassandraql:application-json",
                     description = "Transforms Cassandra query results (a Row, a List of rows or a ResultSet) to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.LIST, Carrier.POJO },
                                     description = "A Row, a List or Iterable of rows (such as a ResultSet),"
                                                   + " a String or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json."
                                                    + " A String or byte array body passes through unchanged"))
public class CassandraJsonDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        if (body == null || body instanceof String || body instanceof byte[]) {
            return;
        }

        if (body instanceof Row || body instanceof Iterable<?>) {
            message.setBody(Jsoner.serialize(toJsonValue(body)));
            message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
        }
    }

    // Converts driver values to the types Jsoner can serialize as valid JSON
    private static Object toJsonValue(Object value) {
        if (value == null || value instanceof String || value instanceof Boolean || value instanceof Number) {
            return value;
        }
        if (value instanceof Row row) {
            ColumnDefinitions definitions = row.getColumnDefinitions();
            Map<String, Object> map = new LinkedHashMap<>();
            for (int i = 0; i < definitions.size(); i++) {
                map.put(definitions.get(i).getName().asInternal(), toJsonValue(row.getObject(i)));
            }
            return map;
        }
        if (value instanceof UdtValue udt) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (int i = 0; i < udt.size(); i++) {
                map.put(udt.getType().getFieldNames().get(i).asInternal(), toJsonValue(udt.getObject(i)));
            }
            return map;
        }
        if (value instanceof TupleValue tuple) {
            List<Object> list = new ArrayList<>(tuple.size());
            for (int i = 0; i < tuple.size(); i++) {
                list.add(toJsonValue(tuple.getObject(i)));
            }
            return list;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((k, v) -> result.put(toJsonKey(k), toJsonValue(v)));
            return result;
        }
        if (value instanceof Iterable<?> iterable) {
            List<Object> list = new ArrayList<>();
            for (Object element : iterable) {
                list.add(toJsonValue(element));
            }
            return list;
        }
        if (value instanceof ByteBuffer buffer) {
            return Base64.getEncoder().encodeToString(toBytes(buffer));
        }
        // a blob read with the BLOB_TO_ARRAY codec
        if (value instanceof byte[] bytes) {
            return Base64.getEncoder().encodeToString(bytes);
        }
        // a list read with one of the *_LIST_TO_ARRAY codecs
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> list = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                list.add(toJsonValue(Array.get(value, i)));
            }
            return list;
        }
        if (value instanceof InetAddress address) {
            return address.getHostAddress();
        }
        if (value instanceof UUID || value instanceof TemporalAccessor || value instanceof CqlDuration
                || value instanceof Enum<?> || value instanceof Character) {
            return value.toString();
        }
        throw new IllegalArgumentException(
                "Cannot convert a value of type " + value.getClass().getName() + " to JSON. Only the Java types of the"
                                           + " default and extra codecs of the Cassandra driver are supported.");
    }

    // JSON only allows string keys: convert the key like a value, then write it as a string
    private static String toJsonKey(Object key) {
        Object json = toJsonValue(key);
        return json instanceof String s ? s : Jsoner.serialize(json);
    }

    private static byte[] toBytes(ByteBuffer buffer) {
        ByteBuffer copy = buffer.duplicate();
        byte[] bytes = new byte[copy.remaining()];
        copy.get(bytes);
        return bytes;
    }
}
