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
package org.apache.camel.language.joor;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * A local bean of a route template, created by a java script.
 */
public class JoorTemplateBeanTest extends CamelTestSupport {

    @Override
    @SuppressWarnings("deprecation")
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                routeTemplate("javaTemplate")
                        .templateParameter("name")
                        .templateBean("myEcho").java("new org.apache.camel.language.joor.MyEchoBean()")
                        .from("direct:{{name}}")
                        .to("bean:{{myEcho}}?method=echo");

                routeTemplate("joorTemplate")
                        .templateParameter("name")
                        .templateBean("myEcho").joor("new org.apache.camel.language.joor.MyEchoBean()")
                        .from("direct:{{name}}")
                        .to("bean:{{myEcho}}?method=echo");

                templatedRoute("javaTemplate").parameter("name", "java");
                templatedRoute("joorTemplate").parameter("name", "joor");
            }
        };
    }

    @Test
    public void testJava() {
        Assertions.assertEquals("HiHi", template.requestBody("direct:java", "Hi", String.class));
    }

    @Test
    public void testDeprecatedJoor() {
        Assertions.assertEquals("ByeBye", template.requestBody("direct:joor", "Bye", String.class));
    }
}
