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
package org.apache.camel.component.mustache;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

/**
 * The CamelMustacheTemplate header wins over the CamelMustacheResourceUri header, also when allowTemplateFromHeader is
 * an option of the endpoint (not of the component).
 */
public class MustacheTemplateHeaderWinsTest extends CamelTestSupport {

    @Test
    void testTemplateHeaderWinsOverResourceUriHeader() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Body='The Body'");
        mock.message(0).header(MustacheConstants.MUSTACHE_TEMPLATE).isNull();
        mock.message(0).header(MustacheConstants.MUSTACHE_RESOURCE_URI).isNull();

        template.send("direct:start", e -> {
            e.getIn().setBody("The Body");
            e.getIn().setHeader(MustacheConstants.MUSTACHE_TEMPLATE, "Body='{{body}}'");
            e.getIn().setHeader(MustacheConstants.MUSTACHE_RESOURCE_URI, "/another.mustache");
        });

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .to("mustache:simple.mustache?allowTemplateFromHeader=true")
                        .to("mock:result");
            }
        };
    }
}
