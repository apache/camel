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
package org.apache.camel.component.quartz;

import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;

public class QuartzAddDynamicRouteTest extends BaseQuartzTest {
    protected MockEndpoint resultEndpoint;

    @Test
    public void testAddDynamicRoute() throws Exception {
        resultEndpoint = getMockEndpoint("mock:result");
        resultEndpoint.expectedMessageCount(1);

        template.sendBody("direct:foo", "Hello World");

        resultEndpoint.assertIsSatisfied();

        // reset and add a new dynamic route
        resultEndpoint.reset();
        resultEndpoint.expectedMessageCount(2);
        // the scheduler is already running, so the trigger is scheduled when the endpoint starts, before the consumer
        // starts: a job that fires in between is lost. Keep the scheduler in standby until the route has started
        Scheduler scheduler = context.getComponent("quartz", QuartzComponent.class).getScheduler();
        scheduler.standby();

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("quartz://myGroup/myTimerName?trigger.repeatInterval=200&trigger.repeatCount=1").routeId("myRoute")
                        .to("direct:foo");
            }
        });

        // the route has started: the triggers can fire now
        scheduler.start();

        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:foo").to("mock:result");
            }
        };
    }
}
