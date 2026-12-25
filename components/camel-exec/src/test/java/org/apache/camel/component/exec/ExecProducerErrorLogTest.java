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
package org.apache.camel.component.exec;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that {@link ExecProducer} logs at ERROR only for an exit value that is not listed in exitValues, and tells when
 * the command timed out.
 */
class ExecProducerErrorLogTest extends CamelTestSupport {

    @BindToRegistry("exitOne")
    private final ExecCommandExecutor exitOne = command -> new ExecResult(command, null, null, 1);

    @BindToRegistry("timedOut")
    private final ExecCommandExecutor timedOut = command -> new ExecResult(command, null, null, 143, true);

    private final List<String> errors = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;
    private Logger logger;

    @BeforeEach
    void addAppender() {
        appender = new AbstractAppender("CaptureError", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.ERROR) {
                    errors.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        logger = (Logger) LogManager.getLogger(ExecProducer.class);
        logger.addAppender(appender);
    }

    @AfterEach
    void removeAppender() {
        logger.removeAppender(appender);
        appender.stop();
    }

    @Test
    void noErrorForAllowedExitValue() {
        template.sendBody("direct:allowed", "test");

        assertEquals(List.of(), errors);
    }

    @Test
    void errorForExitValueWithoutExitValues() {
        template.sendBody("direct:notChecked", "test");

        assertEquals(1, errors.size());
        assertTrue(errors.get(0).contains("returned exit value 1"), errors.get(0));
    }

    @Test
    void errorTellsTheCommandTimedOut() {
        template.sendBody("direct:timedOut", "test");

        assertEquals(1, errors.size());
        assertTrue(errors.get(0).contains("did not finish within the timeout of 1000 millis"), errors.get(0));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:allowed").to("exec:test?exitValues=0,1&commandExecutor=#exitOne");
                from("direct:notChecked").to("exec:test?commandExecutor=#exitOne");
                from("direct:timedOut").to("exec:test?timeout=1000&commandExecutor=#timedOut");
            }
        };
    }
}
