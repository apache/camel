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
package org.apache.camel.impl;

import java.net.CookiePolicy;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.GeneratedPropertyConfigurer;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.spi.PropertyConfigurerGetter;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.component.PropertyConfigurerSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * An autowired option that is a list only takes a list with elements of the type of the option.
 */
public class DefaultComponentAutowiredListTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testListOfTheType() throws Exception {
        List<CookiePolicy> policies = List.of(CookiePolicy.ACCEPT_ALL, CookiePolicy.ACCEPT_NONE);
        assertAutowired(policies, policies);
    }

    @Test
    public void testListOfAnotherType() throws Exception {
        assertAutowired(null, List.of("DK", "NO"));
    }

    @Test
    public void testListWithSomeElementsOfAnotherType() throws Exception {
        assertAutowired(null, List.of(CookiePolicy.ACCEPT_ALL, "NO"));
        assertAutowired(null, Arrays.asList(CookiePolicy.ACCEPT_ALL, null));
    }

    @Test
    public void testEmptyList() throws Exception {
        assertAutowired(null, List.of());
    }

    @Test
    public void testNoList() throws Exception {
        assertAutowired(null, null);
    }

    private void assertAutowired(List<?> expected, List<?> bean) throws Exception {
        context.removeEndpoints("mycomponent:*");
        context.getRegistry().unbind("list");
        context.removeComponent("mycomponent");
        context.getRegistry().bind("mycomponent-component", new MyConfigurer());
        if (bean != null) {
            context.getRegistry().bind("list", bean);
        }
        context.addComponent("mycomponent", new MyComponent(context));

        assertSame(expected, context.getComponent("mycomponent", MyComponent.class).policies);
        assertSame(expected, context.getEndpoint("mycomponent:foo", MyEndpoint.class).policies);
    }

    private static final class MyComponent extends DefaultComponent {

        private List<CookiePolicy> policies;

        private MyComponent(CamelContext context) {
            super(context);
        }

        @Override
        protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
            return new MyEndpoint(uri, this);
        }

        @Override
        public PropertyConfigurer getEndpointPropertyConfigurer() {
            return new MyConfigurer();
        }
    }

    private static final class MyEndpoint extends DefaultEndpoint {

        private List<CookiePolicy> policies;

        private MyEndpoint(String uri, MyComponent component) {
            super(uri, component);
        }

        @Override
        public Producer createProducer() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Consumer createConsumer(Processor processor) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class MyConfigurer extends PropertyConfigurerSupport
            implements GeneratedPropertyConfigurer, PropertyConfigurerGetter {

        @Override
        public String[] getAutowiredNames() {
            return new String[] { "policies" };
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean configure(CamelContext camelContext, Object target, String name, Object value, boolean ignoreCase) {
            if (!"policies".equals(name)) {
                return false;
            }
            if (target instanceof MyComponent component) {
                component.policies = (List<CookiePolicy>) value;
            } else {
                ((MyEndpoint) target).policies = (List<CookiePolicy>) value;
            }
            return true;
        }

        @Override
        public Class<?> getOptionType(String name, boolean ignoreCase) {
            return "policies".equals(name) ? List.class : null;
        }

        @Override
        public Object getCollectionValueType(Object target, String name, boolean ignoreCase) {
            return "policies".equals(name) ? CookiePolicy.class : null;
        }

        @Override
        public Object getOptionValue(Object target, String name, boolean ignoreCase) {
            return null;
        }
    }
}
