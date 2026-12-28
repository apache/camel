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

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.TypeConverter;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;

public class DefaultMessagePropertiesConverter implements MessagePropertiesConverter {

    /** An earlier time is a delay in milliseconds, or a time in seconds, that was set by mistake. */
    private static final Instant EARLIEST_DELIVERY_TIME = Instant.parse("2000-01-01T00:00:00Z");

    private HeaderFilterStrategy headerFilterStrategy;

    public DefaultMessagePropertiesConverter() {
    }

    @Override
    public MessageProperties toMessageProperties(Exchange exchange) {
        MessageProperties answer = new MessageProperties();
        Message message = exchange.getMessage();

        MessageDeliveryMode deliveryMode = message.getHeader(SpringRabbitMQConstants.DELIVERY_MODE, MessageDeliveryMode.class);
        if (deliveryMode != null) {
            answer.setDeliveryMode(deliveryMode);
        }
        String type = message.getHeader(SpringRabbitMQConstants.TYPE, String.class);
        if (type != null) {
            answer.setType(type);
        }
        String contentType = message.getHeader(SpringRabbitMQConstants.CONTENT_TYPE, String.class);
        if (contentType != null) {
            answer.setContentType(contentType);
        }
        Long contentLength = message.getHeader(SpringRabbitMQConstants.CONTENT_LENGTH, Long.class);
        if (contentLength != null) {
            answer.setContentLength(contentLength);
        }
        String contentEncoding = message.getHeader(SpringRabbitMQConstants.CONTENT_ENCODING, String.class);
        if (contentEncoding != null) {
            answer.setContentEncoding(contentEncoding);
        }
        String messageId = message.getHeader(SpringRabbitMQConstants.MESSAGE_ID, String.class);
        if (messageId != null) {
            answer.setMessageId(messageId);
        }
        String correlationId = message.getHeader(SpringRabbitMQConstants.CORRELATION_ID, String.class);
        if (correlationId != null) {
            answer.setCorrelationId(correlationId);
        }
        String replyTo = message.getHeader(SpringRabbitMQConstants.REPLY_TO, String.class);
        if (replyTo != null) {
            answer.setReplyTo(replyTo);
        }
        String expiration = message.getHeader(SpringRabbitMQConstants.EXPIRATION, String.class);
        if (expiration != null) {
            answer.setExpiration(expiration);
        }
        Date timestamp = message.getHeader(SpringRabbitMQConstants.TIMESTAMP, Date.class);
        if (timestamp != null) {
            answer.setTimestamp(timestamp);
        }
        String userId = message.getHeader(SpringRabbitMQConstants.USER_ID, String.class);
        if (userId != null) {
            answer.setUserId(userId);
        }
        String appId = message.getHeader(SpringRabbitMQConstants.APP_ID, String.class);
        if (appId != null) {
            answer.setAppId(appId);
        }
        Integer priority = message.getHeader(SpringRabbitMQConstants.PRIORITY, Integer.class);
        if (priority != null) {
            answer.setPriority(priority);
        }
        String clusterId = message.getHeader(SpringRabbitMQConstants.CLUSTER_ID, String.class);
        if (clusterId != null) {
            answer.setClusterId(clusterId);
        }

        Set<Map.Entry<String, Object>> entries = message.getHeaders().entrySet();
        for (Map.Entry<String, Object> entry : entries) {
            String headerName = entry.getKey();
            Object headerValue = entry.getValue();
            // the delivery time is sent as another header, also when the filter strategy keeps the headers of Camel
            if (!SpringRabbitMQConstants.DELIVERY_TIME.equalsIgnoreCase(headerName)) {
                appendOutputHeader(answer, headerName, headerValue, exchange);
            }
        }

        // after the headers, as it wins over an x-opt-delivery-time header: a message that was consumed from RabbitMQ
        // still has the one it was delivered with
        Instant deliveryTime = toDeliveryTime(exchange);
        if (deliveryTime != null) {
            answer.setDeliveryTime(deliveryTime);
        }

        return answer;
    }

    @Override
    public Map<String, Object> fromMessageProperties(MessageProperties messageProperties, Exchange exchange) {
        Map<String, Object> answer = new HashMap<>();

        if (messageProperties != null) {
            Set<Map.Entry<String, Object>> entries = messageProperties.getHeaders().entrySet();
            for (Map.Entry<String, Object> entry : entries) {
                String headerName = entry.getKey();
                Object headerValue = entry.getValue();
                appendInputHeader(answer, headerName, headerValue, exchange);
            }

            if (messageProperties.getRedelivered() != null) {
                answer.put(SpringRabbitMQConstants.REDELIVERED, messageProperties.getRedelivered());
            }
            if (messageProperties.getDeliveryTag() > 0) {
                answer.put(SpringRabbitMQConstants.DELIVERY_TAG, messageProperties.getDeliveryTag());
            }
            if (messageProperties.getReceivedExchange() != null) {
                answer.put(SpringRabbitMQConstants.EXCHANGE_NAME, messageProperties.getReceivedExchange());
            }
            if (messageProperties.getReceivedRoutingKey() != null) {
                answer.put(SpringRabbitMQConstants.ROUTING_KEY, messageProperties.getReceivedRoutingKey());
            }
            if (messageProperties.getReceivedDeliveryMode() != null) {
                answer.put(SpringRabbitMQConstants.DELIVERY_MODE, messageProperties.getReceivedDeliveryMode());
            }
            if (messageProperties.getType() != null) {
                answer.put(SpringRabbitMQConstants.TYPE, messageProperties.getType());
            }
            if (messageProperties.getContentType() != null) {
                answer.put(SpringRabbitMQConstants.CONTENT_TYPE, messageProperties.getContentType());
            }
            if (messageProperties.getContentLength() > 0) {
                answer.put(SpringRabbitMQConstants.CONTENT_LENGTH, messageProperties.getContentLength());
            }
            if (messageProperties.getContentEncoding() != null) {
                answer.put(SpringRabbitMQConstants.CONTENT_ENCODING, messageProperties.getContentEncoding());
            }
            if (messageProperties.getMessageId() != null) {
                answer.put(SpringRabbitMQConstants.MESSAGE_ID, messageProperties.getMessageId());
            }
            if (messageProperties.getCorrelationId() != null) {
                answer.put(SpringRabbitMQConstants.CORRELATION_ID, messageProperties.getCorrelationId());
            }
            if (messageProperties.getReplyTo() != null) {
                answer.put(SpringRabbitMQConstants.REPLY_TO, messageProperties.getReplyTo());
            }
            if (messageProperties.getExpiration() != null) {
                answer.put(SpringRabbitMQConstants.EXPIRATION, messageProperties.getExpiration());
            }
            if (messageProperties.getTimestamp() != null) {
                answer.put(SpringRabbitMQConstants.TIMESTAMP, messageProperties.getTimestamp());
            }
            if (messageProperties.getReceivedUserId() != null) {
                answer.put(SpringRabbitMQConstants.USER_ID, messageProperties.getReceivedUserId());
            }
            if (messageProperties.getAppId() != null) {
                answer.put(SpringRabbitMQConstants.APP_ID, messageProperties.getAppId());
            }
            if (messageProperties.getPriority() != null) {
                answer.put(SpringRabbitMQConstants.PRIORITY, messageProperties.getPriority());
            }
            if (messageProperties.getClusterId() != null) {
                answer.put(SpringRabbitMQConstants.CLUSTER_ID, messageProperties.getClusterId());
            }
        }

        return answer;
    }

    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    /**
     * The time of the delivery time header, or null when the header is not set.
     *
     * @throws IllegalArgumentException when the value is not a time, or a time before the year 2000, as RabbitMQ would
     *                                  otherwise deliver the message at once
     */
    private static Instant toDeliveryTime(Exchange exchange) {
        Object value = exchange.getMessage().getHeader(SpringRabbitMQConstants.DELIVERY_TIME);
        if (value == null) {
            return null;
        }
        Instant answer = convertToInstant(exchange, value);
        if (answer == null) {
            throw new IllegalArgumentException(
                    String.format("Cannot convert the %s header to a time: %s (%s)", SpringRabbitMQConstants.DELIVERY_TIME,
                            value, value.getClass().getName()));
        }
        if (answer.isBefore(EARLIEST_DELIVERY_TIME)) {
            throw new IllegalArgumentException(
                    String.format("The %s header must be the time to deliver at, not a delay, and a number is the milliseconds"
                                  + " since the epoch, but is: %s (%s), which is the time %s",
                            SpringRabbitMQConstants.DELIVERY_TIME, value, value.getClass().getName(), answer));
        }
        return answer;
    }

    private static Instant convertToInstant(Exchange exchange, Object value) {
        // these types do not need a type converter, which can also read them in another way
        if (value instanceof Duration) {
            // a delay is not a time, but converts to a Long, which would be a time in 1970
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof ZonedDateTime zonedDateTime) {
            return zonedDateTime.toInstant();
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        if (value instanceof Date date) {
            // not toInstant, which a java.sql.Date does not support
            return Instant.ofEpochMilli(date.getTime());
        }

        TypeConverter converter = exchange.getContext().getTypeConverter();
        // a number first, as another converter can read it as seconds, such as the one of Jackson when it is enabled
        Long millis = converter.tryConvertTo(Long.class, exchange, value);
        if (millis != null) {
            return Instant.ofEpochMilli(millis);
        }
        Instant instant = converter.tryConvertTo(Instant.class, exchange, value);
        if (instant != null) {
            return instant;
        }
        // a String without seconds or with a zone id does not convert to an Instant
        ZonedDateTime zonedDateTime = converter.tryConvertTo(ZonedDateTime.class, exchange, value);
        if (zonedDateTime != null) {
            return zonedDateTime.toInstant();
        }
        Date date = converter.tryConvertTo(Date.class, exchange, value);
        return date != null ? Instant.ofEpochMilli(date.getTime()) : null;
    }

    private void appendOutputHeader(MessageProperties answer, String headerName, Object headerValue, Exchange ex) {
        if (shouldOutputHeader(headerName, headerValue, ex)) {
            answer.setHeader(headerName, headerValue);
        }
    }

    private void appendInputHeader(Map<String, Object> answer, String headerName, Object headerValue, Exchange ex) {
        if (shouldInputHeader(headerName, headerValue, ex)) {
            answer.put(headerName, headerValue);
        }
    }

    /**
     * Strategy to allow filtering of headers which are put on the RabbitMQ message
     */
    protected boolean shouldOutputHeader(String headerName, Object headerValue, Exchange exchange) {
        return headerFilterStrategy == null
                || !headerFilterStrategy.applyFilterToCamelHeaders(headerName, headerValue, exchange);
    }

    /**
     * Strategy to allow filtering from RabbitMQ message to Camel message
     */
    protected boolean shouldInputHeader(String headerName, Object headerValue, Exchange exchange) {
        return headerFilterStrategy == null
                || !headerFilterStrategy.applyFilterToExternalHeaders(headerName, headerValue, exchange);
    }
}
