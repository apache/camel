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
package org.apache.camel.component.ignite.events;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.ignite.AbstractIgniteEndpoint;
import org.apache.camel.component.ignite.ClusterGroupExpression;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.ignite.Ignite;
import org.apache.ignite.IgniteEvents;
import org.apache.ignite.cluster.ClusterGroup;
import org.apache.ignite.events.EventType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.ignite.IgniteConstants.SCHEME_EVENTS;

/**
 * Receive the events that the local Ignite node records, such as cache, task and discovery events.
 *
 * This endpoint only supports consumers. The Exchanges created by this consumer put the received Event object into the
 * body of the IN message.
 */
@UriEndpoint(firstVersion = "2.17.0", scheme = SCHEME_EVENTS, title = "Ignite Events", syntax = "ignite-events:endpointId",
             category = { Category.MESSAGING, Category.CACHE, Category.CLUSTERING },
             consumerOnly = true)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, javaType = "org.apache.ignite.events.Event",
                                   description = "The Ignite Event, such as a CacheEvent or a JobEvent, with its type in"
                                                 + " type(); no headers are set. Ignite fires only the event types its"
                                                 + " configuration includes (includeEventTypes)"))
public class IgniteEventsEndpoint extends AbstractIgniteEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(IgniteEventsEndpoint.class);

    @UriPath(description = "An identifier of the endpoint, not used by the component: it only tells endpoints apart.")
    private String endpointId;

    @UriParam(label = "consumer", defaultValue = "EVTS_ALL",
              description = "The event types to listen to: the names of EventType constants, separated by commas"
                            + " without spaces, such as EVT_CACHE_OBJECT_PUT,EVT_CACHE_OBJECT_REMOVED. EVTS_ALL is"
                            + " all event types; other EVTS_ groups are not supported, and unknown names are ignored."
                            + " Ignite records only the event types that its IgniteConfiguration includes"
                            + " (includeEventTypes).")
    private String events = "EVTS_ALL";

    @UriParam(label = "consumer",
              description = "A ClusterGroupExpression that returns the ClusterGroup of the IgniteEvents"
                            + " (Ignite.events(ClusterGroup)). It has no effect: the consumer listens with"
                            + " IgniteEvents.localListen, which receives the events of the local node only.")
    private ClusterGroupExpression clusterGroupExpression;

    public IgniteEventsEndpoint(String uri, String remaining, Map<String, Object> parameters,
                                IgniteEventsComponent igniteComponent) {
        super(uri, igniteComponent);
    }

    @Override
    public Producer createProducer() throws Exception {
        throw new UnsupportedOperationException("The Ignite Events endpoint does not support producers.");
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        // Initialize the Consumer.
        IgniteEvents igniteEvents = createIgniteEvents();
        IgniteEventsConsumer consumer = new IgniteEventsConsumer(this, processor, igniteEvents);
        configureConsumer(consumer);

        LOG.info("Created Ignite Events consumer for event types: {}.", igniteEvents);

        return consumer;
    }

    private IgniteEvents createIgniteEvents() {
        Ignite ignite = ignite();
        IgniteEvents igniteEvents;
        if (clusterGroupExpression == null) {
            LOG.info("Ignite Events endpoint for event types {} using no Cluster Group.", this.events);
            igniteEvents = ignite.events();
        } else {
            ClusterGroup group = clusterGroupExpression.getClusterGroup(ignite);
            LOG.info("Ignite Events endpoint for event types {} using Cluster Group: {}.", this.events, group);
            igniteEvents = ignite.events(group);
        }
        return igniteEvents;
    }

    public String getEndpointId() {
        return endpointId;
    }

    /**
     * An identifier of the endpoint, not used by the component: it only tells endpoints apart.
     */
    public void setEndpointId(String endpointId) {
        this.endpointId = endpointId;
    }

    public String getEvents() {
        return events;
    }

    /**
     * The event types to listen to: the names of EventType constants, separated by commas without spaces, such as
     * EVT_CACHE_OBJECT_PUT,EVT_CACHE_OBJECT_REMOVED. EVTS_ALL is all event types; other EVTS_ groups are not supported,
     * and unknown names are ignored. Ignite records only the event types that its IgniteConfiguration includes
     * (includeEventTypes).
     */
    public void setEvents(String events) {
        this.events = events;
    }

    public List<Integer> getEventsAsIds() {
        List<Integer> answer = new ArrayList<>();

        if (events.equals("EVTS_ALL")) {
            for (Integer eventType : EventType.EVTS_ALL) {
                answer.add(eventType);
            }
        } else {
            Set<String> requestedEvents = new HashSet<>(Arrays.asList(events.toUpperCase().split(",")));
            Field[] fields = EventType.class.getDeclaredFields();
            for (Field field : fields) {
                if (!requestedEvents.contains(field.getName())) {
                    continue;
                }
                try {
                    answer.add(field.getInt(null));
                } catch (Exception e) {
                    throw new IllegalArgumentException("Problem while resolving event type. See stacktrace.", e);
                }
            }
        }

        return answer;
    }

    public ClusterGroupExpression getClusterGroupExpression() {
        return clusterGroupExpression;
    }

    /**
     * A ClusterGroupExpression that returns the ClusterGroup of the IgniteEvents (Ignite.events(ClusterGroup)). It has
     * no effect: the consumer listens with IgniteEvents.localListen, which receives the events of the local node only.
     */
    public void setClusterGroupExpression(ClusterGroupExpression clusterGroupExpression) {
        this.clusterGroupExpression = clusterGroupExpression;
    }

}
