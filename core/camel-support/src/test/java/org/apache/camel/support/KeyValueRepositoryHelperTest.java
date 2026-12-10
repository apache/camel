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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.temporal.ChronoUnit;

import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.support.KeyValueRepositoryHelper.ValueType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
}
