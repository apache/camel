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

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.console.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * camel-console has no JDBC driver test dependency, so the queries run against a small fake DataSource made of JDK
 * proxies, which returns a fixed result set.
 */
public class SqlQueryDevConsoleTest extends ContextTestSupport {

    @Test
    public void testSqlQueryConsoleNoSql() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("sql-query");
        Assertions.assertNotNull(con);
        Assertions.assertEquals("camel", con.getGroup());
        Assertions.assertEquals("sql-query", con.getId());

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON);
        Assertions.assertEquals("error", out.getString("status"));
        Assertions.assertEquals("No SQL query provided", out.getString("message"));
    }

    @Test
    public void testSqlQueryConsoleNoDataSource() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("sql-query");

        Map<String, Object> options = new HashMap<>();
        options.put(SqlQueryDevConsole.SQL, "SELECT 1");

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, options);
        Assertions.assertEquals("error", out.getString("status"));
        Assertions.assertEquals("No DataSource found in registry", out.getString("message"));
    }

    @Test
    public void testSqlQueryConsoleUpdateRowNoTable() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("sql-query");

        Map<String, Object> options = new HashMap<>();
        options.put(SqlQueryDevConsole.ACTION_TYPE, "update-row");

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, options);
        Assertions.assertEquals("error", out.getString("status"));
        Assertions.assertEquals("No table name provided", out.getString("message"));
    }

    @Test
    public void testSqlQueryConsoleUpdateRowMissingValues() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("sql-query");

        Map<String, Object> options = new HashMap<>();
        options.put(SqlQueryDevConsole.ACTION_TYPE, "update-row");
        options.put(SqlQueryDevConsole.TABLE, "my_table");

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, options);
        Assertions.assertEquals("error", out.getString("status"));
        Assertions.assertEquals("Missing primaryKeyValues or columnValues", out.getString("message"));
    }

    @Test
    public void testSqlQueryNotTruncatedWithoutRowLimit() {
        // maxRows 0 is no limit in JDBC, so all the rows are returned and the result is never cut off
        context.getRegistry().bind("myDs", fakeDataSource(1, 2));
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("sql-query");

        Map<String, Object> options = new HashMap<>();
        options.put(SqlQueryDevConsole.SQL, "SELECT ID FROM T");
        options.put(SqlQueryDevConsole.MAX_ROWS, "0");

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, options);
        Assertions.assertEquals("success", out.getString("status"));
        Assertions.assertEquals(2, out.getInteger("rowCount"));
        Assertions.assertNotEquals(Boolean.TRUE, out.getBoolean("truncated"));

        String text = (String) con.call(DevConsole.MediaType.TEXT, options);
        Assertions.assertTrue(text.contains("2 row(s)"), text);
        Assertions.assertFalse(text.contains("(truncated)"), text);
    }

    @Test
    public void testSqlQueryTruncatedWhenRowLimitReached() {
        context.getRegistry().bind("myDs", fakeDataSource(1, 2));
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("sql-query");

        Map<String, Object> options = new HashMap<>();
        options.put(SqlQueryDevConsole.SQL, "SELECT ID FROM T");
        options.put(SqlQueryDevConsole.MAX_ROWS, "2");

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, options);
        Assertions.assertEquals(Boolean.TRUE, out.getBoolean("truncated"));
    }

    /**
     * A DataSource whose statements return one INTEGER column named ID with the given values. Every other JDBC call
     * returns a default value (null, 0 or false).
     */
    private static DataSource fakeDataSource(Object... values) {
        ResultSetMetaData meta = proxy(ResultSetMetaData.class, (m, args) -> switch (m.getName()) {
            case "getColumnCount" -> 1;
            case "getColumnLabel", "getColumnName" -> "ID";
            case "getColumnTypeName" -> "INTEGER";
            // no table name, so the console does not look up primary keys
            case "getTableName" -> "";
            default -> null;
        });
        Statement stmt = proxy(Statement.class, (m, args) -> switch (m.getName()) {
            case "execute" -> true;
            case "getResultSet" -> resultSet(meta, values);
            default -> null;
        });
        Connection conn = proxy(Connection.class, (m, args) -> "createStatement".equals(m.getName()) ? stmt : null);
        return proxy(DataSource.class, (m, args) -> "getConnection".equals(m.getName()) ? conn : null);
    }

    private static ResultSet resultSet(ResultSetMetaData meta, Object... values) {
        AtomicInteger row = new AtomicInteger(-1);
        return proxy(ResultSet.class, (m, args) -> switch (m.getName()) {
            case "getMetaData" -> meta;
            case "next" -> row.incrementAndGet() < values.length;
            case "getObject" -> values[row.get()];
            default -> null;
        });
    }

    @FunctionalInterface
    private interface Answer {
        Object answer(Method method, Object[] args);
    }

    private static <T> T proxy(Class<T> type, Answer answer) {
        Object p = Proxy.newProxyInstance(SqlQueryDevConsoleTest.class.getClassLoader(), new Class<?>[] { type },
                (self, method, args) -> {
                    if ("toString".equals(method.getName())) {
                        return "Fake" + type.getSimpleName();
                    }
                    Object result = answer.answer(method, args);
                    if (result == null && method.getReturnType().isPrimitive()) {
                        Class<?> rt = method.getReturnType();
                        if (rt == boolean.class) {
                            return false;
                        } else if (rt == void.class) {
                            return null;
                        } else if (rt == long.class) {
                            return 0L;
                        }
                        return 0;
                    }
                    return result;
                });
        return type.cast(p);
    }
}
