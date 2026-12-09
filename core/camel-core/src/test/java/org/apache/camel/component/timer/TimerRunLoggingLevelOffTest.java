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
package org.apache.camel.component.timer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.log.ConsumingAppender;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LoggerContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * runLoggingLevel=OFF turns off the lines that the timer task logs when it starts and completes, also when TRACE is
 * enabled for the consumer (CAMEL-27730). A null level, which only Java code can set, keeps the TRACE default.
 */
public class TimerRunLoggingLevelOffTest extends ContextTestSupport {

    private static final String LOGGER = TimerConsumer.class.getName();

    private final List<String> taskLines = new CopyOnWriteArrayList<>();
    private Appender appender;

    @BeforeEach
    public void captureTaskLines() {
        appender = ConsumingAppender.newAppender(LOGGER, getClass().getSimpleName(), Level.TRACE, event -> {
            String message = event.getMessage().getFormattedMessage();
            if (message.startsWith("Timer task ")) {
                taskLines.add(message);
            }
        });
    }

    @AfterEach
    public void removeAppender() {
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        ctx.getConfiguration().removeLogger(LOGGER);
        ctx.updateLoggers();
        appender.stop();
    }

    @Test
    public void testOffLogsNoTaskLines() throws Exception {
        getMockEndpoint("mock:result").expectedMessageCount(2);

        // started here, once the appender is in place
        context.getRouteController().startRoute("off");
        context.getRouteController().startRoute("trace");

        assertMockEndpointsSatisfied();
        // the TRACE route logs both lines, which shows that the capture works
        await().atMost(10, TimeUnit.SECONDS).until(() -> taskLinesOf("timer://runLoggingTrace").size() == 2);
        assertEquals(List.of(), taskLinesOf("timer://runLoggingOff"));
    }

    @Test
    public void testNullLogsAtTrace() throws Exception {
        context.getEndpoint("timer:runLoggingNull?delay=0&period=0", TimerEndpoint.class).setRunLoggingLevel(null);
        getMockEndpoint("mock:result").expectedMessageCount(1);

        context.getRouteController().startRoute("null");

        assertMockEndpointsSatisfied();
        await().atMost(10, TimeUnit.SECONDS).until(() -> taskLinesOf("timer://runLoggingNull").size() == 2);
        assertEquals("TRACE", ((TimerConsumer) context.getRoute("null").getConsumer()).getRunLoggingLevel());
    }

    private List<String> taskLinesOf(String timer) {
        return taskLines.stream().filter(line -> line.contains(timer)).toList();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("timer:runLoggingOff?delay=0&period=0&runLoggingLevel=OFF").routeId("off").autoStartup(false)
                        .to("mock:result");
                from("timer:runLoggingTrace?delay=0&period=0&runLoggingLevel=TRACE").routeId("trace").autoStartup(false)
                        .to("mock:result");
                from("timer:runLoggingNull?delay=0&period=0").routeId("null").autoStartup(false).to("mock:result");
            }
        };
    }
}
