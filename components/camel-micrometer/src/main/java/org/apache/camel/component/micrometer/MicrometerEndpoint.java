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
package org.apache.camel.component.micrometer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Collect various metrics directly from Camel routes using the Micrometer library.
 */
@UriEndpoint(firstVersion = "2.22.0", scheme = "micrometer", title = "Micrometer",
             remote = false, syntax = "micrometer:metricsType:metricsName", producerOnly = true,
             category = { Category.MONITORING },
             headersClass = MicrometerConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "Not used, unless an option such as increment, decrement or value is a simple"
                                                + " expression that reads it, which must then give a number. The CamelMetrics"
                                                + " headers override the options"),
           producerOut = @BodyType(value = Carrier.UNCHANGED, description = "Unchanged; the CamelMetrics headers are removed"))
public class MicrometerEndpoint extends DefaultEndpoint {

    protected MeterRegistry registry;

    @UriPath(description = "The type of meter to update: counter, summary (a distribution summary) or timer.",
             enums = "counter,summary,timer", defaultValue = "counter")
    protected final Meter.Type metricsType;
    @UriPath(description = "The name of the meter.")
    @Metadata(required = true, supportSimpleExpression = true)
    protected final String metricsName;
    @UriParam(description = "The description of the meter. Micrometer uses it only when the meter is first registered.")
    @Metadata(supportSimpleExpression = true)
    protected String metricsDescription;
    @UriParam(description = "The tags of the meter, one tags.key=value parameter per tag. The keys and values support Simple"
                            + " expressions. Camel also adds the camelContext tag with the name of the CamelContext.",
              multiValue = true, prefix = "tags.")
    @Metadata(supportSimpleExpression = true)
    protected Map<String, String> tags;
    @UriParam(description = "The action for the timer type: start begins a timer sample on the exchange, and stop records"
                            + " the time since the start in the timer. If not set, the timer is not updated.",
              enums = "start,stop")
    @Metadata(supportSimpleExpression = true)
    private String action;
    @UriParam(description = "The value to record in the distribution summary for the summary type, as a number or a"
                            + " Simple expression that gives one. If not set, nothing is recorded. Micrometer ignores negative values.")
    @Metadata(supportSimpleExpression = true)
    private String value;
    @UriParam(description = "The amount to add to the counter for the counter type, as a number or a Simple expression that"
                            + " gives one. If neither increment nor decrement is set, the counter is incremented by 1. If both"
                            + " are set, increment is used.")
    @Metadata(supportSimpleExpression = true)
    private String increment;
    @UriParam(description = "The amount to subtract from the counter for the counter type, as a number or a Simple expression"
                            + " that gives one. Micrometer counters are meant to only increase, and some registries, such as Prometheus, ignore a"
                            + " decrement. Deprecated: use a gauge instead for values that can decrease.")
    @Metadata(supportSimpleExpression = true)
    @Deprecated(since = "4.25.0")
    private String decrement;

    public MicrometerEndpoint(String uri, Component component, MeterRegistry registry, Meter.Type metricsType,
                              String metricsName) {
        super(uri, component);
        this.registry = registry;
        this.metricsType = metricsType;
        this.metricsName = metricsName;
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public Consumer createConsumer(Processor processor) {
        throw new UnsupportedOperationException("Consumer not supported");
    }

    @Override
    public Producer createProducer() {
        if (metricsType == Meter.Type.COUNTER) {
            return new CounterProducer(this);
        } else if (metricsType == Meter.Type.DISTRIBUTION_SUMMARY) {
            return new DistributionSummaryProducer(this);
        } else if (metricsType == Meter.Type.TIMER) {
            return new TimerProducer(this);
        } else {
            throw new IllegalArgumentException("Metrics type " + metricsType + " is not supported");
        }
    }

    Iterable<Tag> createTags() {
        if (tags != null && !tags.isEmpty()) {
            List<Tag> answer = new ArrayList<>();
            tags.forEach((k, v) -> {
                answer.add(Tag.of(k, v));
            });
            return answer;
        }
        return null;
    }

    public MeterRegistry getRegistry() {
        return registry;
    }

    public String getMetricsName() {
        return metricsName;
    }

    public Meter.Type getMetricsType() {
        return metricsType;
    }

    public String getMetricsDescription() {
        return metricsDescription;
    }

    /**
     * The description of the meter. Micrometer uses it only when the meter is first registered.
     */
    public void setMetricsDescription(String metricsDescription) {
        this.metricsDescription = metricsDescription;
    }

    public Map<String, String> getTags() {
        return tags;
    }

    /**
     * The tags of the meter, one tags.key=value parameter per tag. The keys and values support Simple expressions.
     * Camel also adds the camelContext tag with the name of the CamelContext.
     */
    public void setTags(Map<String, String> tags) {
        this.tags = tags;
    }

    public String getAction() {
        return action;
    }

    /**
     * The action for the timer type: start begins a timer sample on the exchange, and stop records the time since the
     * start in the timer. If not set, the timer is not updated.
     */
    public void setAction(String action) {
        this.action = action;
    }

    public String getValue() {
        return value;
    }

    /**
     * The value to record in the distribution summary for the summary type, as a number or a Simple expression that
     * gives one. If not set, nothing is recorded. Micrometer ignores negative values.
     */
    public void setValue(String value) {
        this.value = value;
    }

    public String getIncrement() {
        return increment;
    }

    /**
     * The amount to add to the counter for the counter type, as a number or a Simple expression that gives one. If
     * neither increment nor decrement is set, the counter is incremented by 1. If both are set, increment is used.
     */
    public void setIncrement(String increment) {
        this.increment = increment;
    }

    @Deprecated(since = "4.25.0")
    public String getDecrement() {
        return decrement;
    }

    /**
     * The amount to subtract from the counter for the counter type, as a number or a Simple expression that gives one.
     * Micrometer counters are meant to only increase, and some registries, such as Prometheus, ignore a decrement.
     * Deprecated: use a gauge instead for values that can decrease.
     */
    @Deprecated(since = "4.25.0")
    public void setDecrement(String decrement) {
        this.decrement = decrement;
    }

    void setRegistry(MeterRegistry registry) {
        this.registry = registry;
    }
}
