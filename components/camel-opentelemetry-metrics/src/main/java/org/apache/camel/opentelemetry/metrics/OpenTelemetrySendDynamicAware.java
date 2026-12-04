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

import java.util.Set;

import org.apache.camel.spi.annotations.SendDynamic;
import org.apache.camel.support.component.ExpressionOptionsSendDynamicAware;

/**
 * A dynamic opentelemetry-metrics uri keeps the uri text of the metric name, description, attributes and values, which
 * the producer evaluates for each message.
 */
@SendDynamic("opentelemetry-metrics")
public class OpenTelemetrySendDynamicAware extends ExpressionOptionsSendDynamicAware {

    private static final Set<String> EXPRESSION_OPTIONS
            = Set.of("metricName", "attributes.", "action", "decrement", "increment", "metricsDescription", "value");

    @Override
    protected Set<String> expressionPropertyNames() {
        return EXPRESSION_OPTIONS;
    }

    @Override
    protected String expressionPathSyntax() {
        return ":metricType:metricName";
    }
}
