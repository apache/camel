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
package org.apache.camel.main.scan4;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.model.ModelLifecycleStrategySupport;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.spi.RoutePolicy;
import org.apache.camel.spi.RoutePolicyFactory;
import org.apache.camel.support.EventNotifierSupport;
import org.apache.camel.support.LifecycleStrategySupport;
import org.apache.camel.support.RoutePolicySupport;

/**
 * Beans that Camel Main finds by package scan, or creates from camel.beans properties. Each records when it is used.
 */
public final class ScannedStrategies {

    public static final List<String> CALLS = new CopyOnWriteArrayList<>();

    private ScannedStrategies() {
    }

    @BindToRegistry
    public static class MyPolicyFactory implements RoutePolicyFactory {
        @Override
        public RoutePolicy createRoutePolicy(CamelContext camelContext, String routeId, NamedNode route) {
            return new RoutePolicySupport() {
                @Override
                public void onExchangeBegin(Route route, Exchange exchange) {
                    CALLS.add("policy");
                }
            };
        }
    }

    @BindToRegistry(lazy = true)
    public static class MyLazyPolicyFactory extends MyPolicyFactory {
        public MyLazyPolicyFactory() {
            CALLS.add("lazy");
        }
    }

    @BindToRegistry
    public static class MyInterceptStrategy implements InterceptStrategy {
        @Override
        public Processor wrapProcessorInInterceptors(
                CamelContext context, NamedNode definition, Processor target, Processor nextTarget) {
            return exchange -> {
                CALLS.add("intercept");
                target.process(exchange);
            };
        }
    }

    @BindToRegistry
    public static class MyEventNotifier extends EventNotifierSupport {
        @Override
        public boolean isEnabled(CamelEvent event) {
            return event instanceof CamelEvent.ExchangeCompletedEvent;
        }

        @Override
        public void notify(CamelEvent event) {
            CALLS.add("event");
        }
    }

    @BindToRegistry
    public static class MyLifecycleStrategy extends LifecycleStrategySupport {
        @Override
        public void onContextStarted(CamelContext context) {
            CALLS.add("started");
        }
    }

    @BindToRegistry
    public static class MyModelLifecycleStrategy extends ModelLifecycleStrategySupport {
        @Override
        public void onAddRouteDefinition(RouteDefinition routeDefinition) {
            CALLS.add("model");
        }
    }
}
