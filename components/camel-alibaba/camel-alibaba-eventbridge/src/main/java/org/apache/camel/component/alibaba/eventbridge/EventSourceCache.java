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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.aliyun.eventbridge.EventBridgeClient;
import com.aliyun.eventbridge.models.EventBusEntry;
import com.aliyun.eventbridge.models.EventRuleDTO;
import com.aliyun.eventbridge.models.ListEventBusesRequest;
import com.aliyun.eventbridge.models.ListEventBusesResponse;
import com.aliyun.eventbridge.models.ListRulesRequest;
import com.aliyun.eventbridge.models.ListRulesResponse;
import com.aliyun.eventbridge.util.CommonStatus;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.apache.camel.component.alibaba.eventbridge.models.AllowedEventBus;
import org.apache.camel.component.alibaba.eventbridge.models.AllowedEventSource;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * TTL-based in-memory cache of the Alibaba Cloud EventBridge event buses and of their enabled rules.
 * <p>
 * The producer checks each message in two steps:
 * <ol>
 * <li>On a cache miss, list the bus and its rules ({@code listEventBuses} and {@code listRules}). Cache that the bus
 * exists and its enabled rules for the TTL. A TTL of 0 or less caches nothing.</li>
 * <li>Check the configured event sources and event types against these rules, then the source and the type of the
 * event. The cache keeps no result of a check.</li>
 * </ol>
 * A rule matches on the keys {@code source} and {@code type}, as the page on event patterns of EventBridge describes.
 */
final class EventSourceCache {

    private static final Logger LOG = LoggerFactory.getLogger(EventSourceCache.class);
    private static final Gson GSON = new Gson();
    private static final JsonPrimitive JSON_TRUE = new JsonPrimitive(true);
    private static final int PAGE_LIMIT = 100;

    /**
     * The values of the keys {@code source} and {@code type} in the filter pattern of an enabled rule. A null value
     * means that the pattern has no such key, so it matches every source or type.
     */
    public record Rule(JsonElement source, JsonElement type) {

        boolean matchesSource(String eventSource) {
            return source == null || matchesValue(source, eventSource);
        }

        boolean matchesType(String eventType) {
            return type == null || matchesValue(type, eventType);
        }
    }

    /**
     * Java 16 record holding the cached bus metadata: whether the bus exists, and its enabled rules.
     */
    public record BusMetadata(boolean exists, List<Rule> rules) {

        public BusMetadata {
            rules = rules == null ? Collections.emptyList() : List.copyOf(rules);
        }

        public boolean isKnownSource(String source) {
            if (source == null || !exists) {
                return false;
            }
            String trimmed = source.trim();
            return rules.stream().anyMatch(rule -> rule.matchesSource(trimmed));
        }

        public boolean isKnownType(String source, String eventType) {
            if (eventType == null || !exists) {
                return false;
            }
            String trimmedSource = source != null ? source.trim() : null;
            String trimmedType = eventType.trim();
            return rules.stream().anyMatch(rule -> rule.matchesSource(trimmedSource) && rule.matchesType(trimmedType));
        }

        public String knownSourcesDescription() {
            Set<String> values = new LinkedHashSet<>();
            for (Rule rule : rules) {
                addValues(rule.source(), values);
            }
            return values.toString();
        }

        public String knownTypesDescription(String source) {
            String trimmed = source != null ? source.trim() : null;
            Set<String> values = new LinkedHashSet<>();
            for (Rule rule : rules) {
                if (rule.matchesSource(trimmed)) {
                    addValues(rule.type(), values);
                }
            }
            return values.toString();
        }

        /**
         * Adds the values of a key as the rule writes them, in JSON.
         */
        private static void addValues(JsonElement value, Set<String> values) {
            if (value != null && value.isJsonArray()) {
                value.getAsJsonArray().forEach(element -> values.add(element.toString()));
            } else if (value != null) {
                values.add(value.toString());
            }
        }
    }

    /**
     * Java 16 record representing a TTL-aware cache entry.
     */
    public record CacheEntry<T>(T value, long expiryTime) {
        public boolean isExpired(long now) {
            return now >= expiryTime;
        }
    }

    private final Map<String, CacheEntry<BusMetadata>> cache = new ConcurrentHashMap<>();
    private final long ttlMillis;

    EventSourceCache(long ttlMillis) {
        this.ttlMillis = ttlMillis;
    }

    /**
     * Validates the given {@code eventBusName} and any configured {@link AllowedEventBus} definitions against Alibaba
     * Cloud. On a cache miss, it lists the bus and its enabled rules, and caches them for a TTL above 0. It then runs
     * the checks, so a failed check leaves them in the cache.
     *
     * @param  eventBusName       the target event bus name
     * @param  allowedBus         the configured whitelist rules for this bus, or {@code null}
     * @param  validateSource     whether to validate event source existence against Alibaba Cloud
     * @param  validateType       whether to validate event types against Alibaba Cloud rule filter patterns
     * @param  effectiveTtlMillis the effective TTL in milliseconds for caching the bus and its enabled rules
     * @param  client             the EventBridge client instance; if {@code null}, validation is bypassed
     * @return                    the {@link BusMetadata} of the bus
     */
    BusMetadata validateAndUpdateCache(
            String eventBusName, AllowedEventBus allowedBus,
            boolean validateSource, boolean validateType, long effectiveTtlMillis, EventBridgeClient client) {
        if (client == null || ObjectHelper.isEmpty(eventBusName)) {
            return new BusMetadata(true, Collections.emptyList());
        }

        long now = System.currentTimeMillis();
        CacheEntry<BusMetadata> entry = cache.get(eventBusName);
        BusMetadata metadata;
        if (entry != null && !entry.isExpired(now)) {
            metadata = entry.value();
        } else {
            boolean busExists = fetchEventBusExists(eventBusName, client);
            if (!busExists) {
                throw new IllegalArgumentException(
                        String.format("Event bus '%s' does not exist in Alibaba Cloud EventBridge", eventBusName));
            }

            metadata = fetchCloudRules(eventBusName, client);
            if (effectiveTtlMillis > 0) {
                cache.put(eventBusName, new CacheEntry<>(metadata, now + effectiveTtlMillis));
            }
        }

        if (validateSource && allowedBus != null && !allowedBus.allowedSources().isEmpty()) {
            for (String source : allowedBus.allowedSources().keySet()) {
                if (!metadata.isKnownSource(source)) {
                    throw new IllegalArgumentException(
                            String.format(
                                    "Event source '%s' is not registered in Alibaba Cloud rules for event bus '%s'. Known sources: %s",
                                    source, eventBusName, metadata.knownSourcesDescription()));
                }
            }
        }

        if (validateType && allowedBus != null && !allowedBus.allowedSources().isEmpty()) {
            for (Map.Entry<String, AllowedEventSource> sourceEntry : allowedBus.allowedSources().entrySet()) {
                String source = sourceEntry.getKey();
                Set<String> allowedTypes = sourceEntry.getValue().allowedEventTypes();
                if (allowedTypes != null && !allowedTypes.isEmpty()) {
                    for (String type : allowedTypes) {
                        if (!metadata.isKnownType(source, type)) {
                            throw new IllegalArgumentException(
                                    String.format(
                                            "Event type '%s' is not registered in Alibaba Cloud rules for source '%s' on bus '%s'. Allowed in Cloud: %s",
                                            type, source, eventBusName, metadata.knownTypesDescription(source)));
                        }
                    }
                }
            }
        }

        return metadata;
    }

    BusMetadata validateAndUpdateCache(
            String eventBusName, AllowedEventBus allowedBus,
            boolean validateSource, boolean validateType, EventBridgeClient client) {
        return validateAndUpdateCache(eventBusName, allowedBus, validateSource, validateType, this.ttlMillis, client);
    }

    /**
     * Checks if the event bus is known to exist.
     */
    boolean isKnownEventBus(String eventBusName, long effectiveTtlMillis, EventBridgeClient client) {
        if (client == null || ObjectHelper.isEmpty(eventBusName)) {
            return true;
        }
        long now = System.currentTimeMillis();
        CacheEntry<BusMetadata> entry = cache.get(eventBusName);
        if (entry != null && !entry.isExpired(now)) {
            return entry.value().exists();
        }
        return fetchEventBusExists(eventBusName, client);
    }

    boolean isKnownEventBus(String eventBusName, EventBridgeClient client) {
        return isKnownEventBus(eventBusName, this.ttlMillis, client);
    }

    /**
     * Checks if the event source is registered for the given bus.
     */
    boolean isKnownEventSource(String eventBusName, String eventSource, long effectiveTtlMillis, EventBridgeClient client) {
        if (client == null || ObjectHelper.isEmpty(eventBusName) || ObjectHelper.isEmpty(eventSource)) {
            return true;
        }
        BusMetadata metadata = validateAndUpdateCache(eventBusName, null, false, false, effectiveTtlMillis, client);
        return metadata.isKnownSource(eventSource);
    }

    boolean isKnownEventSource(String eventBusName, String eventSource, EventBridgeClient client) {
        return isKnownEventSource(eventBusName, eventSource, this.ttlMillis, client);
    }

    /**
     * Checks if the event type is valid for the given event source on the bus.
     */
    boolean isKnownEventType(
            String eventBusName, String eventSource, String eventType, long effectiveTtlMillis, EventBridgeClient client) {
        if (client == null || ObjectHelper.isEmpty(eventBusName) || ObjectHelper.isEmpty(eventType)) {
            return true;
        }
        BusMetadata metadata = validateAndUpdateCache(eventBusName, null, false, false, effectiveTtlMillis, client);
        return metadata.isKnownType(eventSource, eventType);
    }

    boolean isKnownEventType(String eventBusName, String eventSource, String eventType, EventBridgeClient client) {
        return isKnownEventType(eventBusName, eventSource, eventType, this.ttlMillis, client);
    }

    /**
     * Fetches whether the event bus exists via {@code listEventBuses}.
     */
    boolean fetchEventBusExists(String eventBusName, EventBridgeClient client) {
        try {
            String nextToken = null;
            do {
                ListEventBusesRequest request = new ListEventBusesRequest()
                        .setNamePrefix(eventBusName)
                        .setLimit(PAGE_LIMIT);
                if (nextToken != null) {
                    request.setNextToken(nextToken);
                }

                ListEventBusesResponse response = client.listEventBuses(request);
                List<EventBusEntry> buses = response != null ? response.getEventBuses() : null;
                if (buses != null) {
                    for (EventBusEntry bus : buses) {
                        if (eventBusName.equals(bus.getEventBusName())) {
                            return true;
                        }
                    }
                }
                nextToken = response != null ? response.getNextToken() : null;
            } while (nextToken != null && !nextToken.isEmpty());

        } catch (Exception e) {
            LOG.error("Failed to verify event bus '{}' existence via Alibaba Cloud EventBridge API: {}",
                    eventBusName, e.getMessage(), e);
            throw new IllegalArgumentException(
                    String.format("Failed to verify event bus '%s' existence via Alibaba Cloud EventBridge API: %s",
                            eventBusName, AlibabaEventBridgeUtils.toErrorMessage("listEventBuses", e)),
                    e);
        }
        return false;
    }

    /**
     * Fetches all rules on the bus, and keeps the keys source and type of each enabled rule's filter pattern.
     */
    BusMetadata fetchCloudRules(String eventBusName, EventBridgeClient client) {
        List<Rule> rules = new ArrayList<>();
        try {
            String nextToken = null;
            do {
                ListRulesRequest request = new ListRulesRequest()
                        .setEventBusName(eventBusName)
                        .setLimit(PAGE_LIMIT);
                if (nextToken != null) {
                    request.setNextToken(nextToken);
                }

                ListRulesResponse response = client.listRules(request);
                if (response != null && response.getRules() != null) {
                    for (EventRuleDTO rule : response.getRules()) {
                        // a disabled rule routes no event
                        if (CommonStatus.valueOfName(rule.getStatus()) != CommonStatus.DISABLE) {
                            parseFilterPattern(rule.getFilterPattern(), rules);
                        }
                    }
                }
                nextToken = response != null ? response.getNextToken() : null;
            } while (nextToken != null && !nextToken.isEmpty());

        } catch (Exception e) {
            LOG.error("Failed to query rules for event bus '{}' via Alibaba Cloud EventBridge API: {}",
                    eventBusName, e.getMessage(), e);
            throw new IllegalArgumentException(
                    String.format("Failed to query rules for event bus '%s' via Alibaba Cloud EventBridge API: %s",
                            eventBusName, AlibabaEventBridgeUtils.toErrorMessage("listRules", e)),
                    e);
        }
        return new BusMetadata(true, rules);
    }

    /**
     * Parses an Alibaba Cloud EventBridge rule filter pattern JSON string, and adds its keys source and type to the
     * rules. It ignores a filter pattern that is no JSON object.
     */
    static void parseFilterPattern(String filterPatternJson, List<Rule> rules) {
        if (ObjectHelper.isEmpty(filterPatternJson)) {
            return;
        }
        try {
            JsonElement root = GSON.fromJson(filterPatternJson, JsonElement.class);
            if (root.isJsonObject()) {
                JsonObject obj = root.getAsJsonObject();
                rules.add(new Rule(obj.get("source"), obj.get("type")));
            } else {
                LOG.debug("Could not parse rule filterPattern JSON '{}': {}", filterPatternJson, "not a JSON object");
            }
        } catch (Exception e) {
            LOG.debug("Could not parse rule filterPattern JSON '{}': {}", filterPatternJson, e.getMessage());
        }
    }

    /**
     * Whether the value of a key in a filter pattern matches a source or a type. The value is an array of alternatives,
     * and one match is enough. A text, a number or a boolean outside an array is an exact value.
     */
    private static boolean matchesValue(JsonElement value, String text) {
        if (text == null) {
            return false;
        }
        if (value.isJsonArray()) {
            for (JsonElement element : value.getAsJsonArray()) {
                if (matchesElement(element, text)) {
                    return true;
                }
            }
            return false;
        }
        // null and an object outside an array never match
        return value.isJsonPrimitive() && value.getAsString().equals(text);
    }

    /**
     * Whether an element of the array matches, as the page on event patterns of EventBridge describes. An element that
     * the page does not describe never matches, so the check fails closed.
     */
    private static boolean matchesElement(JsonElement element, String text) {
        if (element.isJsonPrimitive()) {
            return element.getAsString().equals(text);
        }
        if (!element.isJsonObject() || element.getAsJsonObject().size() != 1) {
            // null, a nested array, an empty object and an object with more than one key
            return false;
        }
        Map.Entry<String, JsonElement> operator = element.getAsJsonObject().entrySet().iterator().next();
        JsonElement operand = operator.getValue();
        return switch (operator.getKey()) {
            case "prefix" -> isText(operand) && text.startsWith(operand.getAsString());
            case "suffix" -> isText(operand) && text.endsWith(operand.getAsString());
            case "contains" -> isText(operand) && text.contains(operand.getAsString());
            case "anything-but" -> matchesAnythingBut(operand, text);
            // an event that the producer sends always has a source and a type
            case "exists" -> JSON_TRUE.equals(operand);
            case "cidr" -> isText(operand) && isInCidrBlock(text, operand.getAsString());
            // numeric compares numbers, and the page describes no other operator
            default -> false;
        };
    }

    /**
     * Whether the text differs from each text or number that anything-but excludes. With {@code {"prefix": text}},
     * whether the text does not start with that prefix. An empty array or a value of another kind never matches.
     */
    private static boolean matchesAnythingBut(JsonElement operand, String text) {
        if (operand.isJsonArray()) {
            JsonArray excluded = operand.getAsJsonArray();
            for (JsonElement value : excluded) {
                if (!isTextOrNumber(value) || value.getAsString().equals(text)) {
                    return false;
                }
            }
            // the page describes no empty set, so the check fails closed
            return !excluded.isEmpty();
        }
        if (operand.isJsonObject()) {
            JsonObject object = operand.getAsJsonObject();
            JsonElement prefix = object.get("prefix");
            return object.size() == 1 && isText(prefix) && !text.startsWith(prefix.getAsString());
        }
        return isTextOrNumber(operand) && !operand.getAsString().equals(text);
    }

    private static boolean isText(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
    }

    private static boolean isTextOrNumber(JsonElement element) {
        return element.isJsonPrimitive() && !element.getAsJsonPrimitive().isBoolean();
    }

    /**
     * Whether the text is an IPv4 address inside the CIDR block, such as {@code 10.0.0.0/24}.
     */
    private static boolean isInCidrBlock(String text, String block) {
        int slash = block.indexOf('/');
        long address = parseIpv4(text);
        long network = slash > 0 ? parseIpv4(block.substring(0, slash)) : -1;
        int bits = slash > 0 ? parseNumber(block.substring(slash + 1), 2) : -1;
        if (address < 0 || network < 0 || bits < 0 || bits > 32) {
            return false;
        }
        long mask = (0xFFFFFFFFL << (32 - bits)) & 0xFFFFFFFFL;
        return (address & mask) == (network & mask);
    }

    /**
     * The IPv4 address of four decimal numbers from 0 to 255, or -1 for any other text.
     */
    private static long parseIpv4(String text) {
        String[] parts = text.split("\\.", -1);
        if (parts.length != 4) {
            return -1;
        }
        long address = 0;
        for (String part : parts) {
            int value = parseNumber(part, 3);
            if (value < 0 || value > 255) {
                return -1;
            }
            address = (address << 8) | value;
        }
        return address;
    }

    /**
     * The value of one to {@code maxDigits} ASCII digits, or -1 for any other text.
     */
    private static int parseNumber(String text, int maxDigits) {
        if (text.isEmpty() || text.length() > maxDigits) {
            return -1;
        }
        int value = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            value = value * 10 + c - '0';
        }
        return value;
    }

    Set<String> cachedBusNames() {
        return Collections.unmodifiableSet(cache.keySet());
    }

    BusMetadata getCachedMetadata(String eventBusName) {
        CacheEntry<BusMetadata> entry = cache.get(eventBusName);
        return entry != null ? entry.value() : null;
    }

    CacheEntry<BusMetadata> getCachedEntry(String eventBusName) {
        return cache.get(eventBusName);
    }

    void clear() {
        cache.clear();
    }

    void invalidate(String eventBusName) {
        if (eventBusName != null) {
            cache.remove(eventBusName);
        }
    }
}
