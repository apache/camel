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

import java.util.Collections;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.main.scan4.ScannedStrategies;
import org.apache.camel.main.scan4.ScannedStrategies.MyEventNotifier;
import org.apache.camel.main.scan4.ScannedStrategies.MyInterceptStrategy;
import org.apache.camel.main.scan4.ScannedStrategies.MyLifecycleStrategy;
import org.apache.camel.main.scan4.ScannedStrategies.MyModelLifecycleStrategy;
import org.apache.camel.main.scan4.ScannedStrategies.MyPolicyFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The strategies that are bound to the registry after Camel Main has looked them up the first time must be in use, and
 * each only once.
 */
public class MainBindToRegistryStrategyTest {

    @BeforeEach
    public void clear() {
        ScannedStrategies.CALLS.clear();
    }

    @Test
    public void testPackageScan() throws Exception {
        Main main = new Main();
        main.configure().withBasePackageScan("org.apache.camel.main.scan4");
        main.configure().addRoutesBuilder(new MyRoute());
        assertUsedOnce(main, 1);
        assertEquals(0, count("lazy"), "a lazy bean is not created");
    }

    @Test
    public void testCamelBeans() throws Exception {
        Main main = new Main();
        for (Class<?> type : new Class<?>[] {
                MyPolicyFactory.class, MyInterceptStrategy.class, MyEventNotifier.class, MyLifecycleStrategy.class,
                MyModelLifecycleStrategy.class }) {
            main.addInitialProperty("camel.beans." + type.getSimpleName(), "#class:" + type.getName());
        }
        main.configure().addRoutesBuilder(new MyRoute());
        assertUsedOnce(main, 1);
    }

    @Test
    public void testBoundByRouteBuilder() throws Exception {
        Main main = new Main();
        main.configure().addRoutesBuilder(new MyBindingRoute());
        // the route is added before its beans are used
        assertUsedOnce(main, 0);
    }

    @Test
    public void testBoundBeforeStart() throws Exception {
        Main main = new Main();
        main.bind("policy", new MyPolicyFactory());
        main.bind("intercept", new MyInterceptStrategy());
        main.bind("event", new MyEventNotifier());
        main.bind("lifecycle", new MyLifecycleStrategy());
        main.bind("model", new MyModelLifecycleStrategy());
        main.configure().addRoutesBuilder(new MyRoute());
        assertUsedOnce(main, 1);
    }

    private static void assertUsedOnce(Main main, int model) throws Exception {
        main.start();
        try {
            main.getCamelTemplate().sendBody("direct:start", "Hello");
        } finally {
            main.stop();
        }
        assertEquals(model, count("model"), "ModelLifecycleStrategy");
        assertEquals(1, count("started"), "LifecycleStrategy");
        assertEquals(1, count("policy"), "RoutePolicyFactory");
        assertEquals(1, count("intercept"), "InterceptStrategy");
        assertEquals(1, count("event"), "EventNotifier");
    }

    private static int count(String call) {
        return Collections.frequency(ScannedStrategies.CALLS, call);
    }

    public static class MyRoute extends RouteBuilder {
        @Override
        public void configure() {
            from("direct:start").setBody(constant("Bye"));
        }
    }

    public static class MyBindingRoute extends MyRoute {
        @BindToRegistry
        public MyPolicyFactory policyBean() {
            return new MyPolicyFactory();
        }

        @BindToRegistry
        public MyInterceptStrategy interceptBean() {
            return new MyInterceptStrategy();
        }

        @BindToRegistry
        public MyEventNotifier eventBean() {
            return new MyEventNotifier();
        }

        @BindToRegistry
        public MyLifecycleStrategy lifecycleBean() {
            return new MyLifecycleStrategy();
        }
    }
}
