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
package org.apache.camel.component.alibaba.eventbridge;

import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.aliyun.eventbridge.EventBridgeClient;
import com.aliyun.eventbridge.models.CloudEvent;
import com.aliyun.eventbridge.util.EventBuilder;
import com.google.gson.Gson;
import org.apache.camel.component.alibaba.eventbridge.constants.AlibabaEventBridgeConstants;
import org.apache.camel.component.alibaba.eventbridge.models.AllowedEventBus;
import org.apache.camel.component.alibaba.eventbridge.models.AllowedEventSource;
import org.apache.camel.component.alibaba.eventbridge.models.ClientConfigurations;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;

/**
 * Validates and constructs Alibaba Cloud {@link CloudEvent} instances from user-supplied payloads (Map, String, or
 * CloudEvent).
 * <p>
 * Supports multi-bus, source-scoped event validation:
 * <ul>
 * <li><b>Cloud Validation with Cache</b> ({@code validateEventSource=true} / {@code validateEventType=true}): verifies
 * bus existence, source registration, and source-scoped event type matching against Alibaba Cloud rules. It caches the
 * bus and its enabled rules in the {@link EventSourceCache} of the endpoint, for a TTL above 0.</li>
 * <li><b>Whitelist Validation</b> ({@code allowedEventBuses}): verifies that the event bus, source, and event type
 * strictly conform to the configured whitelist.</li>
 * <li><b>CloudEvents 1.0 spec validation</b> ({@code validateEventSpec=true}): checks that the {@code specversion} key
 * is 1.0 and that the {@code id} key is not blank.</li>
 * </ul>
 */
final class MapCloudEventValidator {

    private static final Gson GSON = new Gson();
    private static final String DEFAULT_SPECVERSION = "1.0";

    /**
     * The reserved CloudEvents core attribute names that the Alibaba SDK serializes from the dedicated
     * {@link CloudEvent} fields. An {@code extensions} entry using one of these names would be flattened over the
     * matching top-level attribute when the request is serialized. {@code data_base64} is included because the SDK
     * serializes the data as {@code data_base64} when the content type is not JSON.
     */
    private static final Set<String> RESERVED_ATTRIBUTE_NAMES = Set.of(
            "id", "source", "specversion", "type", "datacontenttype", "dataschema", "subject", "time", "data",
            "data_base64");

    /**
     * The cache for a producer whose endpoint has no cache, as after its stop. It stores nothing, as the validator
     * passes a TTL of 0 with it.
     */
    private static final EventSourceCache NO_CACHE = new EventSourceCache(0);

    private final EventSourceCache eventSourceCache;

    public MapCloudEventValidator(EventSourceCache eventSourceCache) {
        this.eventSourceCache = eventSourceCache;
    }

    public CloudEvent validateAndBuild(Map<?, ?> map, ClientConfigurations configuration, EventBridgeClient client) {
        if (map == null || map.isEmpty()) {
            throw new IllegalArgumentException("Event map cannot be null or empty");
        }

        String eventBusName
                = resolveString(getMapValue(map, AlibabaEventBridgeConstants.EVENT_BUS_NAME, null),
                        configuration.eventBusName());
        if (ObjectHelper.isEmpty(eventBusName)) {
            throw new IllegalArgumentException("Event bus name is required");
        }

        String source = resolveString(getMapValue(map, AlibabaEventBridgeConstants.EVENT_SOURCE, "source"),
                configuration.eventSource());
        if (ObjectHelper.isEmpty(source)) {
            throw new IllegalArgumentException("Event 'source' cannot be empty");
        }
        URI sourceUri;
        try {
            sourceUri = URI.create(source);
        } catch (Exception e) {
            throw new IllegalArgumentException("Event 'source' is not a valid URI: " + source, e);
        }

        String type = resolveString(getMapValue(map, AlibabaEventBridgeConstants.EVENT_TYPE, "type"),
                configuration.eventType());
        if (ObjectHelper.isEmpty(type)) {
            throw new IllegalArgumentException("Event 'type' cannot be empty");
        }

        if (configuration.validateEventSpec()) {
            validateSpecConstraints(map);
        }

        // the SDK builder writes the ASCII form of the source, so check the text that the event carries
        validateBusSourceAndType(eventBusName, sourceUri.toASCIIString(), type, configuration, client);

        EventBuilder builder = EventBuilder.builder()
                .withSource(sourceUri)
                .withType(type)
                .withAliyunEventBus(eventBusName);

        // the SDK client requires an id and generates none
        String id = resolveString(getMapValue(map, "id", null), null);
        builder.withId(ObjectHelper.isNotEmpty(id) ? id : UUID.randomUUID().toString());

        String subject = resolveString(getMapValue(map, AlibabaEventBridgeConstants.EVENT_SUBJECT, "subject"),
                configuration.eventSubject());
        if (ObjectHelper.isNotEmpty(subject)) {
            builder.withSubject(subject);
        }

        Date time = parseTime(getMapValue(map, "time", null));
        if (time != null) {
            builder.withTime(time);
        }

        Object dataValue = getMapValue(map, AlibabaEventBridgeConstants.EVENT_DATA, "data");
        String data = dataValue instanceof byte[] ? null : serializeData(dataValue);

        CloudEvent event = builder.build();

        String dataContentType = resolveString(getMapValue(map, "datacontenttype", null), null);
        if (ObjectHelper.isNotEmpty(dataContentType)) {
            event.setDatacontenttype(dataContentType);
        }
        if (dataValue != null) {
            // check the charset for every data value, also for a byte[] that goes out as it is
            Charset charset = toCharset(dataContentType);
            if (dataValue instanceof byte[] bytes) {
                event.setData(bytes);
            } else {
                // the SDK decodes JSON data in the charset of the content type, so encode the text in that charset
                event.setData(data.getBytes(charset));
            }
        }

        String dataSchema = resolveString(getMapValue(map, "dataschema", null), null);
        if (ObjectHelper.isNotEmpty(dataSchema)) {
            try {
                URI.create(dataSchema);
                event.setDataschema(dataSchema);
            } catch (Exception e) {
                throw new IllegalArgumentException("Event 'dataschema' is not a valid URI: " + dataSchema, e);
            }
        }

        return event;
    }

    public void validateCloudEvent(
            CloudEvent cloudEvent, ClientConfigurations configuration, EventBridgeClient client) {
        if (cloudEvent == null) {
            throw new IllegalArgumentException("CloudEvent cannot be null");
        }

        rejectReservedAttributeExtensions(cloudEvent);

        String eventBusName = extractEventBusName(cloudEvent);
        if (ObjectHelper.isEmpty(eventBusName)) {
            eventBusName = configuration.eventBusName();
        }
        if (ObjectHelper.isEmpty(eventBusName)) {
            throw new IllegalArgumentException("Event bus name is required");
        }

        String source = cloudEvent.getSource() != null ? cloudEvent.getSource() : configuration.eventSource();
        if (ObjectHelper.isEmpty(source)) {
            throw new IllegalArgumentException("Event 'source' cannot be empty");
        }

        String type = ObjectHelper.isNotEmpty(cloudEvent.getType())
                ? cloudEvent.getType() : configuration.eventType();
        if (ObjectHelper.isEmpty(type)) {
            throw new IllegalArgumentException("Event 'type' cannot be empty");
        }

        validateBusSourceAndType(eventBusName, source, type, configuration, client);

        applyResolvedAttributes(cloudEvent, eventBusName, source, type);
    }

    /**
     * Writes the resolved bus, source and type back onto the {@link CloudEvent} so the request that the SDK serializes
     * and sends carries exactly the values that were validated. For a {@code CloudEvent}-object body the producer sends
     * this same instance, and only the {@code aliyuneventbusname} extension carries the bus on the wire, so a bus, type
     * or source resolved from the endpoint options (or from an alternate bus-name extension) would otherwise be
     * validated but not sent. The {@code extensions} map is copied before it is changed, and the bus is written onto
     * the single {@code aliyuneventbusname} key the SDK serializes.
     */
    private static void applyResolvedAttributes(CloudEvent cloudEvent, String eventBusName, String source, String type) {
        cloudEvent.setSource(source);
        cloudEvent.setType(type);

        Map<String, Object> extensions = new LinkedHashMap<>();
        Map<String, ?> current = cloudEvent.getExtensions();
        if (current != null) {
            extensions.putAll(current);
        }
        extensions.remove("aliyunEventBus");
        extensions.remove("eventBusName");
        extensions.put("aliyuneventbusname", eventBusName);
        cloudEvent.setExtensions(extensions);
    }

    /**
     * When the body is a {@link CloudEvent} instance, the Alibaba SDK serializes the request by flattening every entry
     * of the {@code extensions} map up to a top-level attribute, overriding any dedicated attribute of the same name.
     * An extension whose name matches a reserved CloudEvents core attribute (for example {@code source} or
     * {@code type}) would therefore replace the value this validator checked, and the event would be published with a
     * different source or type than the one that was validated. Reject such an event so the value that is validated is
     * the value that is published.
     */
    private static void rejectReservedAttributeExtensions(CloudEvent cloudEvent) {
        Map<String, ?> extensions = cloudEvent.getExtensions();
        if (extensions == null || extensions.isEmpty()) {
            return;
        }
        for (String key : extensions.keySet()) {
            if (key != null && RESERVED_ATTRIBUTE_NAMES.contains(key.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException(
                        "CloudEvent extension '" + key
                                                   + "' collides with the reserved CloudEvent attribute of the same name;"
                                                   + " remove it from the event extensions");
            }
        }
    }

    private static String extractEventBusName(CloudEvent cloudEvent) {
        if (cloudEvent != null && cloudEvent.getExtensions() != null) {
            Object bus = cloudEvent.getExtensions().get("aliyuneventbusname");
            if (bus == null) {
                bus = cloudEvent.getExtensions().get("aliyunEventBus");
            }
            if (bus == null) {
                bus = cloudEvent.getExtensions().get("eventBusName");
            }
            if (bus != null) {
                return bus.toString();
            }
        }
        return null;
    }

    /**
     * Validates event bus, source, and event type against both Alibaba Cloud EventBridge (via {@link EventSourceCache})
     * and the configured {@link AllowedEventBus} whitelists.
     */
    public void validateBusSourceAndType(
            String eventBusName, String source, String type,
            ClientConfigurations configuration, EventBridgeClient client) {

        AllowedEventBus allowedBus = findAllowedBus(eventBusName, configuration.allowedEventBuses());

        if (client != null && (configuration.validateEventSource() || configuration.validateEventType())) {
            // without the cache of the endpoint, as after its stop, list the rules for this event and cache nothing
            EventSourceCache cache = eventSourceCache != null ? eventSourceCache : NO_CACHE;
            EventSourceCache.BusMetadata metadata = cache.validateAndUpdateCache(
                    eventBusName, allowedBus,
                    configuration.validateEventSource(),
                    configuration.validateEventType(),
                    eventSourceCache != null ? configuration.eventSourceCacheTtl() : 0,
                    client);

            if (configuration.validateEventSource() && !metadata.isKnownSource(source)) {
                throw new IllegalArgumentException(
                        String.format("Event source '%s' is not registered on event bus '%s' in Alibaba Cloud EventBridge",
                                source, eventBusName));
            }

            if (configuration.validateEventType() && !metadata.isKnownType(source, type)) {
                throw new IllegalArgumentException(
                        String.format(
                                "Event type '%s' is not valid for event source '%s' on event bus '%s' in Alibaba Cloud EventBridge",
                                type, source, eventBusName));
            }
        }

        if (configuration.allowedEventBuses() != null && !configuration.allowedEventBuses().isEmpty()) {
            if (allowedBus == null) {
                throw new IllegalArgumentException(
                        String.format("Event bus '%s' is not in the allowed event buses list: %s",
                                eventBusName, configuration.allowedEventBuses().keySet()));
            }

            if (!allowedBus.allowsSource(source)) {
                throw new IllegalArgumentException(
                        String.format("Event source '%s' is not in the allowed sources list for bus '%s'. Allowed: %s",
                                source, eventBusName, allowedBus.allowedSources().keySet()));
            }

            if (!allowedBus.allowsSourceAndType(source, type)) {
                AllowedEventSource sourceDef = allowedBus.allowedSources().get(source);
                throw new IllegalArgumentException(
                        String.format("Event type '%s' is not allowed for event source '%s' on bus '%s'. Allowed types: %s",
                                type, source, eventBusName, sourceDef != null ? sourceDef.allowedEventTypes() : "[]"));
            }
        }
    }

    private AllowedEventBus findAllowedBus(String eventBusName, Map<String, AllowedEventBus> allowedBuses) {
        if (allowedBuses == null || allowedBuses.isEmpty()) {
            return null;
        }
        if (eventBusName != null && allowedBuses.containsKey(eventBusName)) {
            return allowedBuses.get(eventBusName);
        }
        return allowedBuses.get("*");
    }

    private Object getMapValue(Map<?, ?> map, String primaryKey, String secondaryKey) {
        if (map == null) {
            return null;
        }
        Object val = map.get(primaryKey);
        // a blank text counts as not set, so that it does not hide the second key
        boolean blank = secondaryKey != null && val instanceof String text && text.isBlank();
        if (val != null && !blank) {
            return val;
        }
        return secondaryKey != null ? map.get(secondaryKey) : null;
    }

    private void validateSpecConstraints(Map<?, ?> map) {
        Object specversionObj = map.get("specversion");
        if (specversionObj != null) {
            String specversion = specversionObj.toString().trim();
            if (!DEFAULT_SPECVERSION.equals(specversion)) {
                throw new IllegalArgumentException(
                        "Invalid CloudEvent specversion: '" + specversion
                                                   + "'. Only '" + DEFAULT_SPECVERSION + "' is supported.");
            }
        }

        Object idObj = map.get("id");
        if (idObj != null && idObj.toString().trim().isEmpty()) {
            throw new IllegalArgumentException("Event 'id' cannot be blank when provided");
        }
    }

    private String resolveString(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String str = value.toString().trim();
        return str.isEmpty() ? fallback : str;
    }

    private Date parseTime(Object timeObj) {
        if (timeObj == null) {
            return null;
        }
        if (timeObj instanceof Date date) {
            return date;
        }
        if (timeObj instanceof Instant instant) {
            return Date.from(instant);
        }
        if (timeObj instanceof Number number) {
            return new Date(number.longValue());
        }
        if (timeObj instanceof String timeString) {
            try {
                Instant instant = Instant.from(DateTimeFormatter.ISO_DATE_TIME.parse(timeString));
                return Date.from(instant);
            } catch (DateTimeException e) {
                throw new IllegalArgumentException(
                        "Event 'time' must be in RFC 3339 / ISO-8601 format: " + timeString, e);
            }
        }
        throw new IllegalArgumentException(
                "Event 'time' must be a String, a Date, an Instant or a Number, but it is a "
                                           + timeObj.getClass().getName());
    }

    /**
     * The charset of the data: the charset of the content type, and UTF-8 without a content type or charset.
     */
    private static Charset toCharset(String contentType) {
        if (ObjectHelper.isEmpty(contentType)) {
            return StandardCharsets.UTF_8;
        }
        String name = IOHelper.getCharsetNameFromContentType(contentType);
        Charset charset;
        try {
            charset = Charset.forName(name);
        } catch (IllegalCharsetNameException | UnsupportedCharsetException e) {
            throw new IllegalArgumentException(
                    "Event 'datacontenttype' has a charset that Java does not support: " + name, e);
        }
        // some charsets, such as x-JISAutoDetect, only decode
        if (!charset.canEncode()) {
            throw new IllegalArgumentException("Event 'datacontenttype' has a charset that Java cannot encode: " + name);
        }
        return charset;
    }

    private String serializeData(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String stringValue) {
            return stringValue;
        }
        try {
            return GSON.toJson(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to serialize event data as JSON", e);
        }
    }
}
