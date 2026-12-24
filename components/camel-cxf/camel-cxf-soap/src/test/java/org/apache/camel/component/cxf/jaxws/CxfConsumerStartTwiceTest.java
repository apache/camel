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
package org.apache.camel.component.cxf.jaxws;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CxfConsumerStartTwiceTest {
    private static AvailablePortFinder.Port PORT;

    @BeforeAll
    static void allocatePorts() {
        PORT = AvailablePortFinder.find();
    }

    @AfterAll
    static void releasePorts() {
        if (PORT != null) {
            PORT.release();
        }
    }

    @Test
    public void startServiceTwice() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            final String fromStr = "cxf:http://localhost:" + PORT.getPort() + "/"
                                   + this.getClass().getSimpleName()
                                   + "/test?serviceClass=org.apache.camel.component.cxf.jaxws.HelloService";

            //add the same route twice...
            context.addRoutes(new RouteBuilder() {
                public void configure() {
                    from(fromStr)
                            .to("log:POJO");
                }
            });

            context.addRoutes(new RouteBuilder() {
                public void configure() {
                    from(fromStr)
                            .to("log:POJO");
                }
            });

            Exception ex = assertThrows(Exception.class, context::start);
            // Camel assigns the ids of the two routes, so the message must name another route than the one that failed
            String endpoint = "cxf://http://localhost:" + PORT.getPort() + "/" + getClass().getSimpleName()
                              + "/test?serviceClass=org.apache.camel.component.cxf.jaxws.HelloService";
            String regex = "Failed to start route: (route[0-9]+) because: Multiple consumers for the same endpoint is not"
                           + " allowed: " + Pattern.quote(endpoint) + ", already consumed by route: (route[0-9]+)$";
            Matcher matcher = Pattern.compile(regex).matcher(ex.getMessage());
            assertTrue(matcher.find(), ex.getMessage());
            assertNotEquals(matcher.group(1), matcher.group(2));

            context.stop();
        }
    }

}
