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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Ehcache and JCache key-value repositories keep the encoded text of a value in the cache, so that the cache never
 * copies it with Java serialization and compares two entries by their text in its compare-and-swap operations.
 */
class KeyValueTtlValueTest {

    @ParameterizedTest
    @ValueSource(strings = { "value", "", "a:b:c", "TEXT:x", "ünïcødé" })
    void testTextRoundTrip(String text) {
        KeyValueTtlValue decoded = KeyValueTtlValue.decode(new KeyValueTtlValue(text, 1234L).encode(), "key");

        assertThat(decoded.value()).isEqualTo(text);
        assertThat(decoded.expiresAt()).isEqualTo(1234L);
    }

    @Test
    void testBinaryRoundTrip() {
        byte[] bytes = { 0, 1, ':', (byte) 0xFF };

        KeyValueTtlValue decoded = KeyValueTtlValue.decode(new KeyValueTtlValue(bytes, Long.MAX_VALUE).encode(), "key");

        assertThat(decoded.value()).isInstanceOf(byte[].class);
        assertThat((byte[]) decoded.value()).containsExactly(bytes);
        assertThat(decoded.expiresAt()).isEqualTo(Long.MAX_VALUE);
        assertThat(decoded.isExpired()).isFalse();
    }

    @Test
    void testEmptyBinaryStaysBinary() {
        Object value = KeyValueTtlValue.decode(new KeyValueTtlValue(new byte[0], 1L).encode(), "key").value();

        assertThat(value).isInstanceOf(byte[].class);
        assertThat((byte[]) value).isEmpty();
    }

    @Test
    void testNullRoundTrip() {
        String encoded = new KeyValueTtlValue(null, 5L).encode();

        KeyValueTtlValue decoded = KeyValueTtlValue.decode(encoded, "key");
        assertThat(decoded.value()).isNull();
        assertThat(decoded.expiresAt()).isEqualTo(5L);
        assertThat(decoded.isExpired()).isTrue();
    }

    @Test
    void testEncodedFormat() {
        // the format is stored in caches that outlive the JVM (on disk, on other nodes): changing it is a migration
        assertThat(new KeyValueTtlValue("v", 42L).encode()).isEqualTo("42:TEXT:v");
        assertThat(new KeyValueTtlValue(new byte[] { 1, 2 }, 42L).encode()).isEqualTo("42:BINARY:AQI=");
        assertThat(new KeyValueTtlValue(null, 42L).encode()).isEqualTo("42:NULL:");
    }

    @Test
    void testSameValueAndExpiryEncodeEqually() {
        // the format is stable: the text depends only on the value and its expiry
        assertThat(new KeyValueTtlValue(new byte[] { 7 }, 9L).encode())
                .isEqualTo(new KeyValueTtlValue(new byte[] { 7 }, 9L).encode());
        assertThat(new KeyValueTtlValue("v", 9L).encode()).isNotEqualTo(new KeyValueTtlValue("v", 10L).encode());
    }

    @Test
    void testRejectsOtherValueTypes() {
        assertThatThrownBy(() -> new KeyValueTtlValue(42, 1L)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "no separators", "42:TEXT", "x:TEXT:v", "42:OTHER:v", "42:BINARY:not base64!", "42:NULL:junk" })
    void testMalformedTextFailsWithTheKey(String stored) {
        assertThatThrownBy(() -> KeyValueTtlValue.decode(stored, "the-key"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("the-key")
                .hasMessageContaining("no other application uses the same cache");
        assertThat(KeyValueTtlValue.tryDecode(stored)).isNull();
    }

    @Test
    void testObjectOfAnOlderVersionFailsWithTheUpgradeHint() {
        // Camel 4.23 and 4.24 stored a KeyValueTtlValue object in the cache
        Object legacy = new KeyValueTtlValue("v", 1L);

        assertThatThrownBy(() -> KeyValueTtlValue.decode(legacy, "the-key"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("the-key")
                .hasMessageContaining(KeyValueTtlValue.class.getName())
                .hasMessageContaining("4.25 upgrade guide");
        assertThat(KeyValueTtlValue.tryDecode(legacy)).isNull();
    }

    @Test
    void testTryDecodeReadsAnEncodedValue() {
        KeyValueTtlValue decoded = KeyValueTtlValue.tryDecode("7:TEXT:v");

        assertThat(decoded).isNotNull();
        assertThat(decoded.value()).isEqualTo("v");
        assertThat(decoded.expiresAt()).isEqualTo(7L);
        assertThat(KeyValueTtlValue.tryDecode(null)).isNull();
    }

    @Test
    void testToStringLeavesOutTheValue() {
        // a value may be sensitive, and must not end up in a log
        assertThat(new KeyValueTtlValue("secret", 7L)).hasToString("KeyValueTtlValue[type=TEXT, expiresAt=7]");
    }
}
