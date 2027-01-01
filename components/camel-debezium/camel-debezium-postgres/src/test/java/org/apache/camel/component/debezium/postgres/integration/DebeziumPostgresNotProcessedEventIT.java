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
package org.apache.camel.component.debezium.postgres.integration;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.debezium.postgres.DebeziumPostgresComponent;
import org.apache.camel.component.debezium.postgres.configuration.PostgresConnectorEmbeddedDebeziumConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.infra.postgres.services.PostgresLocalContainerService;
import org.apache.kafka.connect.data.Struct;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A change that the route did not process comes again, and a change that it did process does not (CAMEL-29146).
 */
class DebeziumPostgresNotProcessedEventIT {

    @RegisterExtension
    static final PostgresLocalContainerService SERVICE = createService();

    @TempDir
    Path dir;

    private final String table = "t" + UUID.randomUUID().toString().replace("-", "");
    private final Queue<String> attempts = new ConcurrentLinkedQueue<>();
    private final Queue<String> completed = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean fails = new AtomicBoolean(true);
    private CamelContext context;

    private static PostgresLocalContainerService createService() {
        PostgresLocalContainerService service = new PostgresLocalContainerService();
        PostgreSQLContainer container = service.getContainer();
        String[] command = container.getCommandParts();
        String[] logical = Arrays.copyOf(command, command.length + 2);
        logical[command.length] = "-c";
        logical[command.length + 1] = "wal_level=logical";
        container.setCommand(logical);
        return service;
    }

    @BeforeEach
    void createTable() throws Exception {
        execute("CREATE TABLE " + table + " (id SERIAL PRIMARY KEY, name VARCHAR(20))",
                "CREATE PUBLICATION pub_" + table + " FOR TABLE " + table);
    }

    @AfterEach
    void cleanup() throws Exception {
        if (context != null) {
            context.stop();
        }
        // the server frees the slot shortly after the connection of Debezium is closed
        await().atMost(30, TimeUnit.SECONDS).until(() -> !isSlotActive());
        execute("SELECT pg_drop_replication_slot(slot_name) FROM pg_replication_slots WHERE slot_name = 'slot_" + table + "'",
                "DROP PUBLICATION pub_" + table,
                "DROP TABLE " + table);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void aChangeInterruptedByTheStopComesAgain(boolean oneTransaction) throws Exception {
        start(-1, false, false);
        insert(oneTransaction);
        await().atMost(30, TimeUnit.SECONDS).until(() -> attempts.contains("bad"));
        context.stop();
        assertEquals(List.of("first"), List.copyOf(completed));

        fails.set(false);
        start(-1, false, false);
        awaitAllCompleted();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void breakOnFirstErrorGetsTheSameChangeAfterARestartOfTheRoute(boolean oneTransaction) throws Exception {
        start(0, true, false);
        insert(oneTransaction);
        await().atMost(30, TimeUnit.SECONDS).until(() -> attempts.contains("bad"));
        // the engine ends, and with it its connection to the database
        await().atMost(30, TimeUnit.SECONDS).until(() -> !isSlotActive());
        assertEquals(List.of("first", "bad"), List.copyOf(attempts));
        assertEquals(List.of("first"), List.copyOf(completed));
        context.stop();

        fails.set(false);
        start(0, true, false);
        awaitAllCompleted();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void breakOnFirstErrorWithRestartOnFailureTriesTheChangeAgain(boolean oneTransaction) throws Exception {
        start(0, true, true);
        insert(oneTransaction);
        await().atMost(60, TimeUnit.SECONDS).until(() -> attempts.stream().filter("bad"::equals).count() >= 3);
        assertEquals(List.of("first"), List.copyOf(completed));

        fails.set(false);
        awaitAllCompleted();
    }

    private void awaitAllCompleted() throws Exception {
        await().atMost(30, TimeUnit.SECONDS).until(() -> completed.contains("good"));
        // a change after them, to see that nothing came twice
        execute("INSERT INTO " + table + " (name) VALUES ('last')");
        await().atMost(30, TimeUnit.SECONDS).until(() -> completed.contains("last"));
        assertEquals(List.of("first", "bad", "good", "last"), List.copyOf(completed));
    }

    private void insert(boolean oneTransaction) throws Exception {
        if (oneTransaction) {
            execute("INSERT INTO " + table + " (name) VALUES ('first'), ('bad'), ('good')");
        } else {
            execute("INSERT INTO " + table + " (name) VALUES ('first')",
                    "INSERT INTO " + table + " (name) VALUES ('bad')",
                    "INSERT INTO " + table + " (name) VALUES ('good')");
        }
    }

    private void start(int maximumRedeliveries, boolean breakOnFirstError, boolean restartOnFailure) throws Exception {
        PostgresConnectorEmbeddedDebeziumConfiguration configuration = new PostgresConnectorEmbeddedDebeziumConfiguration();
        configuration.setName("not-processed");
        configuration.setTopicPrefix("not-processed");
        configuration.setDatabaseHostname(SERVICE.host());
        configuration.setDatabasePort(SERVICE.port());
        configuration.setDatabaseUser(SERVICE.userName());
        configuration.setDatabasePassword(SERVICE.password());
        configuration.setDatabaseDbname(SERVICE.getContainer().getDatabaseName());
        configuration.setPluginName("pgoutput");
        configuration.setSlotName("slot_" + table);
        configuration.setPublicationName("pub_" + table);
        configuration.setTableIncludeList("public." + table);
        configuration.setSnapshotMode("no_data");
        configuration.setOffsetStorageFileName(dir.resolve("offsets.dat").toString());
        configuration.setBreakOnFirstError(breakOnFirstError);
        configuration.setRestartOnFailure(restartOnFailure);
        configuration.setRestartDelay(500);

        context = new DefaultCamelContext();
        DebeziumPostgresComponent component = new DebeziumPostgresComponent();
        component.setConfiguration(configuration);
        context.addComponent("debezium-postgres", component);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(defaultErrorHandler().maximumRedeliveries(maximumRedeliveries).redeliveryDelay(1000));
                from("debezium-postgres:not-processed").routeId("changes")
                        .process(e -> {
                            String name = e.getMessage().getBody(Struct.class).getString("name");
                            attempts.add(name);
                            if ("bad".equals(name) && fails.get()) {
                                throw new IllegalStateException("Forced");
                            }
                            completed.add(name);
                        });
            }
        });
        context.start();
        // the changes before the connector reads from its slot are not sent
        await().atMost(30, TimeUnit.SECONDS).until(this::isSlotActive);
    }

    private boolean isSlotActive() throws SQLException {
        try (Connection connection = connect();
             Statement statement = connection.createStatement();
             ResultSet slot = statement.executeQuery(
                     "SELECT 1 FROM pg_replication_slots WHERE active AND slot_name = 'slot_" + table + "'")) {
            return slot.next();
        }
    }

    private void execute(String... sql) throws SQLException {
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            for (String s : sql) {
                statement.execute(s);
            }
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(SERVICE.getContainer().getJdbcUrl(), SERVICE.userName(), SERVICE.password());
    }
}
