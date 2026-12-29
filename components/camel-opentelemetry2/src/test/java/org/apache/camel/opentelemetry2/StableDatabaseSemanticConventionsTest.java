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
package org.apache.camel.opentelemetry2;

import java.util.Map;
import java.util.TreeMap;

import io.opentelemetry.sdk.trace.data.SpanData;
import org.apache.camel.CamelContext;
import org.apache.camel.component.mock.MockComponent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The attributes of the exported span of a database component, with the default names and with those of the stable
 * semantic conventions.
 */
public class StableDatabaseSemanticConventionsTest extends OpenTelemetryTracerTestSupport {

    private static final String QUERY = "select * from orders where customer = 'Jane'";

    private OpenTelemetryTracer tracer;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // the endpoint URI selects the decorator of the jdbc component
        context.addComponent("jdbc", new MockComponent());
        tracer = new OpenTelemetryTracer();
        tracer.setTracer(otelExtension.getOpenTelemetry().getTracer("databaseTest"));
        tracer.setContextPropagators(otelExtension.getOpenTelemetry().getPropagators());
        tracer.setCamelContext(context);
        tracer.init(context);
        return context;
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "http" })
    void defaultNames(String areas) {
        tracer.setStableSemanticConventions(areas);

        Map<String, Object> expected = commonAttributes();
        expected.put("db.system", "sql");
        expected.put("db.statement", QUERY);
        assertEquals(expected, attributesOfCall());
    }

    @ParameterizedTest
    @ValueSource(strings = { "database", "http,database" })
    void stableNames(String areas) {
        tracer.setStableSemanticConventions(areas);

        Map<String, Object> expected = commonAttributes();
        expected.put("db.system.name", "other_sql");
        assertEquals(expected, attributesOfCall());
    }

    private static Map<String, Object> commonAttributes() {
        Map<String, Object> answer = new TreeMap<>();
        answer.put("camel.uri", "jdbc://dataSource");
        answer.put("component", "camel-mock");
        answer.put("op", "EVENT_SENT");
        answer.put("url.path", "dataSource");
        answer.put("url.scheme", "jdbc");
        return answer;
    }

    private Map<String, Object> attributesOfCall() {
        template.sendBody("jdbc:dataSource", QUERY);

        assertEquals(1, otelExtension.getSpans().size());
        SpanData span = otelExtension.getSpans().get(0);
        Map<String, Object> answer = new TreeMap<>();
        span.getAttributes().forEach((key, value) -> answer.put(key.getKey(), value));
        answer.remove("exchangeId");
        return answer;
    }

}
