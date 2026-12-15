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
package org.apache.camel.component.alibaba.ots;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import com.alicloud.openservices.tablestore.SyncClient;
import com.alicloud.openservices.tablestore.model.CapacityUnit;
import com.alicloud.openservices.tablestore.model.Column;
import com.alicloud.openservices.tablestore.model.ColumnValue;
import com.alicloud.openservices.tablestore.model.ConsumedCapacity;
import com.alicloud.openservices.tablestore.model.GetRowRequest;
import com.alicloud.openservices.tablestore.model.GetRowResponse;
import com.alicloud.openservices.tablestore.model.PrimaryKey;
import com.alicloud.openservices.tablestore.model.PrimaryKeyColumn;
import com.alicloud.openservices.tablestore.model.PrimaryKeyValue;
import com.alicloud.openservices.tablestore.model.Response;
import com.alicloud.openservices.tablestore.model.Row;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.CastUtils;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A BINARY value of a row arrives as a byte[], for a primary key column and for an attribute column. A value of another
 * type keeps its text.
 */
class RowBinaryValueTest extends CamelTestSupport {

    private static final byte[] HI = "hi".getBytes(StandardCharsets.UTF_8);

    private final TestConfiguration testConfiguration = new TestConfiguration();

    @BindToRegistry("otsClient")
    SyncClient otsClient = mock(SyncClient.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:getRow")
                        .to("alibaba-ots:getRow"
                            + "?endpoint=" + testConfiguration.getProperty("endpoint")
                            + "&instanceName=" + testConfiguration.getProperty("instanceName")
                            + "&accessKey=" + testConfiguration.getProperty("accessKey")
                            + "&secretKey=" + testConfiguration.getProperty("secretKey")
                            + "&otsClient=#otsClient");
            }
        };
    }

    @Test
    void binaryValueOfAColumnIsAByteArray() {
        Row row = new Row(
                new PrimaryKey(new PrimaryKeyColumn[] { new PrimaryKeyColumn("pk", PrimaryKeyValue.fromString("id-1")) }),
                new Column[] {
                        new Column("data", ColumnValue.fromBinary(HI)),
                        new Column("count", ColumnValue.fromLong(42)),
                        new Column("price", ColumnValue.fromDouble(1.5)),
                        new Column("active", ColumnValue.fromBoolean(true)),
                        new Column("name", ColumnValue.fromString("camel")) });

        List<Map<String, Object>> columns = columnsOf(getRow(row));

        assertThat(valueOf(columns, "data")).isInstanceOf(byte[].class);
        assertThat((byte[]) valueOf(columns, "data")).containsExactly(HI);
        assertThat(valueOf(columns, "count")).isEqualTo("42");
        assertThat(valueOf(columns, "price")).isEqualTo("1.5");
        assertThat(valueOf(columns, "active")).isEqualTo("true");
        assertThat(valueOf(columns, "name")).isEqualTo("camel");
    }

    @Test
    void binaryValueOfAPrimaryKeyColumnIsAByteArray() {
        Row row = new Row(
                new PrimaryKey(
                        new PrimaryKeyColumn[] {
                                new PrimaryKeyColumn("data", PrimaryKeyValue.fromBinary(HI)),
                                new PrimaryKeyColumn("count", PrimaryKeyValue.fromLong(42)),
                                new PrimaryKeyColumn("name", PrimaryKeyValue.fromString("id-1")) }),
                new Column[0]);

        Map<String, Object> primaryKey = primaryKeyOf(getRow(row));

        assertThat(primaryKey.get("data")).isInstanceOf(byte[].class);
        assertThat((byte[]) primaryKey.get("data")).containsExactly(HI);
        assertThat(primaryKey).containsEntry("count", "42").containsEntry("name", "id-1");
    }

    private Map<String, Object> getRow(Row row) {
        when(otsClient.getRow(any(GetRowRequest.class))).thenReturn(
                new GetRowResponse(new Response("req-get-row"), row, new ConsumedCapacity(new CapacityUnit(1, 0))));
        Map<?, ?> body = template.requestBody("direct:getRow", new GetRowRequest(), Map.class);
        return CastUtils.cast((Map<?, ?>) body.get("row"));
    }

    private static List<Map<String, Object>> columnsOf(Map<String, Object> row) {
        return CastUtils.cast((List<?>) row.get("columns"));
    }

    private static Map<String, Object> primaryKeyOf(Map<String, Object> row) {
        return CastUtils.cast((Map<?, ?>) row.get("primaryKey"));
    }

    private static Object valueOf(List<Map<String, Object>> columns, String name) {
        return columns.stream().filter(column -> name.equals(column.get("name"))).findFirst().orElseThrow().get("value");
    }
}
