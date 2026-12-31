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
package org.apache.camel.main;

import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.StartupCondition;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

public class MainStartupConditionTest {

    @Test
    public void testCustomCondition() {
        Main main = new Main();
        try {
            main.configure().withRoutesBuilderClasses("org.apache.camel.main.MainStartupConditionTest$MyRoute");
            main.configure().startupCondition().withEnabled(true).withTimeout(250).withInterval(100)
                    .withCustomClassNames("org.apache.camel.main.MainStartupConditionTest$MyCondition");
            Exception e = assertThrows(Exception.class, () -> main.start());
            Assertions.assertEquals("Startup condition timeout error", e.getCause().getMessage());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testRegistryBeanConditionFails() {
        Main main = new Main();
        try {
            main.configure().withRoutesBuilderClasses("org.apache.camel.main.MainStartupConditionTest$MyRoute");
            main.configure().startupCondition().withEnabled(true).withOnTimeout("fail").withTimeout(250).withInterval(100);
            main.addProperty("camel.beans.myCondition",
                    "#class:org.apache.camel.main.MainStartupConditionTest$MyCondition");
            Exception e = assertThrows(Exception.class, () -> main.start());
            Assertions.assertEquals("Startup condition timeout error", e.getCause().getMessage());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testRegistryBeanConditionStopsOnDefaultTimeout() {
        Main main = new Main();
        try {
            main.configure().withRoutesBuilderClasses("org.apache.camel.main.MainStartupConditionTest$MyRoute");
            main.configure().startupCondition().withEnabled(true).withTimeout(250).withInterval(100);
            main.addProperty("camel.beans.myCondition",
                    "#class:org.apache.camel.main.MainStartupConditionTest$MyCondition");
            main.start();
            Assertions.assertFalse(main.getCamelContext().isStarted());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testBindToRegistryConditionAndEarlyConditionCheckedOnce() {
        CountingCondition.COUNTER.set(0);
        MyBindRoute.CALLS.set(0);
        AtomicInteger registryBeanCalls = new AtomicInteger();
        Main main = new Main();
        try {
            main.configure().withRoutesBuilderClasses("org.apache.camel.main.MainStartupConditionTest$MyBindRoute");
            main.configure().startupCondition().withEnabled(true).withTimeout(250).withInterval(100)
                    .withCustomClassNames("org.apache.camel.main.MainStartupConditionTest$CountingCondition");
            main.bind("boundCondition", new StartupCondition() {
                @Override
                public boolean canContinue(CamelContext camelContext) {
                    registryBeanCalls.incrementAndGet();
                    return true;
                }
            });
            main.start();
            Assertions.assertEquals(1, CountingCondition.COUNTER.get());
            Assertions.assertEquals(1, registryBeanCalls.get());
            Assertions.assertEquals(1, MyBindRoute.CALLS.get());
        } finally {
            main.stop();
        }
    }

    public static class CountingCondition implements StartupCondition {

        static final AtomicInteger COUNTER = new AtomicInteger();

        @Override
        public boolean canContinue(CamelContext camelContext) {
            COUNTER.incrementAndGet();
            return true;
        }
    }

    public static class MyBindRoute extends RouteBuilder {

        static final AtomicInteger CALLS = new AtomicInteger();

        @BindToRegistry("routeBoundCondition")
        public StartupCondition routeBoundCondition() {
            return camelContext -> {
                CALLS.incrementAndGet();
                return true;
            };
        }

        @Override
        public void configure() throws Exception {
            from("direct:start")
                    .to("mock:result");
        }
    }

    public static class MyCondition implements StartupCondition {

        @Override
        public boolean canContinue(CamelContext camelContext) throws Exception {
            return false;
        }
    }

    public static class MyRoute extends RouteBuilder {

        @Override
        public void configure() throws Exception {
            from("direct:start")
                    .to("mock:result");
        }
    }

}
