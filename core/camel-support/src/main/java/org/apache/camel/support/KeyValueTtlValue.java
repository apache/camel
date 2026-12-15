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

import java.util.Base64;

import org.apache.camel.support.KeyValueRepositoryHelper.ValueType;

/**
 * A value of a {@link org.apache.camel.spi.KeyValueRepository} with its expiration timestamp. Used by
 * KeyValueRepository implementations that need client-side TTL management (e.g., Ehcache, JCache) because the
 * underlying store does not support per-entry TTL.
 * <p>
 * Such a store keeps the {@link #encode() encoded} text of the value, not this object, so the cache holds only
 * {@link String} values: whatever copier or serializer the cache uses to store the values by value, off-heap, on disk
 * or on other nodes, it never serializes or deserializes an object of another class, and its compare-and-swap
 * operations compare two {@link String}s by their text, also when one is a copy. The encoded text is
 * {@code <expiresAt>:<type>:<payload>}, where the type is the name of a {@link ValueType} and the payload is the text
 * of a {@link String}, the Base64 of a {@code byte[]}, or empty for {@code null}. The format is stored in caches that
 * may outlive the application: changing it requires a migration.
 * <p>
 * Instances have no value equality on purpose: the encoded text identifies an entry.
 *
 * @since 4.23
 */
public final class KeyValueTtlValue {

    private final Object value;
    private final long expiresAt;

    /**
     * Creates a value with its expiration timestamp.
     *
     * @param  value                    the value: a {@link String}, a {@code byte[]} or {@code null}
     * @param  expiresAt                when the value expires, in milliseconds since the epoch ({@link Long#MAX_VALUE}
     *                                  for never)
     * @throws IllegalArgumentException if the value is of any other type
     */
    public KeyValueTtlValue(Object value, long expiresAt) {
        KeyValueRepositoryHelper.valueType(value);
        this.value = value;
        this.expiresAt = expiresAt;
    }

    /**
     * The value: a {@link String}, a {@code byte[]} (the array itself, not a copy: do not modify it) or {@code null}.
     */
    public Object value() {
        return value;
    }

    public long expiresAt() {
        return expiresAt;
    }

    /**
     * Whether the value is expired: the current time is at or after {@link #expiresAt()}.
     */
    public boolean isExpired() {
        return System.currentTimeMillis() >= expiresAt;
    }

    /**
     * Returns the text to store for this value, which {@link #decode(Object, String)} reads. The same value and
     * expiration timestamp always give the same text.
     *
     * @return the encoded text
     * @since  4.25
     */
    public String encode() {
        ValueType type = KeyValueRepositoryHelper.valueType(value);
        String payload = switch (type) {
            case TEXT -> (String) value;
            case BINARY -> Base64.getEncoder().encodeToString((byte[]) value);
            case NULL -> "";
        };
        return expiresAt + ":" + type.name() + ":" + payload;
    }

    /**
     * Returns the value of a stored entry that {@link #encode()} wrote.
     *
     * @param  stored                the stored entry, not {@code null}
     * @param  key                   the key of the entry, for the message of the exception
     * @return                       the value
     * @throws IllegalStateException if the entry is not a text that {@link #encode()} wrote: an object, such as the
     *                               {@code KeyValueTtlValue} that Camel 4.23 and 4.24 stored, or another text, such as
     *                               one that another application stored in the same cache
     * @since                        4.25
     */
    public static KeyValueTtlValue decode(Object stored, String key) {
        if (!(stored instanceof String text)) {
            throw new IllegalStateException(
                    "The entry '" + key + "' holds a " + stored.getClass().getName() + ", not a text: it was probably"
                                            + " written by Camel 4.23 or 4.24; clear the cache as described in the"
                                            + " Camel 4.25 upgrade guide");
        }
        KeyValueTtlValue decoded = parse(text);
        if (decoded == null) {
            throw new IllegalStateException(
                    "The entry '" + key + "' is not a value of a key-value repository: check that no other application"
                                            + " uses the same cache");
        }
        return decoded;
    }

    /**
     * Returns the value of a stored entry that {@link #encode()} wrote, or {@code null} if the entry is anything else
     * (see {@link #decode(Object, String)}).
     *
     * @param  stored the stored entry, or {@code null}
     * @return        the value, or {@code null} if the entry is {@code null} or not a text that {@link #encode()} wrote
     * @since         4.25
     */
    public static KeyValueTtlValue tryDecode(Object stored) {
        return stored instanceof String text ? parse(text) : null;
    }

    private static KeyValueTtlValue parse(String stored) {
        int first = stored.indexOf(':');
        int second = first < 0 ? -1 : stored.indexOf(':', first + 1);
        if (second < 0) {
            return null;
        }
        ValueType type = typeOf(stored.substring(first + 1, second));
        String payload = stored.substring(second + 1);
        if (type == null || (type == ValueType.NULL && !payload.isEmpty())) {
            return null;
        }
        try {
            long expiresAt = Long.parseLong(stored, 0, first, 10);
            Object value = switch (type) {
                case TEXT -> payload;
                case BINARY -> Base64.getDecoder().decode(payload);
                case NULL -> null;
            };
            return new KeyValueTtlValue(value, expiresAt);
        } catch (IllegalArgumentException e) {
            // not a number or not Base64 (NumberFormatException is an IllegalArgumentException as well)
            return null;
        }
    }

    private static ValueType typeOf(String name) {
        for (ValueType type : ValueType.values()) {
            if (type.name().equals(name)) {
                return type;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        // never the value, which may be sensitive
        return "KeyValueTtlValue[type=" + KeyValueRepositoryHelper.valueType(value) + ", expiresAt=" + expiresAt + "]";
    }
}
