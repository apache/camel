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
package org.apache.camel.jsonpath.easypredicate;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

public class JsonPathEasyPredicateRootObjectTest extends CamelTestSupport {

    @Test
    public void testRootlessMatchesRootAndNestedObjects() throws Exception {
        getMockEndpoint("mock:cheap").expectedBodiesReceived(
                "{\"price\":5}",
                "{\"store\":{\"book\":[{\"price\":5}]}}");
        getMockEndpoint("mock:other").expectedBodiesReceived(
                "{\"price\":15}",
                "{\"store\":{\"book\":[{\"price\":15}]}}");

        template.sendBody("direct:rootless", "{\"price\":5}");
        template.sendBody("direct:rootless", "{\"price\":15}");
        template.sendBody("direct:rootless", "{\"store\":{\"book\":[{\"price\":5}]}}");
        template.sendBody("direct:rootless", "{\"store\":{\"book\":[{\"price\":15}]}}");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testRootedDeepScanMatchesRootAndNestedObjects() throws Exception {
        getMockEndpoint("mock:scanCheap").expectedBodiesReceived(
                "{\"price\":5}",
                "{\"store\":{\"book\":[{\"price\":5}]}}");
        getMockEndpoint("mock:scanOther").expectedBodiesReceived(
                "{\"price\":15}",
                "{\"store\":{\"book\":[{\"price\":15}]}}");

        template.sendBody("direct:rootedScan", "{\"price\":5}");
        template.sendBody("direct:rootedScan", "{\"price\":15}");
        template.sendBody("direct:rootedScan", "{\"store\":{\"book\":[{\"price\":5}]}}");
        template.sendBody("direct:rootedScan", "{\"store\":{\"book\":[{\"price\":15}]}}");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testRootedDeepScanNestedField() throws Exception {
        getMockEndpoint("mock:nestedMatch").expectedBodiesReceived("{\"x\":{\"a\":{\"b\":0}}}");
        getMockEndpoint("mock:nestedOther").expectedBodiesReceived("{\"x\":{\"a\":{\"b\":2}}}");

        template.sendBody("direct:nestedScan", "{\"x\":{\"a\":{\"b\":0}}}");
        template.sendBody("direct:nestedScan", "{\"x\":{\"a\":{\"b\":2}}}");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:rootless")
                        .choice()
                        .when().jsonpath("price < 10").to("mock:cheap")
                        .otherwise().to("mock:other");

                from("direct:rootedScan")
                        .choice()
                        .when().jsonpath("$..price < 10").to("mock:scanCheap")
                        .otherwise().to("mock:scanOther");

                from("direct:nestedScan")
                        .choice()
                        .when().jsonpath("$..a.b < 1").to("mock:nestedMatch")
                        .otherwise().to("mock:nestedOther");
            }
        };
    }
}
