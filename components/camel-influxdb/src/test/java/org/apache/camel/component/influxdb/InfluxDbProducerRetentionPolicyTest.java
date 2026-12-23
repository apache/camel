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
package org.apache.camel.component.influxdb;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.influxdb.dto.Point;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Without the retentionPolicy option the point is written without a retention policy, so InfluxDB uses the default
 * retention policy of the database (InfluxDB 1.0 and later have no policy named default).
 */
class InfluxDbProducerRetentionPolicyTest extends AbstractInfluxDbTest {

    private final Point point = Point.measurement("cpu").addField("idle", 90L).build();

    @Test
    void noRetentionPolicyUsesTheDefaultOfTheDatabase() throws Exception {
        addRouteTo("influxdb:influxDbBean?databaseName={{influxdb.testDb}}");

        send(null);

        verify(mockedDbConnection).write("myTestTimeSeries", null, point);
        verify(mockedDbConnection, never()).write(anyString(), anyString(), any(Point.class));
    }

    @Test
    void noRetentionPolicyAndNoDatabaseUseTheClient() throws Exception {
        addRouteTo("influxdb:influxDbBean");

        send(null);

        verify(mockedDbConnection).write(point);
        verify(mockedDbConnection, never()).write(isNull(), any(), any(Point.class));
    }

    @Test
    void retentionPolicyOptionIsUsed() throws Exception {
        addRouteTo("influxdb:influxDbBean?databaseName={{influxdb.testDb}}&retentionPolicy=oneWeek");

        send(null);

        verify(mockedDbConnection).write("myTestTimeSeries", "oneWeek", point);
    }

    @Test
    void retentionPolicyOptionWithoutDatabaseIsUsed() throws Exception {
        addRouteTo("influxdb:influxDbBean?retentionPolicy=oneWeek");

        send(null);

        verify(mockedDbConnection).write(null, "oneWeek", point);
    }

    @Test
    void retentionPolicyHeaderIsUsed() throws Exception {
        addRouteTo("influxdb:influxDbBean?databaseName={{influxdb.testDb}}");

        send("oneDay");

        verify(mockedDbConnection).write("myTestTimeSeries", "oneDay", point);
    }

    private void send(String retentionPolicyHeader) {
        Exchange exchange = template.send("direct:start", e -> {
            e.getIn().setBody(point);
            if (retentionPolicyHeader != null) {
                e.getIn().setHeader(InfluxDbConstants.RETENTION_POLICY_HEADER, retentionPolicyHeader);
            }
        });
        assertNull(exchange.getException());
    }

    private void addRouteTo(String uri) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to(uri);
            }
        });
    }
}
