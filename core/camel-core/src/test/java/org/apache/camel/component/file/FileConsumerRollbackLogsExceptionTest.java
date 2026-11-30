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
package org.apache.camel.component.file;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.log.ConsumingAppender;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rollback WARN of the file consumer says which exception caused the rollback, also when the error handler never
 * logged it (an exception from a doTry that no doCatch matches).
 */
// isolated: the test captures the log of GenericFileOnCompletion
@Isolated
class FileConsumerRollbackLogsExceptionTest extends ContextTestSupport {

    private static final String LOGGER = GenericFileOnCompletion.class.getName();

    private final List<LogEvent> warnings = new CopyOnWriteArrayList<>();

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @BeforeEach
    void captureWarnings() {
        // an appender added while log4j is still starting is lost
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        await().atMost(30, TimeUnit.SECONDS).until(ctx::isStarted);
        ConsumingAppender.newAppender(LOGGER, getClass().getSimpleName(), Level.WARN, event -> {
            if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                warnings.add(event.toImmutable());
            }
        });
    }

    @AfterEach
    void removeAppender() {
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        ctx.getConfiguration().removeLogger(LOGGER);
        ctx.updateLoggers();
    }

    @Test
    void rollbackWarnHasExceptionFromDoTryWithoutMatchingDoCatch() throws Exception {
        Files.writeString(testFile("a.txt"), "a");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(fileUri("?noop=true&initialDelay=0&delay=60000"))
                        .doTry()
                            .throwException(new IllegalStateException("boom inside doTry"))
                        .doCatch(IOException.class)
                            .log("caught io")
                        .end();
            }
        });
        context.start();

        LogEvent warning = awaitRollbackWarning();
        String message = warning.getMessage().getFormattedMessage();
        assertTrue(message.startsWith("Rollback file strategy: "), message);
        assertTrue(message.endsWith("a.txt] due to: java.lang.IllegalStateException: boom inside doTry"), message);
        // with the stack trace
        IllegalStateException thrown = assertInstanceOf(IllegalStateException.class, warning.getThrown());
        assertEquals("boom inside doTry", thrown.getMessage());
    }

    @Test
    void rollbackWarnHasNoStackTraceForIntendedRollback() throws Exception {
        Files.writeString(testFile("a.txt"), "a");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(fileUri("?noop=true&initialDelay=0&delay=60000"))
                        .rollback("not now");
            }
        });
        context.start();

        LogEvent warning = awaitRollbackWarning();
        String message = warning.getMessage().getFormattedMessage();
        assertTrue(message.contains("a.txt] due to: org.apache.camel.RollbackExchangeException: not now"), message);
        // an intended rollback: no stack trace
        assertNull(warning.getThrown());
    }

    private LogEvent awaitRollbackWarning() {
        await().atMost(20, TimeUnit.SECONDS).until(() -> warnings.stream()
                .anyMatch(e -> e.getMessage().getFormattedMessage().startsWith("Rollback file strategy")));
        return warnings.stream()
                .filter(e -> e.getMessage().getFormattedMessage().startsWith("Rollback file strategy"))
                .findFirst().orElseThrow();
    }
}
