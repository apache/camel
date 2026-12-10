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
package org.apache.camel.telemetrydev;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import org.apache.camel.telemetry.Span;
import org.apache.camel.telemetry.TagConstants;

/**
 * @deprecated use camel-opentelemetry2 instead: <tt>camel run --observe</tt> keeps the spans in memory, and
 *             <tt>camel cmd span</tt> shows them.
 */
@Deprecated(since = "4.25")
public class DevSpanAdapter implements Span {

    // ConcurrentHashMap: tags (including isDone) are written from exchange threads and read
    // from the collector thread without explicit synchronization.
    private final Map<String, String> tags = new ConcurrentHashMap<>();
    // synchronizedList: log() is called from exchange threads; getLogEntries() copies under the lock.
    private List<LogEntry> logEntries = Collections.synchronizedList(new ArrayList<>());

    public static long nowMicros() {
        return System.currentTimeMillis() * 1000;
    }

    public static DevSpanAdapter buildSpan(String operation) {
        return new DevSpanAdapter();
    }

    @JsonAnyGetter
    public Map<String, String> tags() {
        return tags;
    }

    @Override
    public void setComponent(String component) {
        if (component != null) {
            this.tags.put(TagConstants.COMPONENT, component);
        }
    }

    @Override
    public void setError(boolean error) {
        this.tags.put(TagConstants.ERROR, "" + error);
    }

    @JsonAnySetter
    @Override
    public void setTag(String key, String value) {
        if (key != null && value != null) {
            this.tags.put(key, value);
        }
    }

    public String getTag(String key) {
        return this.tags.get(key);
    }

    @Override
    public void log(Map<String, String> fields) {
        this.logEntries.add(new LogEntry(fields));
    }

    public List<LogEntry> getLogEntries() {
        synchronized (logEntries) {
            return new ArrayList<>(this.logEntries);
        }
    }

    public void setLogEntries(List<LogEntry> logEntries) {
        this.logEntries = Collections.synchronizedList(new ArrayList<>(logEntries));
    }

    public static final class LogEntry {
        private final long timestampMicros;
        private final Map<String, ?> fields;

        public LogEntry() {
            this(new HashMap<>());
        }

        public LogEntry(Map<String, ?> fields) {
            this.timestampMicros = nowMicros();
            this.fields = fields;
        }

        public long timestampMicros() {
            return timestampMicros;
        }

        public Map<String, ?> getFields() {
            return fields;
        }

        @Override
        public String toString() {
            return fields.toString();
        }
    }

    public String getSpanId() {
        return this.tags.get("spanid");
    }

    public String getParentSpanId() {
        return this.tags.get("parentSpan");
    }

    @Override
    public String toString() {
        String toString = this.tags.get("traceid") + "-" + getSpanId() + "-[";
        for (Entry<String, String> entry : this.tags().entrySet()) {
            if (!entry.getKey().equals("traceid") && !entry.getKey().equals("spanid")) {
                toString += entry.getKey() + "=" + entry.getValue() + ",";
            }
        }
        toString += "]";
        return toString;
    }

}
