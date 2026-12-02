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
package org.apache.camel.impl.console;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.NonManagedService;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.EventNotifierSupport;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "event", displayName = "Camel Events",
            description = "The most recent Camel events, oldest first, in three lists: route events, exchange events and the other events, such as CamelContext started")
@Configurer(extended = true)
public class EventConsole extends AbstractDevConsole {

    public record EventEntry(
            @Metadata(description = "The event type") String type,
            @Metadata(description = "Epoch time in milliseconds (only present when known)") Long timestamp,
            @Metadata(description = "The exchange ID (only present for exchange events)") String exchangeId,
            @Metadata(description = "The event as text") String message,
            @Metadata(description = "All the fields of the event, as JSON") Map<String, Object> details) {
    }

    public record Response(
            @Metadata(description = "The most recent events that are not route or exchange events, such as CamelContext started, oldest first (only present when there are any)") List<EventEntry> events,
            @Metadata(description = "The most recent route events, oldest first (only present when there are any)") List<EventEntry> routeEvents,
            @Metadata(description = "The most recent exchange events, oldest first (only present when there are any)") List<EventEntry> exchangeEvents) {
    }

    @Metadata(defaultValue = "25",
              description = "Number of most recent events to keep in each of the three lists (route, exchange and other events), between 25 and 1000")
    private int capacity = 25;

    private volatile CamelEvent[] events;
    private final AtomicInteger posEvents = new AtomicInteger();
    private volatile CamelEvent.RouteEvent[] routeEvents;
    private final AtomicInteger posRoutes = new AtomicInteger();
    private volatile CamelEvent.ExchangeEvent[] exchangeEvents;
    private final AtomicInteger posExchanges = new AtomicInteger();
    private final ConsoleEventNotifier listener = new ConsoleEventNotifier();

    public EventConsole() {
        super("camel", "event", "Camel Events",
              "The most recent Camel events, oldest first, in three lists: route events, exchange events and the other events, such as CamelContext started");
    }

    public int getCapacity() {
        return capacity;
    }

    public void setCapacity(int capacity) {
        if (events != null) {
            // Camel Main configures the console after the registry has started it: resize its buffers (an entry
            // added meanwhile may be lost, which only matters while configuring)
            ConsoleHelper.checkCapacity(capacity, 25);
            this.events = ConsoleHelper.resize(events, posEvents.getAndSet(0), capacity);
            this.routeEvents = ConsoleHelper.resize(routeEvents, posRoutes.getAndSet(0), capacity);
            this.exchangeEvents = ConsoleHelper.resize(exchangeEvents, posExchanges.getAndSet(0), capacity);
        }
        this.capacity = capacity;
    }

    @Override
    protected void doInit() throws Exception {
        ConsoleHelper.checkCapacity(capacity, 25);
        this.events = new CamelEvent[capacity];
        this.routeEvents = new CamelEvent.RouteEvent[capacity];
        this.exchangeEvents = new CamelEvent.ExchangeEvent[capacity];
    }

    @Override
    protected void doStart() throws Exception {
        getCamelContext().getManagementStrategy().addEventNotifier(listener);
    }

    @Override
    protected void doStop() throws Exception {
        getCamelContext().getManagementStrategy().removeEventNotifier(listener);
    }

    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        sb.append(appendTextEvents(events, "Camel", posEvents.get()));
        sb.append("\n");
        sb.append(appendTextEvents(routeEvents, "Route", posRoutes.get()));
        sb.append("\n");
        sb.append(appendTextEvents(exchangeEvents, "Exchange", posExchanges.get()));
        sb.append("\n");

        return sb.toString();
    }

    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        List<EventEntry> arr = appendJSonEvents(events, posEvents.get());
        List<EventEntry> eventsOut = !arr.isEmpty() ? arr : null;

        arr = appendJSonEvents(routeEvents, posRoutes.get());
        List<EventEntry> routeEventsOut = !arr.isEmpty() ? arr : null;

        arr = appendJSonEvents(exchangeEvents, posExchanges.get());
        List<EventEntry> exchangeEventsOut = !arr.isEmpty() ? arr : null;

        Response response = new Response(eventsOut, routeEventsOut, exchangeEventsOut);
        return JsonRecordSupport.toJsonObject(response);
    }

    private static String appendTextEvents(CamelEvent[] events, String kind, int cursor) {
        int capacity = events.length;
        StringBuilder sb = new StringBuilder();
        int pos = 0;
        int added = 0;
        // cursor is at last event, so move to back
        cursor = ++cursor % capacity;
        CamelEvent event = events[cursor];
        while (pos < capacity) {
            if (event != null) {
                added++;
                if (event.getTimestamp() > 0) {
                    sb.append(String.format("    %s (age: %s)%n", event, TimeUtils.printSince(event.getTimestamp())));
                } else {
                    sb.append(String.format("    %s%n", event));
                }
            }
            // move to next
            pos++;
            cursor = ++cursor % capacity;
            event = events[cursor];
        }
        if (added > 0) {
            sb.insert(0, String.format("Last %s %s Events:%n", added, kind));
        }
        return sb.toString();
    }

    private static List<EventEntry> appendJSonEvents(CamelEvent[] events, int cursor) {
        int capacity = events.length;
        List<EventEntry> arr = new ArrayList<>();
        int pos = 0;
        // cursor is at last event, so move to back
        cursor = ++cursor % capacity;
        CamelEvent event = events[cursor];
        while (pos < capacity) {
            if (event != null) {
                Map<String, Object> json = event.asJSon();
                Long timestamp = null;
                Object ts = json.get("timestamp");
                if (ts instanceof Number number && number.longValue() > 0) {
                    timestamp = number.longValue();
                }
                String exchangeId = (String) json.get("exchangeId");
                Object type = json.get("type");
                String message = (String) json.get("message");
                arr.add(new EventEntry(
                        type != null ? type.toString() : event.getType().toString(),
                        timestamp,
                        exchangeId,
                        message,
                        json));
            }
            // move to next
            pos++;
            cursor = ++cursor % capacity;
            event = events[cursor];
        }
        return arr;
    }

    private class ConsoleEventNotifier extends EventNotifierSupport implements NonManagedService {

        private ConsoleEventNotifier() {
            // AI events are ExchangeEvents but a specialized category; keep them out of the exchange-event ring so
            // they do not push out real exchange events
            setIgnoreAiEvents(true);
        }

        @Override
        public void notify(CamelEvent event) throws Exception {
            if (event instanceof CamelEvent.ExchangeEvent) {
                CamelEvent.ExchangeEvent ce = (CamelEvent.ExchangeEvent) event;
                CamelEvent.ExchangeEvent[] ring = exchangeEvents;
                ring[ConsoleHelper.nextSlot(posExchanges, ring.length)] = ce;
            } else if (event instanceof CamelEvent.RouteEvent) {
                CamelEvent.RouteEvent re = (CamelEvent.RouteEvent) event;
                CamelEvent.RouteEvent[] ring = routeEvents;
                ring[ConsoleHelper.nextSlot(posRoutes, ring.length)] = re;
            } else {
                CamelEvent[] ring = events;
                ring[ConsoleHelper.nextSlot(posEvents, ring.length)] = event;
            }
        }

    }
}
