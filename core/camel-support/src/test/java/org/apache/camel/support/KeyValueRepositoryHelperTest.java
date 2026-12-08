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

import java.io.InvalidClassException;
import java.io.Serial;
import java.io.Serializable;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.support.KeyValueRepositoryHelper.ValueType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SuppressWarnings("deprecation") // the Java serialization methods stay for KeyValueAggregationRepository
class KeyValueRepositoryHelperTest {

    // -------------------------------------------------------------------------
    // value types: a String is stored as its UTF-8 text, a byte[] as it is, never with Java serialization
    // -------------------------------------------------------------------------

    @Test
    void testTextIsStoredAsUtf8Text() {
        String json = "{\"name\":\"Zoë ☕\"}";

        byte[] bytes = KeyValueRepositoryHelper.toBytes(json);

        // the stored bytes are the text, so another application (redis-cli, SQL) reads the JSON, not AC ED 00 05
        assertThat(KeyValueRepositoryHelper.valueType(json)).isEqualTo(ValueType.TEXT);
        assertThat(bytes).isEqualTo(json.getBytes(StandardCharsets.UTF_8));
        assertThat(KeyValueRepositoryHelper.fromBytes(ValueType.TEXT, bytes)).isInstanceOf(String.class).isEqualTo(json);
    }

    @Test
    void testBinaryIsStoredAsItIs() {
        byte[] binary = { (byte) 0xAC, (byte) 0xED, 0, 5, (byte) 0xFF };

        byte[] bytes = KeyValueRepositoryHelper.toBytes(binary);

        assertThat(KeyValueRepositoryHelper.valueType(binary)).isEqualTo(ValueType.BINARY);
        assertThat(bytes).isEqualTo(binary);
        // read back as byte[], not as a String, even when the bytes would be valid text
        assertThat(KeyValueRepositoryHelper.fromBytes(ValueType.BINARY, "abc".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(byte[].class).isEqualTo(new byte[] { 'a', 'b', 'c' });
    }

    @Test
    void testNullIsStoredAsAnEmptyValue() {
        assertThat(KeyValueRepositoryHelper.valueType(null)).isEqualTo(ValueType.NULL);
        assertThat(KeyValueRepositoryHelper.toBytes(null)).isEmpty();
        assertThat(KeyValueRepositoryHelper.fromBytes(ValueType.NULL, new byte[0])).isNull();
    }

    @Test
    void testEmptyValuesKeepTheirType() {
        assertThat(KeyValueRepositoryHelper.fromBytes(ValueType.TEXT, KeyValueRepositoryHelper.toBytes(""))).isEqualTo("");
        assertThat(KeyValueRepositoryHelper.fromBytes(ValueType.BINARY, KeyValueRepositoryHelper.toBytes(new byte[0])))
                .isInstanceOf(byte[].class).isEqualTo(new byte[0]);
        // some stores read an empty value back as null (SQL NULL)
        assertThat(KeyValueRepositoryHelper.fromBytes(ValueType.TEXT, null)).isEqualTo("");
        assertThat(KeyValueRepositoryHelper.fromBytes(ValueType.BINARY, null)).isEqualTo(new byte[0]);
    }

    @Test
    void testOtherTypesAreRejectedWithTheirName() {
        assertThatThrownBy(() -> KeyValueRepositoryHelper.valueType(42))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The value must be a String or byte[], but was Integer");
        assertThatThrownBy(() -> KeyValueRepositoryHelper.toBytes(Boolean.TRUE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The value must be a String or byte[], but was Boolean");
        assertThatThrownBy(() -> KeyValueRepositoryHelper.toBytes(new InputStreamCache(new byte[] { 1 })))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The value must be a String or byte[], but was InputStreamCache");
    }

    // -------------------------------------------------------------------------
    // serialize / deserialize roundtrip — scalar types
    // -------------------------------------------------------------------------

    @Test
    void testSerializeDeserializeString() {
        String original = "hello camel";

        byte[] bytes = KeyValueRepositoryHelper.serialize(original);
        Object result = KeyValueRepositoryHelper.deserialize(bytes);

        assertThat(result).isInstanceOf(String.class).isEqualTo(original);
    }

    @Test
    void testSerializeDeserializeInteger() {
        Integer original = 42;

        byte[] bytes = KeyValueRepositoryHelper.serialize(original);
        Object result = KeyValueRepositoryHelper.deserialize(bytes);

        assertThat(result).isInstanceOf(Integer.class).isEqualTo(original);
    }

    @Test
    void testSerializeDeserializeLong() {
        Long original = Long.MAX_VALUE;

        byte[] bytes = KeyValueRepositoryHelper.serialize(original);
        Object result = KeyValueRepositoryHelper.deserialize(bytes);

        assertThat(result).isInstanceOf(Long.class).isEqualTo(original);
    }

    @Test
    void testSerializeDeserializeBoolean() {
        byte[] bytes = KeyValueRepositoryHelper.serialize(Boolean.TRUE);
        Object result = KeyValueRepositoryHelper.deserialize(bytes);

        assertThat(result).isEqualTo(Boolean.TRUE);
    }

    @Test
    void testSerializeProduceNonEmptyByteArray() {
        byte[] bytes = KeyValueRepositoryHelper.serialize("test");

        assertThat(bytes).isNotNull().isNotEmpty();
    }

    // -------------------------------------------------------------------------
    // serialize / deserialize roundtrip — complex Serializable object
    // -------------------------------------------------------------------------

    @Test
    void testSerializeDeserializeComplexObject() {
        ComplexPayload original = new ComplexPayload("order-99", 3, List.of("item-a", "item-b"));

        byte[] bytes = KeyValueRepositoryHelper.serialize(original);
        Object result = KeyValueRepositoryHelper.deserialize(bytes);

        assertThat(result).isInstanceOf(ComplexPayload.class).isEqualTo(original);
    }

    @Test
    void testSerializeDeserializeNestedMap() {
        Map<String, Integer> original = Map.of("alpha", 1, "beta", 2);

        byte[] bytes = KeyValueRepositoryHelper.serialize(original);
        Object result = KeyValueRepositoryHelper.deserialize(bytes);

        assertThat(result).isEqualTo(original);
    }

    // -------------------------------------------------------------------------
    // ByteBuffer serialize / deserialize roundtrip
    // -------------------------------------------------------------------------

    @Test
    void testSerializeToByteBufferAndDeserialize() {
        String original = "byteBuffer value";

        ByteBuffer buffer = KeyValueRepositoryHelper.serializeToByteBuffer(original);
        Object result = KeyValueRepositoryHelper.deserialize(buffer);

        assertThat(result).isEqualTo(original);
    }

    @Test
    void testSerializeToByteBufferReturnsNonNull() {
        ByteBuffer buffer = KeyValueRepositoryHelper.serializeToByteBuffer(42);

        assertThat(buffer).isNotNull();
        assertThat(buffer.remaining()).isPositive();
    }

    @Test
    void testDeserializeByteBufferConsumesRemainingBytes() {
        Integer original = 123;
        ByteBuffer buffer = KeyValueRepositoryHelper.serializeToByteBuffer(original);

        // Position is at start; after deserialize the buffer should be fully consumed
        assertThat(buffer.position()).isZero();
        Object result = KeyValueRepositoryHelper.deserialize(buffer);

        assertThat(result).isEqualTo(original);
        assertThat(buffer.remaining()).isZero();
    }

    @Test
    void testSerializeToByteBufferRoundtripComplexObject() {
        ComplexPayload original = new ComplexPayload("shipment-7", 10, List.of("sku-x"));

        ByteBuffer buffer = KeyValueRepositoryHelper.serializeToByteBuffer(original);
        Object result = KeyValueRepositoryHelper.deserialize(buffer);

        assertThat(result).isInstanceOf(ComplexPayload.class).isEqualTo(original);
    }

    // -------------------------------------------------------------------------
    // deserialize(bytes, offset, length) variant
    // -------------------------------------------------------------------------

    @Test
    void testDeserializeWithOffsetAndLength() {
        String original = "offset-test";
        byte[] serialized = KeyValueRepositoryHelper.serialize(original);

        // Embed serialized bytes into a larger array with a 4-byte header prefix
        int headerSize = 4;
        byte[] wrapped = new byte[headerSize + serialized.length];
        System.arraycopy(serialized, 0, wrapped, headerSize, serialized.length);

        Object result = KeyValueRepositoryHelper.deserialize(wrapped, headerSize, serialized.length);

        assertThat(result).isEqualTo(original);
    }

    @Test
    void testDeserializeWithOffsetZeroFullLength() {
        Integer original = 999;
        byte[] bytes = KeyValueRepositoryHelper.serialize(original);

        Object result = KeyValueRepositoryHelper.deserialize(bytes, 0, bytes.length);

        assertThat(result).isEqualTo(original);
    }

    @Test
    void testDeserializeWithOffsetIgnoresTrailingBytes() {
        String original = "trimmed";
        byte[] serialized = KeyValueRepositoryHelper.serialize(original);

        // Append garbage trailing bytes — they must be ignored
        byte[] withTrail = new byte[serialized.length + 10];
        System.arraycopy(serialized, 0, withTrail, 0, serialized.length);

        Object result = KeyValueRepositoryHelper.deserialize(withTrail, 0, serialized.length);

        assertThat(result).isEqualTo(original);
    }

    // -------------------------------------------------------------------------
    // Error case — non-Serializable object throws RuntimeCamelException
    // -------------------------------------------------------------------------

    @Test
    void testSerializeNonSerializableThrowsRuntimeCamelException() {
        Object notSerializable = new NonSerializable();

        assertThatThrownBy(() -> KeyValueRepositoryHelper.serialize(notSerializable))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("Failed to serialize value");
    }

    @Test
    void testSerializeToByteBufferNonSerializableThrowsRuntimeCamelException() {
        Object notSerializable = new NonSerializable();

        assertThatThrownBy(() -> KeyValueRepositoryHelper.serializeToByteBuffer(notSerializable))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("Failed to serialize value");
    }

    @Test
    void testDeserializeCorruptBytesThrowsRuntimeCamelException() {
        byte[] corrupt = new byte[] { 0x00, 0x01, 0x02, 0x03 };

        assertThatThrownBy(() -> KeyValueRepositoryHelper.deserialize(corrupt))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("Failed to deserialize value");
    }

    @Test
    void testDeserializeOffsetCorruptBytesThrowsRuntimeCamelException() {
        byte[] corrupt = new byte[] { 0x00, 0x01, 0x02, 0x03 };

        assertThatThrownBy(() -> KeyValueRepositoryHelper.deserialize(corrupt, 0, corrupt.length))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("Failed to deserialize value");
    }

    @Test
    void testDeserializeByteBufferCorruptThrowsRuntimeCamelException() {
        ByteBuffer corrupt = ByteBuffer.wrap(new byte[] { 0x00, 0x01, 0x02, 0x03 });

        assertThatThrownBy(() -> KeyValueRepositoryHelper.deserialize(corrupt))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("Failed to deserialize value");
    }

    // -------------------------------------------------------------------------
    // Null handling edge cases
    // -------------------------------------------------------------------------

    @Test
    void testSerializeNullRoundtrip() {
        byte[] bytes = KeyValueRepositoryHelper.serialize(null);

        assertThat(bytes).isNotNull().isNotEmpty();

        Object result = KeyValueRepositoryHelper.deserialize(bytes);
        assertThat(result).isNull();
    }

    @Test
    void testSerializeToByteBufferNullRoundtrip() {
        ByteBuffer buffer = KeyValueRepositoryHelper.serializeToByteBuffer(null);
        Object result = KeyValueRepositoryHelper.deserialize(buffer);

        assertThat(result).isNull();
    }

    @Test
    void testSerializeNullOffsetRoundtrip() {
        byte[] bytes = KeyValueRepositoryHelper.serialize(null);
        Object result = KeyValueRepositoryHelper.deserialize(bytes, 0, bytes.length);

        assertThat(result).isNull();
    }

    // -------------------------------------------------------------------------
    // Deserialization filter
    // -------------------------------------------------------------------------

    @Test
    void testDefaultFilterRejectsDeniedClass() {
        // java.net.** is denied by the default filter as those classes may perform network I/O in hashCode/equals
        byte[] bytes = KeyValueRepositoryHelper.serialize(URI.create("http://localhost:8080/camel"));

        assertThatThrownBy(() -> KeyValueRepositoryHelper.deserialize(bytes))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("Failed to deserialize value")
                .hasRootCauseInstanceOf(InvalidClassException.class);
    }

    @Test
    void testDefaultFilterAllowsCamelAndJavaClasses() {
        ComplexPayload original = new ComplexPayload("order-1", 1, List.of("item-a"));

        byte[] bytes = KeyValueRepositoryHelper.serialize(original);

        assertThat(KeyValueRepositoryHelper.deserialize(bytes)).isEqualTo(original);
    }

    @Test
    void testCustomFilterCanWidenTheAllowList() {
        URI original = URI.create("http://localhost:8080/camel");
        byte[] bytes = KeyValueRepositoryHelper.serialize(original);

        Object result = KeyValueRepositoryHelper.deserialize(bytes, "java.net.**;java.**;!*");

        assertThat(result).isEqualTo(original);
    }

    @Test
    void testCustomFilterCanNarrowTheAllowList() {
        // note: java.lang.String is written as TC_STRING and never passes through the filter, so use a boxed number
        byte[] bytes = KeyValueRepositoryHelper.serialize(42);

        assertThatThrownBy(() -> KeyValueRepositoryHelper.deserialize(bytes, "!*"))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("Failed to deserialize value")
                .hasRootCauseInstanceOf(InvalidClassException.class);
    }

    @Test
    void testCustomFilterAppliedOnOffsetVariant() {
        URI original = URI.create("http://localhost:8080/camel");
        byte[] bytes = KeyValueRepositoryHelper.serialize(original);

        assertThatThrownBy(() -> KeyValueRepositoryHelper.deserialize(bytes, 0, bytes.length))
                .isInstanceOf(RuntimeCamelException.class)
                .hasRootCauseInstanceOf(InvalidClassException.class);

        assertThat(KeyValueRepositoryHelper.deserialize(bytes, 0, bytes.length, "java.net.**;java.**;!*"))
                .isEqualTo(original);
    }

    @Test
    void testCustomFilterAppliedOnByteBufferVariant() {
        URI original = URI.create("http://localhost:8080/camel");

        assertThatThrownBy(() -> KeyValueRepositoryHelper.deserialize(
                KeyValueRepositoryHelper.serializeToByteBuffer(original)))
                .isInstanceOf(RuntimeCamelException.class)
                .hasRootCauseInstanceOf(InvalidClassException.class);

        assertThat(KeyValueRepositoryHelper.deserialize(
                KeyValueRepositoryHelper.serializeToByteBuffer(original), "java.net.**;java.**;!*"))
                .isEqualTo(original);
    }

    // -------------------------------------------------------------------------
    // expiresAt
    // -------------------------------------------------------------------------

    @Test
    void testExpiresAtAddsTtlToCurrentTime() {
        long before = System.currentTimeMillis();
        long expiresAt = KeyValueRepositoryHelper.expiresAt(Duration.ofSeconds(10));
        long after = System.currentTimeMillis();

        assertThat(expiresAt).isBetween(before + 10_000, after + 10_000);
    }

    @Test
    void testExpiresAtSaturatesInsteadOfWrappingAround() {
        // the sum overflows
        assertThat(KeyValueRepositoryHelper.expiresAt(Duration.ofMillis(Long.MAX_VALUE))).isEqualTo(Long.MAX_VALUE);
        // Duration.toMillis() overflows
        assertThat(KeyValueRepositoryHelper.expiresAt(ChronoUnit.FOREVER.getDuration())).isEqualTo(Long.MAX_VALUE);
    }

    // -------------------------------------------------------------------------
    // Helper types
    // -------------------------------------------------------------------------

    /** A non-serializable type used to provoke serialization failures. */
    private static class NonSerializable {
        // intentionally does not implement Serializable
    }

    /** A complex Serializable value object used for roundtrip assertions. */
    private static final class ComplexPayload implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        private final String id;
        private final int quantity;
        private final List<String> items;

        ComplexPayload(String id, int quantity, List<String> items) {
            this.id = id;
            this.quantity = quantity;
            this.items = List.copyOf(items);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ComplexPayload other)) {
                return false;
            }
            return quantity == other.quantity
                    && Objects.equals(id, other.id)
                    && Objects.equals(items, other.items);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id, quantity, items);
        }

        @Override
        public String toString() {
            return "ComplexPayload{id='" + id + "', quantity=" + quantity + ", items=" + items + "}";
        }
    }
}
