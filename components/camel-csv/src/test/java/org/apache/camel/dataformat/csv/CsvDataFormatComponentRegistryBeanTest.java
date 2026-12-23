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
package org.apache.camel.dataformat.csv;

import java.util.List;

import org.apache.camel.BindToRegistry;
import org.apache.camel.EndpointInject;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.dataformat.DataFormatEndpoint;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/**
 * A {@code dataformat:csv} endpoint gets its own instance, configured from the DataFormat bean named csv in the
 * registry, even when nothing resolved the csv data format before the endpoint was created (CAMEL-27727).
 */
class CsvDataFormatComponentRegistryBeanTest extends CamelTestSupport {

    @BindToRegistry("csv")
    private final CsvDataFormat csv = new CsvDataFormat().setDelimiter(';');

    @EndpointInject("mock:bean")
    MockEndpoint bean;

    @EndpointInject("mock:uri")
    MockEndpoint uri;

    @Test
    void registryBeanOptionsApply() throws Exception {
        bean.expectedMessageCount(1);

        template.sendBody("direct:bean", "a;b\n");

        MockEndpoint.assertIsSatisfied(context);
        assertEquals(List.of(List.of("a", "b")), bean.getReceivedExchanges().get(0).getMessage().getBody());
    }

    @Test
    void uriParametersTakePrecedenceAndTheBeanIsNotChanged() throws Exception {
        uri.expectedMessageCount(1);

        template.sendBody("direct:uri", "a;b|c\n");

        MockEndpoint.assertIsSatisfied(context);
        assertEquals(List.of(List.of("a;b", "c")), uri.getReceivedExchanges().get(0).getMessage().getBody());
        // the endpoint has its own instance, the registry bean keeps its delimiter
        assertEquals(';', csv.getDelimiter());
        assertNotSame(csv,
                context.getEndpoint("dataformat:csv:unmarshal?delimiter=|", DataFormatEndpoint.class).getDataFormat());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:bean").to("dataformat:csv:unmarshal").to("mock:bean");
                from("direct:uri").to("dataformat:csv:unmarshal?delimiter=|").to("mock:uri");
            }
        };
    }
}
