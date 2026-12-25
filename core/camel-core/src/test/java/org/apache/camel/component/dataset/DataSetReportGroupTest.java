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
package org.apache.camel.component.dataset;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.processor.ThroughputLogger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DataSetReportGroupTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry answer = super.createCamelRegistry();
        answer.bind("foo", new SimpleDataSet(10));
        return answer;
    }

    @Test
    public void testReportGroup() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("dataset:foo?reportGroup=5");
            }
        });
        context.start();

        DataSetEndpoint endpoint = context.getEndpoint("dataset:foo?reportGroup=5", DataSetEndpoint.class);
        ThroughputLogger reporter = assertInstanceOf(ThroughputLogger.class, endpoint.getReporter());
        assertEquals(5, reporter.getGroupSize());
    }

    @Test
    public void testWithoutReportGroup() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("dataset:foo");
            }
        });
        context.start();

        // the reporter of the reportCount of the DataSet (by default a fifth of its size)
        DataSetEndpoint endpoint = context.getEndpoint("dataset:foo", DataSetEndpoint.class);
        ThroughputLogger reporter = assertInstanceOf(ThroughputLogger.class, endpoint.getReporter());
        assertEquals(2, reporter.getGroupSize());
    }

    @Test
    public void testNegativeReportGroup() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("dataset:foo?reportGroup=-1");
            }
        });

        Exception e = assertThrows(Exception.class, () -> context.start());
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        assertInstanceOf(IllegalArgumentException.class, cause);
        assertTrue(cause.getMessage().contains("reportGroup"), cause.getMessage());
    }
}
