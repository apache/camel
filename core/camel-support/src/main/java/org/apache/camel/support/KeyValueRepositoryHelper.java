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
package org.apache.camel.support;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.StreamCache;

/**
 * Shared value and expiry utilities for {@link org.apache.camel.spi.KeyValueRepository} implementations.
 * <p>
 * A {@code KeyValueRepository} stores a {@link String}, a {@code byte[]} or {@code null}, and nothing else. The
 * repositories that keep their data outside the JVM store a {@code String} as its UTF-8 text and a {@code byte[]} as it
 * is, never with Java serialization, and keep the type of the value next to it (a column, a Redis hash field or the
 * first byte of a Kafka record) or in front of it (the text that {@link KeyValueTtlValue#encode()} writes, in the
 * Ehcache and JCache caches), or store the {@code String} or {@code byte[]} natively (the data grids), so that the
 * value is read back with the type it was stored with. {@link #valueType(Object)} rejects any other type, and
 * {@link #toBytes(Object)} and {@link #fromBytes(ValueType, byte[])} convert a value to the bytes to store and back.
 *
 * @since 4.23
 */
public final class KeyValueRepositoryHelper {

    /**
     * The type of a value stored in a {@link org.apache.camel.spi.KeyValueRepository}. Repositories store the name of
     * the constant: do not rename a constant.
     *
     * @since 4.25
     */
    public enum ValueType {
        /**
         * A {@link String}, stored as its UTF-8 text.
         */
        TEXT,
        /**
         * A {@code byte[]}, stored as it is.
         */
        BINARY,
        /**
         * {@code null}; {@link #toBytes(Object)} returns an empty array for it.
         */
        NULL
    }

    private KeyValueRepositoryHelper() {
        // utility class
    }

    /**
     * Returns the type of a value to store in a {@link org.apache.camel.spi.KeyValueRepository}.
     *
     * @param  value                    the value: a {@link String}, a {@code byte[]} or {@code null}
     * @return                          the type of the value
     * @throws IllegalArgumentException if the value is of any other type
     * @since                           4.25
     */
    public static ValueType valueType(Object value) {
        if (!isStorable(value)) {
            throw new IllegalArgumentException(
                    "The value must be a String or byte[], but was " + value.getClass().getSimpleName());
        }
        if (value == null) {
            return ValueType.NULL;
        }
        return value instanceof String ? ValueType.TEXT : ValueType.BINARY;
    }

    /**
     * Whether a {@link org.apache.camel.spi.KeyValueRepository} accepts the value: a {@link String}, a {@code byte[]}
     * or {@code null}.
     *
     * @param  value the value
     * @return       {@code true} if the value can be stored
     * @since        4.25
     */
    public static boolean isStorable(Object value) {
        return value == null || value instanceof String || value instanceof byte[];
    }

    /**
     * Returns the type stored with a value, as {@link ValueType#name()} wrote it.
     *
     * @param  storedType            the stored name of the type
     * @param  key                   the key of the entry, for the message of the exception
     * @return                       the type
     * @throws IllegalStateException if the stored type is missing or unknown, such as for an entry written by Camel
     *                               4.23 or 4.24, which stored the values with Java serialization
     * @since                        4.25
     */
    public static ValueType valueTypeOf(String storedType, String key) {
        if (storedType != null) {
            for (ValueType type : ValueType.values()) {
                if (type.name().equals(storedType)) {
                    return type;
                }
            }
        }
        throw new IllegalStateException(
                "The entry '" + key + "' has no valid value type (" + storedType + "): it was probably written by Camel"
                                        + " 4.23 or 4.24; clear the store as described in the Camel 4.25 upgrade guide");
    }

    /**
     * Returns the bytes to store for a value: the UTF-8 text of a {@link String}, the {@code byte[]} itself (not a
     * copy), or an empty array for {@code null}. Store the {@link #valueType(Object) type} of the value with them.
     *
     * @param  value                    the value: a {@link String}, a {@code byte[]} or {@code null}
     * @return                          the bytes to store
     * @throws IllegalArgumentException if the value is of any other type
     * @since                           4.25
     */
    public static byte[] toBytes(Object value) {
        return switch (valueType(value)) {
            case TEXT -> ((String) value).getBytes(StandardCharsets.UTF_8);
            case BINARY -> (byte[]) value;
            case NULL -> new byte[0];
        };
    }

    /**
     * Returns the value of stored bytes, the reverse of {@link #toBytes(Object)}.
     *
     * @param  type  the type stored with the bytes
     * @param  bytes the stored bytes; {@code null} is read as an empty array
     * @return       the value: a {@link String} for {@link ValueType#TEXT}, the bytes for {@link ValueType#BINARY}, or
     *               {@code null} for {@link ValueType#NULL}
     * @since        4.25
     */
    public static Object fromBytes(ValueType type, byte[] bytes) {
        byte[] data = bytes != null ? bytes : new byte[0];
        return switch (type) {
            case TEXT -> new String(data, StandardCharsets.UTF_8);
            case BINARY -> data;
            case NULL -> null;
        };
    }

    /**
     * Returns the body of a message as a value to store in a {@link org.apache.camel.spi.KeyValueRepository}: the body
     * as it is, except a stream, which can be read only once and would be shared by every exchange that gets the key. A
     * character stream (also a cached one) becomes its text, like a text body, and another stream its bytes, which keep
     * binary content as it is. The converted value becomes the body as well, so that the steps after, and the error
     * handler when the store fails, get the value, and not the stream that is already read.
     * <p>
     * A body of another type is returned as it is: {@link #valueType(Object)} tells whether the store accepts it.
     *
     * @param  message                 the message
     * @return                         the value to store
     * @throws InvalidPayloadException if a stream cannot be read
     * @since                          4.25
     */
    public static Object toStorableBody(Message message) throws InvalidPayloadException {
        Object body = message.getBody();
        if (body instanceof StreamCache cache) {
            // an earlier step may have read part of it, and nothing resets it on a route without stream caching
            cache.reset();
        }
        Object value;
        if (body instanceof Reader) {
            value = message.getMandatoryBody(String.class);
        } else if (body instanceof StreamCache || body instanceof InputStream) {
            value = message.getMandatoryBody(byte[].class);
        } else {
            return body;
        }
        message.setBody(value);
        return value;
    }

    /**
     * Serializes an object to a byte array using Java object serialization.
     *
     * @param      value                 the object to serialize (must be {@link java.io.Serializable})
     * @return                           the serialized bytes
     * @throws     RuntimeCamelException if serialization fails
     * @deprecated                       only used by {@link KeyValueAggregationRepository} until it stores the
     *                                   exchanges without Java serialization; a {@code KeyValueRepository} stores a
     *                                   {@link String} or a {@code byte[]} as they are (see {@link #toBytes(Object)})
     */
    @Deprecated(since = "4.25")
    public static byte[] serialize(Object value) {
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream();
             ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(value);
            oos.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeCamelException("Failed to serialize value", e);
        }
    }

    /**
     * Serializes an object to a {@link ByteBuffer} using Java object serialization. Useful for drivers that work with
     * {@code ByteBuffer} (e.g. Cassandra).
     *
     * @param      value                 the object to serialize (must be {@link java.io.Serializable})
     * @return                           a ByteBuffer wrapping the serialized bytes
     * @throws     RuntimeCamelException if serialization fails
     * @deprecated                       no longer used: a {@code KeyValueRepository} stores a {@link String} or a
     *                                   {@code byte[]} as they are (see {@link #toBytes(Object)})
     */
    @Deprecated(since = "4.25")
    public static ByteBuffer serializeToByteBuffer(Object value) {
        return ByteBuffer.wrap(serialize(value));
    }

    /**
     * Deserializes a byte array back into an object using Java object serialization, applying the default
     * deserialization filter.
     *
     * @param      bytes                 the bytes to deserialize
     * @return                           the deserialized object
     * @throws     RuntimeCamelException if deserialization fails or the filter rejects the stream
     * @deprecated                       no longer used: a {@code KeyValueRepository} stores a {@link String} or a
     *                                   {@code byte[]} as they are (see {@link #toBytes(Object)})
     */
    @Deprecated(since = "4.25")
    public static Object deserialize(byte[] bytes) {
        return deserialize(bytes, null);
    }

    /**
     * Deserializes a byte array back into an object using Java object serialization.
     *
     * @param      bytes                 the bytes to deserialize
     * @param      deserializationFilter the filter pattern to apply, or null to use the JVM-wide filter or the Camel
     *                                   default
     * @return                           the deserialized object
     * @throws     RuntimeCamelException if deserialization fails or the filter rejects the stream
     * @deprecated                       only used by {@link KeyValueAggregationRepository} until it stores the
     *                                   exchanges without Java serialization; a {@code KeyValueRepository} stores a
     *                                   {@link String} or a {@code byte[]} as they are (see {@link #toBytes(Object)})
     */
    @Deprecated(since = "4.25")
    public static Object deserialize(byte[] bytes, String deserializationFilter) {
        try (ByteArrayInputStream bis = new ByteArrayInputStream(bytes)) {
            return doDeserialize(bis, deserializationFilter);
        } catch (IOException | ClassNotFoundException e) {
            throw new RuntimeCamelException("Failed to deserialize value", e);
        }
    }

    /**
     * Deserializes an object from a portion of a byte array using Java object serialization, applying the default
     * deserialization filter. Useful when the serialized data starts at an offset (e.g. after a protocol header).
     *
     * @param      bytes                 the byte array containing the serialized data
     * @param      offset                the start offset within the array
     * @param      length                the number of bytes to read
     * @return                           the deserialized object
     * @throws     RuntimeCamelException if deserialization fails or the filter rejects the stream
     * @deprecated                       no longer used: a {@code KeyValueRepository} stores a {@link String} or a
     *                                   {@code byte[]} as they are (see {@link #toBytes(Object)})
     */
    @Deprecated(since = "4.25")
    public static Object deserialize(byte[] bytes, int offset, int length) {
        return deserialize(bytes, offset, length, null);
    }

    /**
     * Deserializes an object from a portion of a byte array using Java object serialization. Useful when the serialized
     * data starts at an offset (e.g. after a protocol header).
     *
     * @param      bytes                 the byte array containing the serialized data
     * @param      offset                the start offset within the array
     * @param      length                the number of bytes to read
     * @param      deserializationFilter the filter pattern to apply, or null to use the JVM-wide filter or the Camel
     *                                   default
     * @return                           the deserialized object
     * @throws     RuntimeCamelException if deserialization fails or the filter rejects the stream
     * @deprecated                       no longer used: a {@code KeyValueRepository} stores a {@link String} or a
     *                                   {@code byte[]} as they are (see {@link #toBytes(Object)})
     */
    @Deprecated(since = "4.25")
    public static Object deserialize(byte[] bytes, int offset, int length, String deserializationFilter) {
        try (ByteArrayInputStream bis = new ByteArrayInputStream(bytes, offset, length)) {
            return doDeserialize(bis, deserializationFilter);
        } catch (IOException | ClassNotFoundException e) {
            throw new RuntimeCamelException("Failed to deserialize value", e);
        }
    }

    /**
     * Deserializes an object from a {@link ByteBuffer} using Java object serialization, applying the default
     * deserialization filter. The buffer's remaining bytes are consumed.
     *
     * @param      buffer                the ByteBuffer containing the serialized bytes
     * @return                           the deserialized object
     * @throws     RuntimeCamelException if deserialization fails or the filter rejects the stream
     * @deprecated                       no longer used: a {@code KeyValueRepository} stores a {@link String} or a
     *                                   {@code byte[]} as they are (see {@link #toBytes(Object)})
     */
    @Deprecated(since = "4.25")
    public static Object deserialize(ByteBuffer buffer) {
        return deserialize(buffer, null);
    }

    /**
     * Deserializes an object from a {@link ByteBuffer} using Java object serialization. The buffer's remaining bytes
     * are consumed.
     *
     * @param      buffer                the ByteBuffer containing the serialized bytes
     * @param      deserializationFilter the filter pattern to apply, or null to use the JVM-wide filter or the Camel
     *                                   default
     * @return                           the deserialized object
     * @throws     RuntimeCamelException if deserialization fails or the filter rejects the stream
     * @deprecated                       no longer used: a {@code KeyValueRepository} stores a {@link String} or a
     *                                   {@code byte[]} as they are (see {@link #toBytes(Object)})
     */
    @Deprecated(since = "4.25")
    public static Object deserialize(ByteBuffer buffer, String deserializationFilter) {
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return deserialize(bytes, deserializationFilter);
    }

    /**
     * Returns the time, in milliseconds since the epoch, at which an entry stored now with the given time-to-live
     * expires. When that time is beyond {@link Long#MAX_VALUE} (a time-to-live of about {@link Long#MAX_VALUE}
     * milliseconds or more), {@link Long#MAX_VALUE} is returned, so the entry does not expire.
     * <p>
     * The caller handles a {@code null}, zero or negative time-to-live (no expiration) itself.
     *
     * @param  ttl a positive time-to-live
     * @return     the expiration time in milliseconds since the epoch, at most {@link Long#MAX_VALUE}
     * @since      4.24
     */
    public static long expiresAt(Duration ttl) {
        try {
            return Math.addExact(System.currentTimeMillis(), ttl.toMillis());
        } catch (ArithmeticException e) {
            // toMillis() or the sum overflows: the entry would expire after the end of the long time range
            return Long.MAX_VALUE;
        }
    }

    private static Object doDeserialize(ByteArrayInputStream bis, String deserializationFilter)
            throws IOException, ClassNotFoundException {
        try (ObjectInputStream ois = new ObjectInputStream(bis)) {
            ois.setObjectInputFilter(DeserializationFilterHelper.resolveDeserializationFilter(deserializationFilter));
            return ois.readObject();
        }
    }
}
