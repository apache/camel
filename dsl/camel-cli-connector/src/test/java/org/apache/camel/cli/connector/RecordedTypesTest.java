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
package org.apache.camel.cli.connector;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The values of a recorded message as the types they had (CAMEL-29020). */
class RecordedTypesTest {

    private static Object body(String text, Map<String, String> types) throws Exception {
        return new RecordedTypes(types).body(text);
    }

    @Test
    void theBody() throws Exception {
        assertThat(body("hello", Map.of("body", "java.lang.String"))).isEqualTo("hello");
        assertThat(body("5", Map.of("body", "java.lang.Long"))).isEqualTo(5L);
        assertThat(body("", Map.of("body", "null"))).isNull();
        // a stream, or a type that is not made: the bytes, as without a type
        assertThat(body("{}", Map.of("body", "org.foo.Order"))).isEqualTo("{}".getBytes(StandardCharsets.UTF_8));
        assertThat(body("{}", Map.of())).isEqualTo("{}".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> body("{sku=MUG}", Map.of("body", "Map"))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not JSON");
    }

    @Test
    void theRowsOfADatabase() throws Exception {
        Object rows = body("[{\"ID\": 1, \"BIG\": 5000000000, \"RATE\": 1.5, \"CREATED\": \"2026-12-29 10:11:12.5\","
                           + " \"PHOTO\": [1, -1], \"NOTE\": null}]",
                Map.of("body", "List", "body/*", "org.springframework.util.LinkedCaseInsensitiveMap",
                        "body/*/CREATED", "java.sql.Timestamp", "body/*/PHOTO", "byte[]"));

        assertThat(rows).isInstanceOf(List.class);
        Map<?, ?> row = (Map<?, ?>) ((List<?>) rows).get(0);
        assertThat(row.get("id")).isEqualTo(1);
        assertThat(row.get("big")).isEqualTo(5000000000L);
        assertThat(row.get("rate")).isEqualTo(1.5d);
        assertThat(row.get("created")).isEqualTo(Timestamp.valueOf("2026-12-29 10:11:12.5"));
        assertThat(row.get("photo")).isEqualTo(new byte[] { 1, -1 });
        assertThat(row.containsKey("note")).isTrue();
        assertThat(row.get("note")).isNull();

        assertThat(body("[1, 1]", Map.of("body", "Set"))).isEqualTo(new LinkedHashSet<>(List.of(1)));
        assertThat(body("[1, \"a\"]", Map.of("body", "Object[]"))).isEqualTo(new Object[] { 1, "a" });
    }

    @Test
    void theHeaders() {
        Date date = new Date(1735689600000L);
        Map<String, Object> headers = new RecordedTypes(
                Map.of("header/length", "java.lang.Long", "header/at", "java.util.Date", "header/iso", "java.util.Date",
                        "header/none", "null", "header/raw", "byte[]", "header/masked", "java.lang.Integer",
                        "header/other", "org.foo.Order", "header/map", "Map", "header/map/a~1b", "java.time.LocalDate"))
                .headers(List.of(header("length", new BigDecimal(42)), header("at", date.toString()),
                        header("iso", "2025-01-01T00:00:00Z"), header("none", ""), header("raw", "abc"),
                        header("masked", "xxxxxx"), header("other", "text"), header("plain", "007"),
                        header("map", new JsonObject(Map.of("a/b", "2026-12-29"))),
                        header("list", new JsonArray(List.of(new BigDecimal(1))))));

        assertThat(headers).containsEntry("length", 42L).containsEntry("at", date)
                .containsEntry("iso", Date.from(Instant.parse("2025-01-01T00:00:00Z"))).containsEntry("none", null)
                .containsEntry("raw", "abc".getBytes(StandardCharsets.UTF_8)).containsEntry("masked", "xxxxxx")
                .containsEntry("other", "text").containsEntry("plain", "007")
                .containsEntry("map", Map.of("a/b", LocalDate.of(2026, 12, 29))).containsEntry("list", List.of(1));
    }

    private static JsonObject header(String key, Object value) {
        return new JsonObject(Map.of("key", key, "value", value));
    }

    @Test
    void theTypesThatAreMade() throws Exception {
        UUID uuid = UUID.randomUUID();
        assertThat(body(uuid.toString(), Map.of("body", "java.util.UUID"))).isEqualTo(uuid);
        assertThat(body("123456789012345678901234567890", Map.of("body", "java.math.BigInteger")))
                .isEqualTo(new BigInteger("123456789012345678901234567890"));
        assertThat(RecordedTypes.isKnown("java.sql.Timestamp")).isTrue();
        assertThat(RecordedTypes.isKnown("Map")).isTrue();
        // no class is made by its name
        assertThat(RecordedTypes.isKnown("java.net.URL")).isFalse();
        assertThat(RecordedTypes.isKnown("java.io.File")).isFalse();
    }
}
