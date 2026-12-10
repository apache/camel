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
package org.apache.camel.component.netty;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class NettyUDPSyncTest extends BaseNettyTest {
    private static final String RESPONSE
            = "Go tell the Spartans, thou that passest by, That faithful to their precepts here we lie.";
    private static final String REQUEST
            = "After the Battle of Thermopylae in 480 BC - Simonides of Ceos (c. 556 BC-468 BC), Greek lyric poet wrote ";

    @Override
    protected boolean isUseSharedEventLoopGroups() {
        // the UDP consumer and producer create and stop event loops of their own, which this test keeps covered
        return false;
    }

    @Test
    public void testUDPStringInOutWithNettyConsumer() {
        for (int i = 0; i < 5; i++) {
            String response = template.requestBody(
                    "netty:udp://localhost:{{port}}?sync=true",
                    REQUEST, String.class);
            assertEquals(RESPONSE, response);
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty:udp://localhost:{{port}}?sync=true")
                        .process(new Processor() {
                            public void process(Exchange exchange) {
                                exchange.getMessage().setBody(RESPONSE);
                            }
                        });
            }
        };
    }

}
