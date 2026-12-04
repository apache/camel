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
package org.apache.camel.component.jetty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.support.EventNotifierSupport;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.is;

public class JettyEventNotifierTest extends BaseJettyTest {

    // events are notified from the Jetty thread, possibly after the HTTP response was received by the client
    private final List<String> events = new CopyOnWriteArrayList<>();

    @Test
    void testEventNotifierOk() throws Exception {
        context.getManagementStrategy().addEventNotifier(new MyEventListener());
        events.clear();

        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("jetty:http://0.0.0.0:{{port}}/camel/ok").routeId("jetty")
                            .setBody().constant("Bye World");
                }
            });

            context.start();

            given()
                    .port(getPort())
                    .body("Hello World")
                    .post("/camel/ok")
                    .then()
                    .statusCode(200)
                    .body(is("Bye World"));

            await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> Assertions.assertEquals(
                    List.of("ExchangeCreated (failed:false)", "ExchangeCompleted (failed:false)"), events));
        } finally {
            context.stop();
        }
    }

    @Test
    void testEventNotifierError() throws Exception {
        context.getManagementStrategy().addEventNotifier(new MyEventListener());
        events.clear();

        try {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("jetty:http://0.0.0.0:{{port}}/camel/fail").routeId("jetty")
                            .throwException(new IllegalArgumentException("Forced error"));
                }
            });

            context.start();

            given()
                    .port(getPort())
                    .body("Hello World")
                    .post("/camel/fail")
                    .then()
                    .statusCode(500)
                    .body(is(""));

            await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> Assertions.assertEquals(
                    List.of("ExchangeCreated (failed:false)", "ExchangeFailed (failed:true)"), events));
        } finally {
            context.stop();
        }
    }

    class MyEventListener extends EventNotifierSupport {

        public void notify(CamelEvent event) throws Exception {
            if (event.getSource() instanceof Exchange) {
                Exchange ex = (Exchange) event.getSource();
                events.add(event.getType().name() + " (failed:" + ex.isFailed() + ")");
            }
        }
    }

}
