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
package org.apache.camel.component.aws2.sns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.services.sns.model.MessageAttributeValue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Verifies that unconvertible message headers are logged at DEBUG without their values instead of WARN (CAMEL-28789).
 */
@ExtendWith(MockitoExtension.class)
class Sns2ProducerTranslateAttributesLogTest {

    @Mock
    private Exchange exchange;
    @Mock
    private Sns2Endpoint endpoint;

    @Test
    void unconvertibleHeadersAreLoggedAtDebugWithoutValues() {
        when(endpoint.getHeaderFilterStrategy()).thenReturn(new Sns2HeaderFilterStrategy());
        Sns2Producer producer = new Sns2Producer(endpoint);

        Map<String, Object> headers = new HashMap<>();
        headers.put("ok", "hello");
        headers.put("secretHeader", new Object() {
            @Override
            public String toString() {
                return "SENSITIVE-VALUE-123";
            }
        });
        headers.put("boolHeader", Boolean.TRUE);
        headers.put("emptyHeader", "");
        headers.put("nullHeader", null);

        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        Logger logger = context.getLogger(Sns2Producer.class.getName());
        Level previousLevel = logger.getLevel();
        List<LogEvent> events = Collections.synchronizedList(new ArrayList<>());
        AbstractAppender appender = new AbstractAppender(
                "Sns2TranslateAttributesCapture", null, PatternLayout.createDefaultLayout(), false, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                events.add(event.toImmutable());
            }
        };
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
        try {
            Map<String, MessageAttributeValue> attrs = producer.translateAttributes(headers, exchange);

            assertEquals(1, attrs.size());
            assertEquals("hello", attrs.get("ok").stringValue());

            List<LogEvent> warnOrHigher = events.stream()
                    .filter(event -> event.getLevel().isMoreSpecificThan(Level.WARN))
                    .toList();
            assertTrue(warnOrHigher.isEmpty(), () -> "Expected no WARN/ERROR logs, got: " + warnOrHigher);

            List<String> debugMessages = events.stream()
                    .filter(event -> event.getLevel().equals(Level.DEBUG))
                    .map(event -> event.getMessage().getFormattedMessage())
                    .toList();
            assertTrue(debugMessages.stream().anyMatch(msg -> msg.contains("secretHeader")));
            assertTrue(debugMessages.stream().anyMatch(msg -> msg.contains("boolHeader")));
            assertTrue(debugMessages.stream().anyMatch(msg -> msg.contains("emptyHeader")));
            // null values are already filtered out by DefaultHeaderFilterStrategy (allowNullValues=false)
            assertFalse(debugMessages.stream().anyMatch(msg -> msg.contains("nullHeader")));

            for (LogEvent event : events) {
                String message = event.getMessage().getFormattedMessage();
                assertFalse(message.contains("SENSITIVE-VALUE-123"), () -> "Log leaked header value: " + message);
            }
        } finally {
            logger.setLevel(previousLevel);
            logger.removeAppender(appender);
            appender.stop();
        }
    }
}
