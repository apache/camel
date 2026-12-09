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
package org.apache.camel.support;

import java.io.File;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.WrappedFile;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Encodes the exchange that {@link KeyValueAggregationRepository} stores in a
 * {@link org.apache.camel.spi.KeyValueRepository} as JSON text, and decodes it back, without Java serialization.
 * <p>
 * Each value is a JSON object with its {@code type} and its {@code value}, so that it is read back with the Java type
 * it was stored with (a {@link Set} as a {@link LinkedHashSet}, another {@link Collection} as an {@link ArrayList}, a
 * {@link Map} as a {@link LinkedHashMap} and a subclass of {@link Date} as a {@link Date}). The body must be
 * {@code null}, a {@link String}, a {@code byte[]}, an {@link Integer}, {@link Long}, {@link Short}, {@link Byte},
 * {@link Double}, {@link Float}, {@link BigInteger} or {@link BigDecimal}, a {@link Boolean}, a {@link Character}, a
 * {@link Date}, or a {@link Collection} or a {@link Map} with {@link String} keys of these: another body fails the
 * exchange. A header, an exchange property or a variable is first filtered as {@link DefaultExchangeHolder} does (a
 * rejected value is skipped with a DEBUG log, as there); a value that passes the filter but has no JSON form is skipped
 * with a WARN (DEBUG for a key that starts with {@code Camel}, except the grouped exchanges of an aggregation
 * strategy). An exception is stored as its class name and message, and read back as a {@link RuntimeCamelException}.
 */
final class KeyValueExchangeCodec {

    static final int VERSION = 1;

    private static final Logger LOG = LoggerFactory.getLogger(KeyValueExchangeCodec.class);

    private static final String TYPE = "type";
    private static final String VALUE = "value";
    private static final String MESSAGE = "message";
    private static final String EXCEPTION = "exception";

    private KeyValueExchangeCodec() {
        // utility class
    }

    /**
     * Encodes the exchange as JSON text.
     *
     * @param  exchange                 the exchange
     * @param  allowSerializedHeaders   whether headers, properties and variables of other types than the standard ones
     *                                  are accepted by the filter of {@link DefaultExchangeHolder}; such a value is
     *                                  still skipped when it has no JSON form
     * @return                          the JSON text
     * @throws RuntimeExchangeException if the body is of a type that cannot be stored
     */
    static String encode(Exchange exchange, boolean allowSerializedHeaders) {
        Message message = exchange.getMessage();
        Object body = storableBody(exchange, message);

        JsonObject json = new JsonObject();
        json.put("version", VERSION);
        json.put("exchangeId", exchange.getExchangeId());
        if (body != null) {
            Object encoded = encodeValue(body);
            if (encoded == null) {
                throw new RuntimeExchangeException(
                        "The message body of type " + unsupportedType(body)
                                                   + " cannot be stored by KeyValueAggregationRepository: convert it to a"
                                                   + " String, byte[], number, boolean, char, date, collection or map"
                                                   + " with String keys, or use a MemoryKeyValueRepository",
                        exchange);
            }
            json.put("body", encoded);
        }
        putValues(exchange, json, "headers", message.getHeaders(), false, allowSerializedHeaders);
        putValues(exchange, json, "properties", exchange.getAllProperties(), true, allowSerializedHeaders);
        putValues(exchange, json, "variables", exchange.getVariables(), true, allowSerializedHeaders);
        if (exchange.getException() != null) {
            json.put(EXCEPTION, encodeException(exchange.getException()));
        }
        return json.toJson();
    }

    /**
     * Decodes an exchange from the JSON text written by {@link #encode(Exchange, boolean)}.
     *
     * @param  context               the Camel context of the new exchange
     * @param  text                  the JSON text
     * @param  key                   the key of the entry, for the message of the exception
     * @return                       the exchange
     * @throws IllegalStateException if the text is not an exchange written by this codec
     */
    static Exchange decode(CamelContext context, String text, String key) {
        JsonObject json;
        try {
            json = Jsoner.deserialize(text) instanceof JsonObject o ? o : null;
        } catch (DeserializationException e) {
            throw invalidEntry(key, e);
        }
        Object version = json != null ? json.get("version") : null;
        if (version == null) {
            throw invalidEntry(key, null);
        }
        if (!Integer.toString(VERSION).equals(version.toString())) {
            throw new IllegalStateException(
                    "The entry '" + key + "' is an exchange stored by KeyValueAggregationRepository in the format version "
                                            + version + ", which this version of Camel cannot read (it reads version "
                                            + VERSION + ")");
        }
        // only reading the stored values is guarded: an error while setting them on the exchange is not a bad entry
        String exchangeId;
        Object body;
        Map<String, Object> headers;
        Map<String, Object> properties;
        Map<String, Object> variables;
        Exception exception;
        try {
            exchangeId = json.getString("exchangeId");
            body = decodeValue(json.get("body"));
            headers = decodeValues(json.getMap("headers"));
            properties = decodeValues(json.getMap("properties"));
            variables = decodeValues(json.getMap("variables"));
            JsonObject storedException = json.getMap(EXCEPTION);
            exception = storedException != null ? decodeException(storedException) : null;
        } catch (ClassCastException | IllegalArgumentException | NullPointerException | IndexOutOfBoundsException e) {
            // also NumberFormatException, and an unknown type or invalid Base64 (IllegalArgumentException)
            throw invalidEntry(key, e);
        }
        Exchange exchange = new DefaultExchange(context);
        if (exchangeId != null) {
            exchange.setExchangeId(exchangeId);
        }
        exchange.getIn().setBody(body);
        headers.forEach(exchange.getIn()::setHeader);
        properties.forEach(exchange::setProperty);
        // the variables of the exchange itself: setVariable would send a name such as "global:x" to another repository
        exchange.getVariables().putAll(variables);
        exchange.setException(exception);
        return exchange;
    }

    private static Map<String, Object> decodeValues(JsonObject json) {
        Map<String, Object> answer = new LinkedHashMap<>();
        if (json != null) {
            json.forEach((name, value) -> answer.put(name, decodeValue(value)));
        }
        return answer;
    }

    private static Object storableBody(Exchange exchange, Message message) {
        Object body = message.getBody();
        if (body instanceof WrappedFile || body instanceof File) {
            throw new RuntimeExchangeException(
                    "The message body of type " + body.getClass().getName()
                                               + " cannot be stored by KeyValueAggregationRepository",
                    exchange);
        }
        try {
            // a stream can be read only once: store its text or bytes
            return KeyValueRepositoryHelper.toStorableBody(message);
        } catch (InvalidPayloadException e) {
            throw new RuntimeExchangeException("Cannot read the message body to store it", exchange, e);
        }
    }

    private static void putValues(
            Exchange exchange, JsonObject json, String name, Map<String, Object> values, boolean exchangeValues,
            boolean allowSerializedHeaders) {
        if (values == null || values.isEmpty()) {
            return;
        }
        JsonObject encoded = new JsonObject();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            Object valid = exchangeValues
                    ? DefaultExchangeHolder.getValidExchangePropertyValue(entry.getKey(), entry.getValue(),
                            allowSerializedHeaders)
                    : DefaultExchangeHolder.getValidHeaderValue(entry.getKey(), entry.getValue(), allowSerializedHeaders);
            if (valid == null) {
                failIfGroupedExchange(exchange, entry.getKey(), entry.getValue(), "is not accepted by the filter of"
                                                                                  + " DefaultExchangeHolder"
                                                                                  + " (see allowSerializedHeaders)");
                // rejected by the filter, logged at DEBUG as DefaultExchangeHolder does
                LOG.debug("Exchange {} containing key: {} of type: {} is not a valid type, it will be skipped"
                          + " (allowSerializedHeaders accepts more types).",
                        name, entry.getKey(), ObjectHelper.classCanonicalName(entry.getValue()));
                continue;
            }
            Object value = valid instanceof Throwable t ? encodeException(t) : encodeValue(valid);
            if (value != null) {
                encoded.put(entry.getKey(), value);
            } else {
                failIfGroupedExchange(exchange, entry.getKey(), valid, "has no JSON form");
                logSkipped(name, entry.getKey(), valid);
            }
        }
        if (!encoded.isEmpty()) {
            json.put(name, encoded);
        }
    }

    // the grouped exchanges of an aggregation strategy are the aggregate itself: skipping them loses the group
    private static void failIfGroupedExchange(Exchange exchange, String key, Object value, String reason) {
        if (ExchangePropertyKey.GROUPED_EXCHANGE.getName().equals(key)) {
            throw new RuntimeExchangeException(
                    "The exchange property " + key + " of type " + unsupportedType(value) + " " + reason
                                               + " and cannot be stored by KeyValueAggregationRepository: the group of the"
                                               + " aggregation strategy would be lost. Use a strategy that keeps the"
                                               + " aggregate in the message body, or use a MemoryKeyValueRepository",
                    exchange);
        }
    }

    // returns null when the value has no JSON form
    private static JsonObject encodeValue(Object value) {
        String type;
        Object encoded;
        if (value instanceof CharSequence) {
            type = "string";
            encoded = value.toString();
        } else if (value instanceof Boolean) {
            type = "boolean";
            encoded = value;
        } else if (value instanceof Integer) {
            type = "int";
            encoded = value.toString();
        } else if (value instanceof Long) {
            type = "long";
            encoded = value.toString();
        } else if (value instanceof Short) {
            type = "short";
            encoded = value.toString();
        } else if (value instanceof Byte) {
            type = "byte";
            encoded = value.toString();
        } else if (value instanceof Double) {
            type = "double";
            encoded = value.toString();
        } else if (value instanceof Float) {
            type = "float";
            encoded = value.toString();
        } else if (value instanceof BigInteger) {
            type = "biginteger";
            encoded = value.toString();
        } else if (value instanceof BigDecimal) {
            type = "bigdecimal";
            encoded = value.toString();
        } else if (value instanceof Character) {
            type = "char";
            encoded = value.toString();
        } else if (value instanceof Date date) {
            type = "date";
            encoded = Long.toString(date.getTime());
        } else if (value instanceof byte[] bytes) {
            type = "bytes";
            encoded = Base64.getEncoder().encodeToString(bytes);
        } else if (value instanceof Collection<?> collection) {
            JsonArray array = new JsonArray();
            type = value instanceof Set ? "set" : "list";
            for (Object element : collection) {
                if (element == null) {
                    array.add(null);
                    continue;
                }
                JsonObject encodedElement = encodeValue(element);
                if (encodedElement == null) {
                    return null;
                }
                array.add(encodedElement);
            }
            encoded = array;
        } else if (value instanceof Map<?, ?> map) {
            JsonObject object = new JsonObject();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String name)) {
                    return null;
                }
                if (entry.getValue() == null) {
                    object.put(name, null);
                    continue;
                }
                JsonObject encodedEntry = encodeValue(entry.getValue());
                if (encodedEntry == null) {
                    return null;
                }
                object.put(name, encodedEntry);
            }
            type = "map";
            encoded = object;
        } else {
            return null;
        }
        JsonObject answer = new JsonObject();
        answer.put(TYPE, type);
        answer.put(VALUE, encoded);
        return answer;
    }

    private static Object decodeValue(Object json) {
        if (json == null) {
            return null;
        }
        JsonObject object = (JsonObject) json;
        String type = object.getString(TYPE);
        Object value = object.get(VALUE);
        return switch (type) {
            case "string" -> value.toString();
            case "boolean" -> (Boolean) value;
            case "int" -> Integer.valueOf(value.toString());
            case "long" -> Long.valueOf(value.toString());
            case "short" -> Short.valueOf(value.toString());
            case "byte" -> Byte.valueOf(value.toString());
            case "double" -> Double.valueOf(value.toString());
            case "float" -> Float.valueOf(value.toString());
            case "biginteger" -> new BigInteger(value.toString());
            case "bigdecimal" -> new BigDecimal(value.toString());
            case "char" -> decodeChar(value.toString());
            case "date" -> new Date(Long.parseLong(value.toString()));
            case "bytes" -> Base64.getDecoder().decode(value.toString());
            case "list", "set" -> {
                Collection<Object> collection = "set".equals(type) ? new LinkedHashSet<>() : new ArrayList<>();
                for (Object element : (JsonArray) value) {
                    collection.add(decodeValue(element));
                }
                yield collection;
            }
            case "map" -> {
                Map<String, Object> map = new LinkedHashMap<>();
                ((JsonObject) value).forEach((name, element) -> map.put(name, decodeValue(element)));
                yield map;
            }
            case EXCEPTION -> decodeException((JsonObject) value);
            default -> throw new IllegalArgumentException("Unknown value type: " + type);
        };
    }

    private static char decodeChar(String value) {
        if (value.length() != 1) {
            throw new IllegalArgumentException("Invalid char value: " + value);
        }
        return value.charAt(0);
    }

    private static JsonObject encodeException(Throwable exception) {
        JsonObject value = new JsonObject();
        value.put(TYPE, exception.getClass().getName());
        value.put(MESSAGE, exception.getMessage());
        JsonObject answer = new JsonObject();
        answer.put(TYPE, EXCEPTION);
        answer.put(VALUE, value);
        return answer;
    }

    private static Exception decodeException(JsonObject json) {
        // the exception of the exchange is stored as an encoded value, an exception property as its value
        JsonObject value = EXCEPTION.equals(json.getString(TYPE)) ? json.getMap(VALUE) : json;
        String message = value.getString(MESSAGE);
        return new RuntimeCamelException(message != null ? value.getString(TYPE) + ": " + message : value.getString(TYPE));
    }

    private static String unsupportedType(Object value) {
        if (value instanceof Collection<?> collection) {
            for (Object element : collection) {
                if (element != null && encodeValue(element) == null) {
                    return (value instanceof List ? "List" : "Collection") + " containing " + unsupportedType(element);
                }
            }
        } else if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String)) {
                    return "Map with a key of type " + ObjectHelper.classCanonicalName(entry.getKey());
                }
                if (entry.getValue() != null && encodeValue(entry.getValue()) == null) {
                    return "Map containing " + unsupportedType(entry.getValue());
                }
            }
        }
        return ObjectHelper.classCanonicalName(value);
    }

    static IllegalStateException invalidEntry(String key, Exception cause) {
        return new IllegalStateException(
                "The entry '" + key + "' is not an exchange stored as JSON by KeyValueAggregationRepository: it was"
                                         + " probably written by an older version of Camel; clear the store as described"
                                         + " in the Camel 4.25 upgrade guide",
                cause);
    }

    private static void logSkipped(String type, String key, Object value) {
        // the grouped exchanges of an aggregation strategy are the aggregate itself: losing them must be visible
        if (StringHelper.startsWithIgnoreCase(key, "Camel") && !ExchangePropertyKey.GROUPED_EXCHANGE.getName().equals(key)) {
            LOG.debug("Exchange {} containing key: {} of type: {} cannot be stored as JSON, it will be skipped.",
                    type, key, unsupportedType(value));
        } else {
            LOG.warn("Exchange {} containing key: {} of type: {} cannot be stored as JSON, it will be skipped.",
                    type, key, unsupportedType(value));
        }
    }
}
