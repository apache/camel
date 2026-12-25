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
package org.apache.camel.component.thymeleaf;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ThymeleafResourceUriTest extends ThymeleafAbstractBaseTest {

    private static final String DIR = "org/apache/camel/component/thymeleaf/";

    @Test
    public void testThymeleaf() throws Exception {
        MockEndpoint mock = getMockEndpoint(MOCK_RESULT);
        mock.expectedMessageCount(1);
        mock.message(0).body().contains(THANK_YOU_FOR_YOUR_ORDER);
        mock.message(0).body().endsWith(SPAZZ_TESTING_SERVICE);
        mock.message(0).header(ThymeleafConstants.THYMELEAF_TEMPLATE).isNull();
        mock.message(0).header(FIRST_NAME).isEqualTo(JANE);

        template.request(DIRECT_START, resourceUriHeaderProcessor);

        mock.assertIsSatisfied();
    }

    @Test
    public void testResourceUriHeaderKeepsThePrefix() {
        Exchange exchange = template.request("direct:prefix", e -> {
            basicHeaderProcessor.process(e);
            e.getIn().setBody(SPAZZ_TESTING_SERVICE);
            e.getIn().setHeader(ThymeleafConstants.THYMELEAF_RESOURCE_URI, "letter.html");
        });
        assertNull(exchange.getException());
        assertTrue(exchange.getMessage().getBody(String.class).contains(THANK_YOU_FOR_YOUR_ORDER));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {

            public void configure() {
                from(DIRECT_START)
                        .setBody(simple(SPAZZ_TESTING_SERVICE))
                        .to("thymeleaf:dontcare?allowTemplateFromHeader=true&allowContextMapAll=true&resolver=CLASS_LOADER")
                        .to(MOCK_RESULT);

                from("direct:prefix").to(
                        "thymeleaf:" + DIR + "?allowTemplateFromHeader=true&allowContextMapAll=true&prefix=" + DIR);
            }
        };
    }

}
