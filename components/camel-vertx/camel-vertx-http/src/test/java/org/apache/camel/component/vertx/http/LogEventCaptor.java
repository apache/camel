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
package org.apache.camel.component.vertx.http;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * Captures the log events of one logger, to check what a test logs. Attach it before the test and detach it after.
 */
final class LogEventCaptor extends AbstractAppender {

    private final List<LogEvent> events = new CopyOnWriteArrayList<>();
    private final Logger logger;

    LogEventCaptor(Class<?> loggerClass) {
        // a unique name, as log4j adds and removes the appenders of a logger by name
        super("VertxHttpLogEventCaptor-" + UUID.randomUUID(), null, null, false, Property.EMPTY_ARRAY);
        this.logger = (Logger) LogManager.getLogger(loggerClass);
        start();
    }

    void attach() {
        logger.addAppender(this);
    }

    void detach() {
        logger.removeAppender(this);
    }

    @Override
    public void append(LogEvent event) {
        events.add(event.toImmutable());
    }

    /**
     * The WARN messages logged since the captor was attached that contain the given text, so that the messages of tests
     * that run at the same time in the same JVM are left out.
     */
    List<String> warnings(String containing) {
        return events.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(event -> event.getMessage().getFormattedMessage())
                .filter(message -> message.contains(containing))
                .toList();
    }
}
