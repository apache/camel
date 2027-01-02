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

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.ComponentResolver;
import org.apache.camel.spi.GeneratedPropertyConfigurer;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.component.PropertyConfigurerSupport;
import org.apache.camel.util.OrderedLocationProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A component that reads its options when it is initialized, such as the AMQP component, gets them from the properties.
 */
public class MainComponentOptionsInInitTest {

    @Test
    public void theOptionsAreSetBeforeTheComponentIsInitialized() {
        Main main = main();
        main.addProperty("camel.component.my.url", "tcp://one");
        try {
            main.start();

            MyComponent my = main.getCamelContext().getComponent("my", MyComponent.class);
            assertThat(my.urlInInit).isEqualTo("tcp://one");
            assertThat(my.isStarted()).isTrue();
        } finally {
            main.stop();
        }
    }

    @Test
    public void theOptionsAreSetBeforeTheComponentIsInitializedAgainOnReload() throws Exception {
        Main main = main();
        main.addProperty("camel.component.my.url", "tcp://one");
        try {
            main.start();
            MyComponent before = main.getCamelContext().getComponent("my", MyComponent.class);

            MainPropertiesReload reload = new MainPropertiesReload(main);
            reload.setCamelContext(main.getCamelContext());
            OrderedLocationProperties changed = new OrderedLocationProperties();
            changed.put("file:application.properties", "camel.component.my.url", "tcp://two");
            reload.onChanged("file:application.properties", changed);

            MyComponent after = main.getCamelContext().getComponent("my", MyComponent.class);
            assertThat(after).isNotSameAs(before);
            assertThat(after.urlInInit).isEqualTo("tcp://two");
            assertThat(after.isStarted()).isTrue();
        } finally {
            main.stop();
        }
    }

    private static Main main() {
        Main main = new Main();
        main.setDefaultPropertyPlaceholderLocation("false");
        main.addMainListener(new MainListenerSupport() {
            @Override
            public void beforeInitialize(BaseMainSupport main) {
                CamelContext context = main.getCamelContext();
                // a new component each time it is resolved
                context.getCamelContextExtension().addContextPlugin(ComponentResolver.class,
                        (name, ctx) -> "my".equals(name) ? new MyComponent() : null);
            }
        });
        return main;
    }

    private static final class MyComponent extends DefaultComponent {

        private String url;
        private String urlInInit;

        @Override
        protected void doInit() throws Exception {
            super.doInit();
            urlInInit = url;
        }

        @Override
        public PropertyConfigurer getComponentPropertyConfigurer() {
            return new MyComponentConfigurer();
        }

        @Override
        protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
            return null;
        }
    }

    private static final class MyComponentConfigurer extends PropertyConfigurerSupport implements GeneratedPropertyConfigurer {

        @Override
        public boolean configure(CamelContext camelContext, Object target, String name, Object value, boolean ignoreCase) {
            if ("url".equals(name)) {
                ((MyComponent) target).url = value.toString();
                return true;
            }
            return false;
        }
    }
}
