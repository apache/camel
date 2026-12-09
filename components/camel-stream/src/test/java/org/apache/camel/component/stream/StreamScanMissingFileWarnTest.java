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
package org.apache.camel.component.stream;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A scanned file that cannot be read when the consumer starts is not opened again without retry: the consumer logs a
 * WARN that says so, once, and none with retry.
 */
public class StreamScanMissingFileWarnTest extends CamelTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testWarnWithoutRetry() throws Exception {
        try (WarnCapture capture = new WarnCapture()) {
            startRoute("target/stream/missing/without-retry.txt", "");
            // the consumer thread opens the file after the start, so wait for the WARN
            await().atMost(10, TimeUnit.SECONDS).until(() -> !capture.events.isEmpty());
            context.stop();
            // without retry the file is opened only once, so there cannot be a second WARN
            assertEquals(1, capture.events.size(), capture.events.toString());
            assertTrue(capture.events.get(0).getMessage().getFormattedMessage().contains("retry"));
        }
    }

    @Test
    public void testNoWarnWithRetry() throws Exception {
        try (WarnCapture capture = new WarnCapture()) {
            startRoute("target/stream/missing/with-retry.txt", "&retry=true");
            // there is no event to wait for when the check passes, so let the consumer scan the missing file several
            // times (scanStreamDelay=50) before it stops: a WARN of any of these scans would fail the test
            await().pollDelay(500, TimeUnit.MILLISECONDS).atMost(5, TimeUnit.SECONDS).until(() -> true);
            context.stop();
            assertEquals(List.of(), capture.events);
        }
    }

    private void startRoute(String fileName, String options) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("stream:file?fileName=" + fileName + "&scanStream=true&scanStreamDelay=50" + options)
                        .to("mock:result");
            }
        });
        context.start();
    }

    /**
     * Captures the WARN events of the logger of the consumer while it is open.
     */
    private static final class WarnCapture extends AbstractAppender implements AutoCloseable {
        private final List<LogEvent> events = new CopyOnWriteArrayList<>();
        private final Logger logger = (Logger) LogManager.getLogger(StreamConsumer.class);

        WarnCapture() {
            super("WarnCapture-StreamConsumer", null, null, true, Property.EMPTY_ARRAY);
            // if test classes run in parallel in the same fork, log4j may still be starting: an appender attached
            // to the default configuration is lost when log4j reads log4j2.properties (CAMEL-27281), so attach it
            // once log4j has started
            LoggerContext logging = logger.getContext();
            await().atMost(30, TimeUnit.SECONDS).until(logging::isStarted);
            start();
            logger.addAppender(this);
            // addAppender creates a non-additive logger config, which would hide this logger from the root appenders
            logger.setAdditive(true);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel() == Level.WARN) {
                events.add(event.toImmutable());
            }
        }

        @Override
        public void close() {
            logger.removeAppender(this);
            stop();
        }
    }
}
