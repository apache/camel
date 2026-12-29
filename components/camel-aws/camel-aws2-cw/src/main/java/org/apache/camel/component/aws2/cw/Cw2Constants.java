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
package org.apache.camel.component.aws2.cw;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS CloudWatch module SDK v2
 */
public interface Cw2Constants {
    // Operation
    /**
     * The operation that the producer performs, which replaces the operation option: putMetricData, listMetrics,
     * describeAlarms or describeAlarmsForMetric.
     */
    @Metadata(description = "The operation that the producer performs, which replaces the operation option:"
                            + " putMetricData, listMetrics, describeAlarms or describeAlarmsForMetric.",
              javaType = "org.apache.camel.component.aws2.cw.Cw2Operations")
    String OPERATION = "CamelAwsCwOperation";

    // Metric data constants
    /**
     * The CloudWatch namespace of the metric, which replaces the namespace of the endpoint for putMetricData,
     * listMetrics and describeAlarmsForMetric.
     */
    @Metadata(description = "The CloudWatch namespace of the metric, which replaces the namespace of the endpoint for"
                            + " putMetricData, listMetrics and describeAlarmsForMetric.",
              javaType = "String")
    String METRIC_NAMESPACE = "CamelAwsCwMetricNamespace";
    /**
     * The metric name, which replaces the name option: the name of the metric that putMetricData builds when the body
     * is not a MetricDatum, the name that listMetrics lists the metrics of, and the metric that describeAlarmsForMetric
     * describes the alarms of.
     */
    @Metadata(description = "The metric name, which replaces the name option: the name of the metric that putMetricData"
                            + " builds when the body is not a MetricDatum, the name that listMetrics lists the metrics of,"
                            + " and the metric that describeAlarmsForMetric describes the alarms of.",
              javaType = "String")
    String METRIC_NAME = "CamelAwsCwMetricName";
    /**
     * The value of the metric that putMetricData builds when the body is not a MetricDatum, which replaces the value
     * option. The value is 1 when neither is set.
     */
    @Metadata(description = "The value of the metric that putMetricData builds when the body is not a MetricDatum, which"
                            + " replaces the value option. The value is 1 when neither is set.",
              javaType = "Double")
    String METRIC_VALUE = "CamelAwsCwMetricValue";
    /**
     * The unit of the metric that putMetricData builds when the body is not a MetricDatum, which replaces the unit
     * option: the name of a StandardUnit, such as Count, Bytes or Kilobytes/Second, or its constant name, in any case.
     * The unit is Count when neither is set.
     */
    @Metadata(description = "The unit of the metric that putMetricData builds when the body is not a MetricDatum, which"
                            + " replaces the unit option: the name of a StandardUnit, such as Count, Bytes or"
                            + " Kilobytes/Second, or its constant name, in any case. The unit is Count when neither is set.",
              javaType = "String")
    String METRIC_UNIT = "CamelAwsCwMetricUnit";
    /**
     * The timestamp of the metric that putMetricData builds when the body is not a MetricDatum, an Instant or a
     * java.util.Date, which replaces the timestamp option. If neither is set, CloudWatch uses the time it receives the
     * data.
     */
    @Metadata(description = "The timestamp of the metric that putMetricData builds when the body is not a MetricDatum, an"
                            + " Instant or a java.util.Date, which replaces the timestamp option. If neither is set,"
                            + " CloudWatch uses the time it receives the data.",
              javaType = "java.time.Instant")
    String METRIC_TIMESTAMP = "CamelAwsCwMetricTimestamp";
    /**
     * The dimensions, as a map of dimension names to dimension values. putMetricData adds them to the metric that it
     * builds when the body is not a MetricDatum, unless the CamelAwsCwMetricDimensionName and
     * CamelAwsCwMetricDimensionValue headers are both set. listMetrics lists only the metrics with these dimensions,
     * where a null value matches any value of the dimension, and describeAlarmsForMetric describes the alarms of the
     * metric with these dimensions.
     */
    @Metadata(description = "The dimensions, as a map of dimension names to dimension values. putMetricData adds them to"
                            + " the metric that it builds when the body is not a MetricDatum, unless the"
                            + " CamelAwsCwMetricDimensionName and CamelAwsCwMetricDimensionValue headers are both set."
                            + " listMetrics lists only the metrics with these dimensions, where a null value matches any"
                            + " value of the dimension, and describeAlarmsForMetric describes the alarms of the metric with"
                            + " these dimensions.",
              javaType = "Map<String, String>")
    String METRIC_DIMENSIONS = "CamelAwsCwMetricDimensions";
    /**
     * The name of a single dimension that putMetricData adds to the metric that it builds when the body is not a
     * MetricDatum. It is used only together with the CamelAwsCwMetricDimensionValue header, and the
     * CamelAwsCwMetricDimensions header is then not used. The other operations do not use it.
     */
    @Metadata(description = "The name of a single dimension that putMetricData adds to the metric that it builds when the"
                            + " body is not a MetricDatum. It is used only together with the CamelAwsCwMetricDimensionValue"
                            + " header, and the CamelAwsCwMetricDimensions header is then not used. The other operations do"
                            + " not use it.",
              javaType = "String")
    String METRIC_DIMENSION_NAME = "CamelAwsCwMetricDimensionName";
    /**
     * The value of the single dimension of the CamelAwsCwMetricDimensionName header, which putMetricData adds to the
     * metric that it builds when the body is not a MetricDatum. The other operations do not use it.
     */
    @Metadata(description = "The value of the single dimension of the CamelAwsCwMetricDimensionName header, which"
                            + " putMetricData adds to the metric that it builds when the body is not a MetricDatum. The other"
                            + " operations do not use it.",
              javaType = "String")
    String METRIC_DIMENSION_VALUE = "CamelAwsCwMetricDimensionValue";

    // Alarm constants
    /**
     * The name of the alarm that describeAlarms describes. If not set, describeAlarms describes all the metric alarms,
     * or those in the state of the CamelAwsCwAlarmState header.
     */
    @Metadata(description = "The name of the alarm that describeAlarms describes. If not set, describeAlarms describes all"
                            + " the metric alarms, or those in the state of the CamelAwsCwAlarmState header.",
              javaType = "String")
    String ALARM_NAME = "CamelAwsCwAlarmName";
    /**
     * The state of the alarms that describeAlarms describes: OK, ALARM or INSUFFICIENT_DATA.
     */
    @Metadata(description = "The state of the alarms that describeAlarms describes: OK, ALARM or INSUFFICIENT_DATA.",
              javaType = "String")
    String ALARM_STATE = "CamelAwsCwAlarmState";

    // Pagination constants
    /**
     * The token of the next page of results of listMetrics and describeAlarms. On the request, the token that the
     * previous call returned, to get the next page. After the call, the producer sets it to the token of the response,
     * which is null on the last page.
     */
    @Metadata(description = "The token of the next page of results of listMetrics and describeAlarms. On the request, the"
                            + " token that the previous call returned, to get the next page. After the call, the producer"
                            + " sets it to the token of the response, which is null on the last page.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsCwNextToken";
    /**
     * The maximum number of alarms that describeAlarms returns in one page, from 1 to 100. listMetrics does not use it.
     */
    @Metadata(description = "The maximum number of alarms that describeAlarms returns in one page, from 1 to 100."
                            + " listMetrics does not use it.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsCwMaxResults";
    /**
     * Set by listMetrics and describeAlarms: true when the response has a next token, so more results can be fetched
     * with the CamelAwsCwNextToken header.
     */
    @Metadata(description = "Set by listMetrics and describeAlarms: true when the response has a next token, so more"
                            + " results can be fetched with the CamelAwsCwNextToken header.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsCwIsTruncated";
}
