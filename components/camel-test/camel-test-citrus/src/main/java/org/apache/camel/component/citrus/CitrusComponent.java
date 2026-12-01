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
package org.apache.camel.component.citrus;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.Processor;
import org.apache.camel.component.mock.MockComponent;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.processor.ThroughputLogger;

@Component("citrus")
public class CitrusComponent extends MockComponent {

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        CitrusEndpoint endpoint = new CitrusEndpoint(uri, this);

        String operation;
        String name = null;
        int idx = remaining.indexOf('/');
        if (idx > 0) {
            operation = remaining.substring(0, idx);
            name = remaining.substring(idx + 1);
        } else {
            operation = remaining;
        }

        if (!"validate".equals(operation) && !"receive".equals(operation)) {
            throw new IllegalArgumentException(
                    "Invalid citrus operation: '" + operation + "'. Valid values are: validate, receive");
        }
        endpoint.setOperation(operation);
        endpoint.setName(name);
        // propagate log and reportGroup from component to endpoint (mirrors MockComponent behaviour)
        endpoint.setLog(isLog());
        Integer reportGroup = getAndRemoveParameter(parameters, "reportGroup", Integer.class);
        if (reportGroup != null) {
            Processor reporter = new ThroughputLogger(
                    new CamelLogger("org.apache.camel.component.citrus:" + remaining), reportGroup);
            endpoint.setReporter(reporter);
            endpoint.setReportGroup(reportGroup);
        }
        setProperties(endpoint, parameters);
        return endpoint;
    }
}
