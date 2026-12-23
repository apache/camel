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
package org.apache.camel.component.pg.replication.slot;

import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.component.pg.replication.slot.PgReplicationSlotConsumerReconnectTest.FakeServer;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;
import org.postgresql.replication.LogSequenceNumber;

import static org.apache.camel.component.pg.replication.slot.PgReplicationSlotConsumerReconnectTest.pollUntilReceived;
import static org.apache.camel.component.pg.replication.slot.PgReplicationSlotConsumerReconnectTest.startRoute;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The exchanges of the consumer. The JDBC objects are the mocks of {@link PgReplicationSlotConsumerReconnectTest}.
 */
class PgReplicationSlotConsumerTest {

    @Test
    void messagesWithTheSameLsnHaveTheirOwnExchangeId() throws Exception {
        FakeServer server = new FakeServer(new IllegalStateException("not used"));
        // test_decoding sends the BEGIN and the first change of a transaction with the same LSN
        server.sameLsn = LogSequenceNumber.valueOf("0/16B3748");
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            PgReplicationSlotConsumer consumer = startRoute(context, server);

            server.publish("BEGIN 750");
            server.publish("table public.account: INSERT: id[integer]:1");
            pollUntilReceived(consumer, server, 2);

            assertEquals(2, new HashSet<>(server.exchangeIds).size(),
                    "the exchange ids are not unique: " + server.exchangeIds);
            assertEquals(List.of("0/16B3748", "0/16B3748"), server.lsns, "the LSN header");
        }
    }

    @Test
    void theLsnOfTheMessageIsInAHeader() throws Exception {
        FakeServer server = new FakeServer(new IllegalStateException("not used"));
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            PgReplicationSlotConsumer consumer = startRoute(context, server);

            server.publish("first");
            server.publish("second");
            pollUntilReceived(consumer, server, 2);

            assertEquals(List.of("first", "second"), server.received);
            assertEquals(List.of("0/1", "0/2"), server.lsns, "the LSN header");
        }
    }

    @Test
    void statusIntervalZeroRoutesTheMessages() throws Exception {
        FakeServer server = new FakeServer(new IllegalStateException("not used"));
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            PgReplicationSlotConsumer consumer = startRoute(context, server, e -> e.setStatusInterval(0));

            server.publish("first");
            server.publish("second");
            pollUntilReceived(consumer, server, 2);

            assertEquals(List.of("first", "second"), server.received);
            assertEquals(List.of(), server.pollFailures, "the polls failed");
        }
    }

    @Test
    void existingSlotWithAnotherPluginLogsOneWarnAtStart() throws Exception {
        FakeServer server = new FakeServer(new IllegalStateException("not used"));
        server.slotPlugin = "wal2json";
        List<String> warnings = captureWarnings(() -> {
            try (DefaultCamelContext context = new DefaultCamelContext()) {
                PgReplicationSlotConsumer consumer = startRoute(context, server);
                server.publish("first");
                pollUntilReceived(consumer, server, 1);

                // the connection is lost: the reconnect does not log it again
                server.stop();
                server.start();
                server.publish("second");
                pollUntilReceived(consumer, server, 2);
                assertEquals(2, server.connections.size(), "the consumer did not connect again");
            }
        });

        assertEquals(List.of("The replication slot slot exists with the output plugin wal2json, not with the outputPlugin"
                             + " test_decoding of the endpoint. PostgreSQL decodes the changes with the plugin of the slot"
                             + " (wal2json)."),
                warnings);
    }

    @Test
    void existingSlotWithAnotherPluginLogsAWarnWithoutAutoCreateSlot() throws Exception {
        FakeServer server = new FakeServer(new IllegalStateException("not used"));
        server.slotPlugin = "pgoutput";
        List<String> warnings = captureWarnings(() -> {
            try (DefaultCamelContext context = new DefaultCamelContext()) {
                startRoute(context, server, e -> e.setAutoCreateSlot(false));
            }
        });

        assertEquals(1, warnings.size(), "the warnings: " + warnings);
    }

    @Test
    void existingSlotWithTheSamePluginLogsNoWarn() throws Exception {
        FakeServer server = new FakeServer(new IllegalStateException("not used"));
        List<String> warnings = captureWarnings(() -> {
            try (DefaultCamelContext context = new DefaultCamelContext()) {
                PgReplicationSlotConsumer consumer = startRoute(context, server);
                server.publish("first");
                pollUntilReceived(consumer, server, 1);
            }
        });

        assertEquals(List.of(), warnings);
    }

    /**
     * Runs the action and returns the WARN messages that the consumer logged meanwhile (on the thread of the action).
     */
    private static List<String> captureWarnings(ThrowingRunnable action) throws Exception {
        String name = PgReplicationSlotConsumer.class.getName();
        List<String> warnings = new CopyOnWriteArrayList<>();
        AbstractAppender appender = new AbstractAppender("warnings", null, null, false, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN) {
                    warnings.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        LoggerContext loggerContext = LoggerContext.getContext(false);
        Configuration config = loggerContext.getConfiguration();
        LoggerConfig loggerConfig = new LoggerConfig(name, Level.INFO, false);
        loggerConfig.addAppender(appender, Level.WARN, null);
        config.addLogger(name, loggerConfig);
        loggerContext.updateLoggers();
        try {
            action.run();
        } finally {
            config.removeLogger(name);
            loggerContext.updateLoggers();
            appender.stop();
        }
        return warnings;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
