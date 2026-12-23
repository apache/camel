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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.influxdb.dto.Point;
import org.influxdb.dto.Query;
import org.influxdb.dto.QueryResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class InfluxDbEnsureDatabaseExistsTest extends AbstractInfluxDbTest {

    private static final String DB_NAME = "dbName";

    @Test
    public void testWithExistingDB() throws Exception {
        stubShowDatabases(DB_NAME);

        context.addRoutes(new RouteBuilder() {
            public void configure() {
                from("direct:test")
                        .to("influxdb:influxDbBean?databaseName=dbName&checkDatabaseExistence=true&autoCreateDatabase=true")
                        .to("mock:test");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:test");
        mock.expectedMessageCount(1);
        template.sendBody("direct:test", createPoint());
        mock.assertIsSatisfied();

        // only SHOW DATABASES, the database is not created
        assertEquals(List.of("SHOW DATABASES"), queriedCommands(1));
    }

    @Test
    public void testWithExistingDBNotListedFirst() {
        stubShowDatabases("_internal", "other", DB_NAME);

        context.getEndpoint("influxdb:influxDbBean?databaseName=dbName&checkDatabaseExistence=true&autoCreateDatabase=true");

        assertEquals(List.of("SHOW DATABASES"), queriedCommands(1));
    }

    @Test
    public void testWithNonExistingDBIsCreated() {
        stubShowDatabases("_internal", "other");

        context.getEndpoint("influxdb:influxDbBean?databaseName=dbName&checkDatabaseExistence=true&autoCreateDatabase=true");

        assertEquals(List.of("SHOW DATABASES", "CREATE DATABASE dbName"), queriedCommands(2));
    }

    @Test
    public void testWithNoDatabasesIsCreated() {
        QueryResult queryResult = new QueryResult();
        queryResult.setResults(Collections.singletonList(new QueryResult.Result()));
        Mockito.when(mockedDbConnection.query(Mockito.any(Query.class))).thenReturn(queryResult);

        context.getEndpoint("influxdb:influxDbBean?databaseName=dbName&checkDatabaseExistence=true&autoCreateDatabase=true");

        assertEquals(List.of("SHOW DATABASES", "CREATE DATABASE dbName"), queriedCommands(2));
    }

    @Test
    public void testWithNonExistingDBFailsWithoutAutoCreate() {
        stubShowDatabases("_internal", "other");

        Exception e = assertThrows(Exception.class,
                () -> context.getEndpoint("influxdb:influxDbBean?databaseName=dbName&checkDatabaseExistence=true"));
        assertTrue(rootCauseMessage(e).contains("The database dbName does not exist"), rootCauseMessage(e));

        // the database is not created
        assertEquals(List.of("SHOW DATABASES"), queriedCommands(1));
    }

    @Test
    public void testCheckWithoutDatabaseNameFails() {
        stubShowDatabases(DB_NAME);

        Exception e = assertThrows(Exception.class,
                () -> context.getEndpoint("influxdb:influxDbBean?checkDatabaseExistence=true&autoCreateDatabase=true"));
        assertTrue(rootCauseMessage(e).contains("databaseName option must be set"), rootCauseMessage(e));

        Mockito.verify(mockedDbConnection, Mockito.never()).query(Mockito.any(Query.class));
    }

    private void stubShowDatabases(String... names) {
        QueryResult.Series serie = new QueryResult.Series();
        serie.setName("databases");
        serie.setColumns(Collections.singletonList("name"));
        serie.setValues(Arrays.stream(names).map(n -> Collections.<Object> singletonList(n)).toList());
        QueryResult.Result result = new QueryResult.Result();
        result.setSeries(Collections.singletonList(serie));
        QueryResult queryResult = new QueryResult();
        queryResult.setResults(Collections.singletonList(result));
        Mockito.when(mockedDbConnection.query(Mockito.any(Query.class))).thenReturn(queryResult);
    }

    private List<String> queriedCommands(int times) {
        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        Mockito.verify(mockedDbConnection, Mockito.times(times)).query(captor.capture());
        return captor.getAllValues().stream().map(Query::getCommand).toList();
    }

    private static String rootCauseMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getMessage();
    }

    private Point createPoint() {
        return Point.measurement("cpu")
                .time(System.currentTimeMillis(), TimeUnit.MILLISECONDS)
                .addField("idle", 90L)
                .addField("user", 9L)
                .addField("system", 1L)
                .build();
    }

}
