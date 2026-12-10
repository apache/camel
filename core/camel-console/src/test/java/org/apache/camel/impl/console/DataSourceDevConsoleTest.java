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
package org.apache.camel.impl.console;

import java.lang.reflect.Proxy;

import javax.sql.DataSource;

import io.agroal.api.AgroalDataSource;
import org.apache.camel.console.DevConsole;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DataSourceDevConsoleTest extends AbstractDevConsoleTest {

    @Test
    public void testDataSourceConsoleWithNoDataSources() {
        DevConsole con = assertConsoleExists("datasource", "camel");

        JsonObject out = callJson(con);
        JsonArray dataSources = out.getJsonArray("dataSources");
        assertNotNull(dataSources);
        assertEquals(0, dataSources.size());
    }

    @Test
    public void testAgroalPoolIsDetectedByItsInterface() {
        // an Agroal pool is a class that implements the AgroalDataSource interface, it is never that interface itself
        DataSource ds = (DataSource) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { AgroalDataSource.class },
                (proxy, method, args) -> "getMetrics".equals(method.getName()) ? new AgroalMetrics() : null);
        context.getRegistry().bind("agroalDs", ds);

        DevConsole con = assertConsoleExists("datasource", "camel");
        JsonObject out = callJson(con);
        JsonArray dataSources = out.getJsonArray("dataSources");
        assertEquals(1, dataSources.size());
        JsonObject entry = (JsonObject) dataSources.get(0);
        assertEquals("Agroal", entry.getString("poolType"));
        // the Agroal metrics are read, which only happens once the pool is detected
        assertEquals(3L, entry.getLong("active"));
        assertEquals(2L, entry.getLong("idle"));
        assertEquals(5L, entry.getLong("total"));

        String text = callText(con);
        assertTrue(text.contains("Active: 3"), text);
    }

    /**
     * The metrics the console reads from an Agroal pool, by reflection.
     */
    public static class AgroalMetrics {
        public long activeCount() {
            return 3;
        }

        public long availableCount() {
            return 2;
        }

        public long maxUsedCount() {
            return 4;
        }

        public long leakDetectionCount() {
            return 0;
        }

        public long creationCount() {
            return 5;
        }
    }
}
