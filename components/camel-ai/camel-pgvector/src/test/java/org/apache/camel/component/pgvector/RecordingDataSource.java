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
package org.apache.camel.component.pgvector;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import com.pgvector.PGvector;
import org.postgresql.PGConnection;

/**
 * A DataSource without a database, which records what the producer does with the connections and statements it gets:
 * the SQL, the transaction calls and the parameters of each row of a batch, with a PGvector recorded as its float[].
 */
final class RecordingDataSource {

    final List<String> sql = new CopyOnWriteArrayList<>();
    final List<String> events = new CopyOnWriteArrayList<>();
    final List<Map<Integer, Object>> rows = new CopyOnWriteArrayList<>();
    final AtomicInteger connections = new AtomicInteger();

    private final boolean autoCommit;
    private final SQLException batchFailure;
    private final int updateCount;

    // failures of the cleanup, which a test sets before it sends its message
    volatile SQLException statementCloseFailure;
    volatile SQLException rollbackFailure;
    volatile SQLException connectionCloseFailure;

    RecordingDataSource(boolean autoCommit, SQLException batchFailure, int updateCount) {
        this.autoCommit = autoCommit;
        this.batchFailure = batchFailure;
        this.updateCount = updateCount;
    }

    DataSource dataSource() {
        return stub(DataSource.class, (proxy, method, args) -> switch (method.getName()) {
            case "getConnection" -> {
                connections.incrementAndGet();
                yield connection();
            }
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private Connection connection() {
        AtomicBoolean currentAutoCommit = new AtomicBoolean(autoCommit);
        PGConnection pgConnection = stub(PGConnection.class, (proxy, method, args) -> null);
        return stub(Connection.class, (proxy, method, args) -> switch (method.getName()) {
            case "unwrap" -> pgConnection;
            case "getAutoCommit" -> currentAutoCommit.get();
            case "setAutoCommit" -> {
                currentAutoCommit.set((Boolean) args[0]);
                events.add("setAutoCommit(" + args[0] + ")");
                yield null;
            }
            case "commit" -> {
                events.add("commit");
                yield null;
            }
            case "rollback" -> {
                events.add("rollback");
                if (rollbackFailure != null) {
                    throw rollbackFailure;
                }
                yield null;
            }
            case "close" -> {
                events.add("close");
                if (connectionCloseFailure != null) {
                    throw connectionCloseFailure;
                }
                yield null;
            }
            case "prepareStatement" -> {
                sql.add((String) args[0]);
                yield statement();
            }
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private PreparedStatement statement() {
        Map<Integer, Object> current = new TreeMap<>();
        return stub(PreparedStatement.class, (proxy, method, args) -> switch (method.getName()) {
            case "setString", "setObject", "setInt" -> {
                Object value = args[1] instanceof PGvector vector ? vector.toArray() : args[1];
                current.put((Integer) args[0], value);
                yield null;
            }
            case "addBatch" -> {
                rows.add(new TreeMap<>(current));
                current.clear();
                events.add("addBatch");
                yield null;
            }
            case "executeBatch" -> {
                events.add("executeBatch");
                if (batchFailure != null) {
                    throw batchFailure;
                }
                int[] counts = new int[rows.size()];
                Arrays.fill(counts, 1);
                yield counts;
            }
            case "executeUpdate" -> {
                rows.add(new TreeMap<>(current));
                events.add("executeUpdate");
                yield updateCount;
            }
            case "close" -> {
                if (statementCloseFailure != null) {
                    throw statementCloseFailure;
                }
                yield null;
            }
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    /**
     * The events of the connection and statement, without the close calls.
     */
    List<String> transaction() {
        List<String> answer = new ArrayList<>(events);
        answer.removeIf("close"::equals);
        return answer;
    }

    /**
     * A stub of the interface, with the methods of Object of an identity, as the registry of Camel calls them.
     */
    private static <T> T stub(Class<T> type, InvocationHandler handler) {
        InvocationHandler withObjectMethods = (proxy, method, args) -> switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            case "toString" -> type.getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(proxy));
            default -> handler.invoke(proxy, method, args);
        };
        return type.cast(Proxy.newProxyInstance(RecordingDataSource.class.getClassLoader(), new Class<?>[] { type },
                withObjectMethods));
    }
}
