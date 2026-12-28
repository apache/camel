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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.TypeConverterSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.amqp.core.MessageProperties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The delivery time header, which becomes the x-opt-delivery-time header of the RabbitMQ message.
 */
public class DefaultMessagePropertiesConverterDeliveryTimeTest {

    private static final String RAW_HEADER = "x-opt-delivery-time";
    private static final Instant TIME = Instant.parse("2026-12-24T18:00:00Z");
    private static final long MILLIS = TIME.toEpochMilli();

    private final DefaultMessagePropertiesConverter converter = new DefaultMessagePropertiesConverter();
    private DefaultCamelContext context;
    private Exchange exchange;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        context.start();
        exchange = new DefaultExchange(context);
        converter.setHeaderFilterStrategy(new SpringRabbitMQHeaderFilterStrategy());
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    static Stream<Object> times() {
        return Stream.of(
                TIME,
                Date.from(TIME),
                new java.sql.Date(MILLIS),
                ZonedDateTime.ofInstant(TIME, ZoneId.of("Europe/Paris")),
                OffsetDateTime.ofInstant(TIME, ZoneOffset.ofHours(-5)),
                MILLIS,
                String.valueOf(MILLIS),
                "2026-12-24T18:00:00Z",
                "2026-12-24T19:00:00+01:00",
                "2026-12-24T19:00+01:00",
                "2026-12-24T19:00:00+01:00[Europe/Paris]");
    }

    @ParameterizedTest
    @MethodSource("times")
    void deliveryTimeIsSentAsEpochMillis(Object value) {
        exchange.getMessage().setHeader(SpringRabbitMQConstants.DELIVERY_TIME, value);

        MessageProperties properties = converter.toMessageProperties(exchange);

        // RabbitMQ ignores a value that is not a Long, and the header of Camel is not sent
        assertEquals(Map.of(RAW_HEADER, MILLIS), properties.getHeaders());
        assertEquals(TIME, properties.getDeliveryTime());
    }

    static Stream<Object> numbers() {
        return Stream.of(MILLIS, String.valueOf(MILLIS), String.valueOf(MILLIS).getBytes(StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @MethodSource("numbers")
    void numberIsAlwaysMillis(Object value) {
        // the type converter of Jackson, when it is enabled, reads a number as seconds
        context.getTypeConverterRegistry().addFallbackTypeConverter(new TypeConverterSupport() {
            @Override
            public <T> T convertTo(Class<T> type, Exchange exchange, Object value) {
                return type == Instant.class ? type.cast(Instant.ofEpochSecond(MILLIS)) : null;
            }
        }, false);
        assertEquals(Instant.ofEpochSecond(MILLIS), context.getTypeConverter().convertTo(Instant.class, MILLIS));
        exchange.getMessage().setHeader(SpringRabbitMQConstants.DELIVERY_TIME, value);

        assertEquals(TIME, converter.toMessageProperties(exchange).getDeliveryTime());
    }

    static Stream<Object> notTimes() {
        return Stream.of(
                "tomorrow",
                "",
                // no offset, so not a point in time
                "2026-12-24T18:00:00",
                LocalDateTime.of(2026, 12, 24, 18, 0),
                // a delay is not a time
                Duration.ofMinutes(15),
                "15m",
                new Object());
    }

    @ParameterizedTest
    @MethodSource("notTimes")
    void valueThatIsNotATimeFails(Object value) {
        exchange.getMessage().setHeader(SpringRabbitMQConstants.DELIVERY_TIME, value);

        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> converter.toMessageProperties(exchange));
        assertTrue(e.getMessage().contains(SpringRabbitMQConstants.DELIVERY_TIME), e.getMessage());
        assertTrue(e.getMessage().contains(value.getClass().getName()), e.getMessage());
    }

    static Stream<Object> tooEarly() {
        return Stream.of(
                // a delay in milliseconds
                15_000,
                15_000L,
                "900000",
                new Date(15_000),
                // a time in seconds
                TIME.getEpochSecond(),
                Instant.EPOCH,
                Instant.parse("1999-12-31T23:59:59.999Z"));
    }

    @ParameterizedTest
    @MethodSource("tooEarly")
    void timeBeforeTheYear2000Fails(Object value) {
        exchange.getMessage().setHeader(SpringRabbitMQConstants.DELIVERY_TIME, value);

        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> converter.toMessageProperties(exchange));
        assertTrue(e.getMessage().contains(SpringRabbitMQConstants.DELIVERY_TIME), e.getMessage());
        assertTrue(e.getMessage().contains("not a delay"), e.getMessage());
    }

    @Test
    void timeThatHasPassedIsSent() {
        Instant earliest = Instant.parse("2000-01-01T00:00:00Z");
        exchange.getMessage().setHeader(SpringRabbitMQConstants.DELIVERY_TIME, earliest);

        assertEquals(earliest, converter.toMessageProperties(exchange).getDeliveryTime());
    }

    @Test
    void deliveryTimeWinsOverRawHeader() {
        exchange.getMessage().setHeader(RAW_HEADER, 1L);
        exchange.getMessage().setHeader(SpringRabbitMQConstants.DELIVERY_TIME, TIME);

        assertEquals(Map.of(RAW_HEADER, MILLIS), converter.toMessageProperties(exchange).getHeaders());
    }

    @Test
    void deliveryTimeIsNotSentAsCamelHeaderWithoutFilter() {
        converter.setHeaderFilterStrategy(null);
        exchange.getMessage().setHeader(SpringRabbitMQConstants.DELIVERY_TIME, TIME);

        assertEquals(Map.of(RAW_HEADER, MILLIS), converter.toMessageProperties(exchange).getHeaders());
    }

    @Test
    void rawHeaderIsSentAsIs() {
        exchange.getMessage().setHeader(RAW_HEADER, MILLIS);

        assertEquals(Map.of(RAW_HEADER, MILLIS), converter.toMessageProperties(exchange).getHeaders());
    }

    @Test
    void noDeliveryTime() {
        exchange.getMessage().setHeader(SpringRabbitMQConstants.DELIVERY_TIME, null);

        assertTrue(converter.toMessageProperties(exchange).getHeaders().isEmpty());
    }

    @Test
    void consumedMessageHasOnlyTheRawHeader() {
        MessageProperties received = new MessageProperties();
        received.setDeliveryTime(TIME);

        Map<String, Object> headers = converter.fromMessageProperties(received, exchange);

        // the time has passed: a route that sends the message again can replace it with either header
        assertEquals(MILLIS, headers.get(RAW_HEADER));
        assertFalse(headers.containsKey(SpringRabbitMQConstants.DELIVERY_TIME));
    }
}
