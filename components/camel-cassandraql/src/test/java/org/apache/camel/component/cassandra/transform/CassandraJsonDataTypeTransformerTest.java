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

import java.math.BigDecimal;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.cql.ColumnDefinition;
import com.datastax.oss.driver.api.core.cql.ColumnDefinitions;
import com.datastax.oss.driver.api.core.cql.ResultSet;
import com.datastax.oss.driver.api.core.cql.Row;
import com.datastax.oss.driver.api.core.data.CqlDuration;
import com.datastax.oss.driver.api.core.data.TupleValue;
import com.datastax.oss.driver.api.core.data.UdtValue;
import com.datastax.oss.driver.api.core.type.DataTypes;
import com.datastax.oss.driver.api.core.type.UserDefinedType;
import com.datastax.oss.driver.internal.core.type.UserDefinedTypeBuilder;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CassandraJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "cassandraql:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final CassandraJsonDataTypeTransformer transformer = new CassandraJsonDataTypeTransformer();

    @Test
    void shouldTransformRowToJsonObjectInColumnOrder() {
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put("login", "jdoe");
        columns.put("age", 42);
        columns.put("visits", 9_000_000_000L);
        columns.put("balance", new BigDecimal("12.50"));
        columns.put("active", true);
        columns.put("nickname", null);

        Exchange exchange = transform(row(columns));

        Assertions.assertEquals(
                "{\"login\":\"jdoe\",\"age\":42,\"visits\":9000000000,\"balance\":12.50,\"active\":true,\"nickname\":null}",
                exchange.getMessage().getBody());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldWriteDriverTypesAsStrings() throws Exception {
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put("id", UUID.fromString("8a1d1a63-58d6-4d2b-9a8c-3b3fb1a1f0a1"));
        columns.put("created", Instant.parse("2026-01-02T03:04:05Z"));
        columns.put("day", LocalDate.of(2026, 1, 2));
        columns.put("at", LocalTime.of(3, 4, 5));
        columns.put("ttl", CqlDuration.from("1h30m"));
        // the ZONED_TIMESTAMP_* and LOCAL_TIMESTAMP_* extra codecs
        columns.put("zoned", ZonedDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC));
        columns.put("local", LocalDateTime.of(2026, 1, 2, 3, 4, 5));
        // the host name must not leak into the JSON, only the address
        columns.put("ip", InetAddress.getByAddress("cassandra.local", new byte[] { 127, 0, 0, 1 }));

        Exchange exchange = transform(row(columns));

        Assertions.assertEquals(
                "{\"id\":\"8a1d1a63-58d6-4d2b-9a8c-3b3fb1a1f0a1\",\"created\":\"2026-01-02T03:04:05Z\","
                                + "\"day\":\"2026-01-02\",\"at\":\"03:04:05\",\"ttl\":\"1h30m\","
                                + "\"zoned\":\"2026-01-02T03:04:05Z\",\"local\":\"2026-01-02T03:04:05\",\"ip\":\"127.0.0.1\"}",
                exchange.getMessage().getBody());
    }

    @Test
    void shouldWriteBlobAsBase64WithoutConsumingTheBuffer() {
        ByteBuffer blob = ByteBuffer.wrap("camel".getBytes(StandardCharsets.UTF_8));

        Exchange exchange = transform(row(Map.of("data", blob)));

        Assertions.assertEquals("{\"data\":\"Y2FtZWw=\"}", exchange.getMessage().getBody());
        // the row still holds the buffer: reading it again must see the whole blob
        Assertions.assertEquals(5, blob.remaining());
    }

    @Test
    void shouldWriteOnlyTheVisibleBytesOfABlobView() {
        // the driver can return a blob as a view into a larger buffer
        ByteBuffer blob = ByteBuffer.wrap("->camel<-".getBytes(StandardCharsets.UTF_8), 2, 5);

        Exchange exchange = transform(row(Map.of("data", blob)));

        Assertions.assertEquals("{\"data\":\"Y2FtZWw=\"}", exchange.getMessage().getBody());
        Assertions.assertEquals(2, blob.position());
        Assertions.assertEquals(5, blob.remaining());
    }

    @Test
    void shouldWriteArraysFromTheListToArrayAndBlobToArrayCodecs() {
        // the extraTypeCodecs endpoint option makes the driver return arrays instead of lists and buffers
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put("ints", new int[] { 1, 2 });
        columns.put("floats", new float[] { 1.5f, Float.NaN });
        columns.put("flags", new boolean[] { true, false });
        columns.put("data", "camel".getBytes(StandardCharsets.UTF_8));

        Exchange exchange = transform(row(columns));

        Assertions.assertEquals(
                "{\"ints\":[1,2],\"floats\":[1.5,null],\"flags\":[true,false],\"data\":\"Y2FtZWw=\"}",
                exchange.getMessage().getBody());
    }

    @Test
    void shouldWriteNonFiniteNumbersAsNull() {
        // JSON has no NaN or Infinity
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put("ratio", Double.NaN);
        columns.put("limit", Float.POSITIVE_INFINITY);

        Exchange exchange = transform(row(columns));

        Assertions.assertEquals("{\"ratio\":null,\"limit\":null}", exchange.getMessage().getBody());
    }

    @Test
    void shouldConvertMapKeysLikeValues() throws Exception {
        // two blob keys of the same length must stay two entries, and an inet key must not carry the host name
        Map<Object, Integer> blobCounts = new LinkedHashMap<>();
        blobCounts.put(ByteBuffer.wrap(new byte[] { 1, 2, 3 }), 1);
        blobCounts.put(ByteBuffer.wrap(new byte[] { 4, 5, 6 }), 2);
        Map<Object, Integer> hits = Map.of(InetAddress.getByAddress("cassandra.local", new byte[] { 10, 0, 0, 1 }), 3);
        Map<Object, String> byPoint = Map.of(DataTypes.tupleOf(DataTypes.INT, DataTypes.INT).newValue(1, 2), "a");
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put("blobs", blobCounts);
        columns.put("hits", hits);
        columns.put("points", byPoint);

        Exchange exchange = transform(row(columns));

        String json = exchange.getMessage().getBody(String.class);
        Assertions.assertEquals(
                "{\"blobs\":{\"AQID\":1,\"BAUG\":2},\"hits\":{\"10.0.0.1\":3},\"points\":{\"[1,2]\":\"a\"}}", json);
        Assertions.assertDoesNotThrow(() -> Jsoner.deserialize(json));
    }

    @Test
    void shouldFailOnAValueTypeWithoutJsonForm() {
        // a custom codec can return any POJO: writing its toString() would lose the data without any sign
        Row row = row(Map.of("entity", new Object()));
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(row);

        IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
                () -> transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME)));

        Assertions.assertTrue(e.getMessage().contains("java.lang.Object"), e.getMessage());
        Assertions.assertSame(row, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldWriteCollectionsAndStringifyMapKeys() throws Exception {
        Map<Integer, String> scores = new LinkedHashMap<>();
        scores.put(1, "gold");
        scores.put(2, "silver");
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put("tags", List.of("a", "b"));
        columns.put("codes", new LinkedHashSet<>(List.of(3, 1)));
        columns.put("scores", scores);

        Exchange exchange = transform(row(columns));

        String json = exchange.getMessage().getBody(String.class);
        // a map<int, text> column must still give valid JSON, which only allows string keys
        Assertions.assertEquals(
                "{\"tags\":[\"a\",\"b\"],\"codes\":[3,1],\"scores\":{\"1\":\"gold\",\"2\":\"silver\"}}", json);
        Assertions.assertDoesNotThrow(() -> Jsoner.deserialize(json));
    }

    @Test
    void shouldWriteUdtAsObjectAndTupleAsArray() {
        UserDefinedType addressType = new UserDefinedTypeBuilder("camel_ks", "address")
                .withField("street", DataTypes.TEXT)
                .withField(CqlIdentifier.fromInternal("zipCode"), DataTypes.INT)
                .build();
        UdtValue home = addressType.newValue("Main St", 12345);
        UdtValue work = addressType.newValue("Side St", null);
        TupleValue point = DataTypes.tupleOf(DataTypes.INT, DataTypes.TEXT).newValue(7, "x");
        Map<String, Object> columns = new LinkedHashMap<>();
        // case-sensitive (quoted) CQL names are written without the CQL quotes
        columns.put("homeAddresses", List.of(home, work));
        columns.put("point", point);

        Exchange exchange = transform(row(columns));

        Assertions.assertEquals(
                "{\"homeAddresses\":[{\"street\":\"Main St\",\"zipCode\":12345},{\"street\":\"Side St\",\"zipCode\":null}],"
                                + "\"point\":[7,\"x\"]}",
                exchange.getMessage().getBody());
    }

    @Test
    void shouldTransformListOfRowsToJsonArray() {
        List<Row> rows = List.of(row(Map.of("login", "jdoe")), row(Map.of("login", "asmith")));

        Exchange exchange = transform(rows);

        Assertions.assertEquals("[{\"login\":\"jdoe\"},{\"login\":\"asmith\"}]", exchange.getMessage().getBody());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformEmptyListToEmptyJsonArray() {
        // the ALL strategy returns an empty list when the query matches no row
        Exchange exchange = transform(new ArrayList<Row>());

        Assertions.assertEquals("[]", exchange.getMessage().getBody());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformResultSetToJsonArray() {
        // a custom ResultSetConversionStrategy may return the ResultSet itself
        List<Row> rows = List.of(row(Map.of("login", "jdoe")));
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.iterator()).thenReturn(rows.iterator());

        Exchange exchange = transform(resultSet);

        Assertions.assertEquals("[{\"login\":\"jdoe\"}]", exchange.getMessage().getBody());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughString() {
        Exchange exchange = transform("{\"login\":\"jdoe\"}");

        Assertions.assertEquals("{\"login\":\"jdoe\"}", exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughByteArray() {
        byte[] bytes = "{\"login\":\"jdoe\"}".getBytes(StandardCharsets.UTF_8);

        Exchange exchange = transform(bytes);

        Assertions.assertSame(bytes, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNullBody() {
        Exchange exchange = transform(null);

        Assertions.assertNull(exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughUnsupportedBody() {
        Exchange exchange = transform(5L);

        Assertions.assertEquals(5L, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLookupDataType() throws Exception {
        Transformer transformer = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        Assertions.assertInstanceOf(CassandraJsonDataTypeTransformer.class, transformer);
    }

    private Exchange transform(Object body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(body);
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));
        return exchange;
    }

    private static Row row(Map<String, Object> columns) {
        List<String> names = new ArrayList<>(columns.keySet());
        ColumnDefinitions definitions = mock(ColumnDefinitions.class);
        when(definitions.size()).thenReturn(names.size());
        Row row = mock(Row.class);
        when(row.getColumnDefinitions()).thenReturn(definitions);
        for (int i = 0; i < names.size(); i++) {
            ColumnDefinition definition = mock(ColumnDefinition.class);
            when(definition.getName()).thenReturn(CqlIdentifier.fromInternal(names.get(i)));
            when(definitions.get(i)).thenReturn(definition);
            when(row.getObject(i)).thenReturn(columns.get(names.get(i)));
        }
        return row;
    }
}
