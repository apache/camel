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
package org.apache.camel.component.springrabbit;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies ConnectionFactory checks and warnings for unknown arg prefixes on SpringRabbitMQEndpoint (CAMEL-28641).
 */
class SpringRabbitMQValidationTest extends CamelTestSupport {

    private final List<LogEvent> warnEvents = new CopyOnWriteArrayList<>();
    private Logger logger;
    private AbstractAppender appender;

    @BeforeEach
    void attachAppender() {
        logger = (Logger) LogManager.getLogger(SpringRabbitMQEndpoint.class);
        appender = new AbstractAppender("validationTest", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                    warnEvents.add(event.toImmutable());
                }
            }
        };
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        if (logger != null && appender != null) {
            logger.removeAppender(appender);
            appender.stop();
        }
        warnEvents.clear();
    }

    @Test
    void missingConnectionFactoryFailsWithClearMessage() {
        SpringRabbitMQEndpoint endpoint = context.getEndpoint("spring-rabbitmq:orders", SpringRabbitMQEndpoint.class);

        assertThatThrownBy(endpoint::createProducer)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("spring-rabbitmq://orders")
                .hasMessageContaining("connectionFactory")
                .hasMessageContaining("spring-rabbitmq component or endpoint")
                .hasMessageContaining("autowiring");
        assertThatThrownBy(() -> endpoint.createConsumer(exchange -> {
        }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("spring-rabbitmq://orders")
                .hasMessageContaining("connectionFactory")
                .hasMessageContaining("spring-rabbitmq component or endpoint")
                .hasMessageContaining("autowiring");
        assertThatThrownBy(endpoint::createPollingConsumer)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("spring-rabbitmq://orders")
                .hasMessageContaining("connectionFactory")
                .hasMessageContaining("spring-rabbitmq component or endpoint")
                .hasMessageContaining("autowiring");
        assertThatThrownBy(endpoint::createInOnlyTemplate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("spring-rabbitmq://orders")
                .hasMessageContaining("connectionFactory")
                .hasMessageContaining("spring-rabbitmq component or endpoint")
                .hasMessageContaining("autowiring");
        assertThatThrownBy(endpoint::createInOutTemplate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("spring-rabbitmq://orders")
                .hasMessageContaining("connectionFactory")
                .hasMessageContaining("spring-rabbitmq component or endpoint")
                .hasMessageContaining("autowiring");
        assertThatThrownBy(endpoint::createMessageListenerContainer)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("spring-rabbitmq://orders")
                .hasMessageContaining("connectionFactory")
                .hasMessageContaining("spring-rabbitmq component or endpoint")
                .hasMessageContaining("autowiring");
    }

    @Test
    void producerRouteWithoutConnectionFactoryFailsAtStart() throws Exception {
        try (CamelContext routeContext = new DefaultCamelContext()) {
            routeContext.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").to("spring-rabbitmq:orders");
                }
            });

            assertThatThrownBy(routeContext::start)
                    .hasRootCauseInstanceOf(IllegalArgumentException.class)
                    .rootCause()
                    .hasMessageContaining("spring-rabbitmq://orders")
                    .hasMessageContaining("connectionFactory")
                    .hasMessageContaining("spring-rabbitmq component or endpoint")
                    .hasMessageContaining("autowiring");
        }
    }

    @Test
    void unknownArgPrefixLogsWarningWithValidPrefixes() {
        context.getEndpoint("spring-rabbitmq:orders?arg.foo.bar=1", SpringRabbitMQEndpoint.class);

        assertThat(warnEvents)
                .hasSize(1)
                .first()
                .extracting(e -> e.getMessage().getFormattedMessage())
                .asString()
                .contains("'foo.bar'")
                .contains("arg.foo.bar")
                .contains("consumer.")
                .contains("exchange.")
                .contains("queue.")
                .contains("binding.")
                .contains("dlq.exchange.")
                .contains("dlq.queue.")
                .contains("dlq.binding.");
    }

    @Test
    void knownArgPrefixesAndDeadLetterArgsDoNotLogWarning() {
        context.getEndpoint("spring-rabbitmq:orders"
                            + "?arg.queue.x-message-ttl=1000"
                            + "&arg.consumer.x-priority=5"
                            + "&arg.dlq.queue.x-max-length=10"
                            + "&arg.x-dead-letter-exchange=dlx"
                            + "&arg.x-dead-letter-routing-key=dead",
                SpringRabbitMQEndpoint.class);

        assertThat(warnEvents).isEmpty();
    }
}
