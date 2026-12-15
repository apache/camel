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
package org.apache.camel.opentelemetry.metrics;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.metrics.Meter;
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
 * Record OpenTelemetry metrics (counters, distribution summaries and timers) from Camel routes.
 */
@UriEndpoint(firstVersion = "4.17.0", scheme = "opentelemetry-metrics", title = "OpenTelemetry Metrics",
             remote = false, syntax = "opentelemetry-metrics:metricType:metricName", producerOnly = true,
             category = { Category.MONITORING },
             headersClass = OpenTelemetryConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "Not used, unless an option such as increment, decrement or value is a simple"
                                                + " expression that reads it, which must then give a number. The CamelMetrics"
                                                + " headers override the options"),
           producerOut = @BodyType(value = Carrier.UNCHANGED, description = "Unchanged; the CamelMetrics headers are removed"))
public class OpenTelemetryEndpoint extends DefaultEndpoint {

    protected Meter meter;

    @UriPath(description = "The type of metric: counter (an OpenTelemetry LongUpDownCounter), summary (a LongHistogram of"
                           + " the given values) or timer (a LongHistogram of durations).",
             enums = "counter,summary,timer")
    @Metadata(required = true)
    protected final InstrumentType metricType;
    @UriPath(description = "The name of the metric (the OpenTelemetry instrument name). Can be a Simple expression.")
    @Metadata(required = true, supportSimpleExpression = true)
    protected final String metricName;
    @UriParam(description = "The description of the instrument. Can be a Simple expression. It is set when the instrument"
                            + " of a metric name is created, on the first message for that name.")
    @Metadata(supportSimpleExpression = true)
    protected String metricsDescription;
    @UriParam(description = "The attributes to record with each measurement, as attributes.key=value. Both keys and values"
                            + " can be Simple expressions. The attribute camelContext, with the name of the CamelContext,"
                            + " is always added.",
              multiValue = true, prefix = "attributes.")
    @Metadata(supportSimpleExpression = true)
    protected Map<String, String> attributes;
    @UriParam(description = "The timer action: start stores the start time on the exchange, stop records the time"
                            + " since start. Only used with the timer type. Can be a Simple expression. If not set,"
                            + " the timer is not updated.",
              enums = "start,stop")
    @Metadata(supportSimpleExpression = true)
    private String action;
    @UriParam(description = "The time unit of the durations that the timer records, also set in lower case (such as"
                            + " milliseconds) as the unit of the instrument. Only used with the timer type, by the stop action. Durations are truncated to"
                            + " whole units.",
              defaultValue = "MILLISECONDS")
    private TimeUnit unit = TimeUnit.MILLISECONDS;
    @UriParam(description = "The value to record in the distribution summary. Only used with the summary type. Can be a"
                            + " Simple expression, which must give a whole number. If not set, nothing is recorded."
                            + " If set but it does not give a number, the exchange fails.")
    @Metadata(supportSimpleExpression = true)
    private String value;
    @UriParam(description = "The amount to add to the counter. Only used with the counter type. Can be a Simple"
                            + " expression, which must give a whole number. If neither increment nor decrement is set, the"
                            + " counter is incremented by 1. If both are set, only the increment is applied.")
    @Metadata(supportSimpleExpression = true)
    private String increment;
    @UriParam(description = "The amount to subtract from the counter. Only used with the counter type. Can be a Simple"
                            + " expression, which must give a whole number. Ignored when an increment is set.")
    @Metadata(supportSimpleExpression = true)
    private String decrement;

    public OpenTelemetryEndpoint(String uri, Component component, Meter meter, InstrumentType metricType,
                                 String metricName) {
        super(uri, component);
        this.meter = meter;
        this.metricType = metricType;
        this.metricName = metricName;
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
        if (metricType == InstrumentType.COUNTER) {
            return new CounterProducer(this);
        } else if (metricType == InstrumentType.DISTRIBUTION_SUMMARY) {
            return new DistributionSummaryProducer(this);
        } else if (metricType == InstrumentType.TIMER) {
            return new TimerProducer(this);
        } else {
            throw new IllegalArgumentException("Metrics type " + metricType + " is not supported");
        }
    }

    Attributes createAttributes() {
        if (attributes != null && !attributes.isEmpty()) {
            AttributesBuilder ab = Attributes.builder();
            attributes.forEach(ab::put);
            return ab.build();
        }
        return Attributes.empty();
    }

    public Meter getMeter() {
        return meter;
    }

    public String getMetricName() {
        return metricName;
    }

    public InstrumentType getMetricType() {
        return metricType;
    }

    public String getMetricsDescription() {
        return metricsDescription;
    }

    /**
     * The description of the instrument. Can be a Simple expression. It is set when the instrument of a metric name is
     * created, on the first message for that name.
     */
    public void setMetricsDescription(String metricsDescription) {
        this.metricsDescription = metricsDescription;
    }

    public Map<String, String> getAttributes() {
        return attributes;
    }

    /**
     * The attributes to record with each measurement, as attributes.key=value. Both keys and values can be Simple
     * expressions. The attribute camelContext, with the name of the CamelContext, is always added.
     */
    public void setAttributes(Map<String, String> attributes) {
        this.attributes = attributes;
    }

    public String getAction() {
        return action;
    }

    /**
     * The timer action: start stores the start time on the exchange, stop records the time since start. Only used with
     * the timer type. Can be a Simple expression. If not set, the timer is not updated.
     */
    public void setAction(String action) {
        this.action = action;
    }

    public TimeUnit getUnit() {
        return unit;
    }

    /**
     * The time unit of the durations that the timer records, also set in lower case (such as milliseconds) as the unit
     * of the instrument. Only used with the timer type, by the stop action. Durations are truncated to whole units.
     */
    public void setUnit(TimeUnit timeUnit) {
        this.unit = timeUnit;
    }

    public String getValue() {
        return value;
    }

    /**
     * The value to record in the distribution summary. Only used with the summary type. Can be a Simple expression,
     * which must give a whole number. If not set, nothing is recorded. If set but it does not give a number, the
     * exchange fails.
     */
    public void setValue(String value) {
        this.value = value;
    }

    public String getIncrement() {
        return increment;
    }

    /**
     * The amount to add to the counter. Only used with the counter type. Can be a Simple expression, which must give a
     * whole number. If neither increment nor decrement is set, the counter is incremented by 1. If both are set, only
     * the increment is applied.
     */
    public void setIncrement(String increment) {
        this.increment = increment;
    }

    public String getDecrement() {
        return decrement;
    }

    /**
     * The amount to subtract from the counter. Only used with the counter type. Can be a Simple expression, which must
     * give a whole number. Ignored when an increment is set.
     */
    public void setDecrement(String decrement) {
        this.decrement = decrement;
    }
}
