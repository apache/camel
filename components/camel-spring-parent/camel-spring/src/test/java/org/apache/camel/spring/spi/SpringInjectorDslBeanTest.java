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
package org.apache.camel.spring.spi;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.PropertyInject;
import org.apache.camel.RouteTemplateContext;
import org.apache.camel.model.BeanFactoryDefinition;
import org.apache.camel.model.BeanModelHelper;
import org.apache.camel.model.DefaultRouteTemplateContext;
import org.apache.camel.model.RouteTemplateDefinition;
import org.apache.camel.spring.SpringCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The beans of the DSL get their properties before Spring calls their init callbacks.
 */
class SpringInjectorDslBeanTest {

    private final List<String> postProcessed = new ArrayList<>();
    private AnnotationConfigApplicationContext spring;
    private SpringCamelContext context;

    @BeforeEach
    void setUp() {
        spring = new AnnotationConfigApplicationContext();
        spring.registerBean(MyService.class);
        spring.registerBean(CamelBeanPostProcessor.class);
        spring.registerBean("recorder", BeanPostProcessor.class, () -> new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof MyBean myBean) {
                    postProcessed.add(myBean.name);
                }
                return bean;
            }
        });
        spring.refresh();
        context = new SpringCamelContext(spring);
        spring.getBean(CamelBeanPostProcessor.class).setCamelContext(context);
        context.build();
    }

    @AfterEach
    void tearDown() {
        context.stop();
        spring.close();
    }

    @Test
    void testPropertiesAreSetBeforeInitCallbacks() throws Exception {
        BeanFactoryDefinition<?> def = definition(MyBean.class);
        def.setProperties(Map.of("name", "Camel"));

        MyBean bean = (MyBean) BeanModelHelper.newInstance(def, context);

        assertMyBean(bean);
    }

    @Test
    void testPropertiesOfLocalBeanAreSetBeforeInitCallbacks() throws Exception {
        BeanFactoryDefinition<?> def = definition(MyBean.class);
        def.setProperties(Map.of("name", "Camel"));
        RouteTemplateContext rtc = new DefaultRouteTemplateContext(context);
        BeanModelHelper.bind(def, rtc);

        MyBean bean = rtc.getLocalBeanRepository().lookupByNameAndType("myBean", MyBean.class);

        assertMyBean(bean);
    }

    @Test
    void testBeanWithoutProperties() throws Exception {
        MyBean bean = (MyBean) BeanModelHelper.newInstance(definition(MyBean.class), context);

        assertEquals(1, bean.initCalls);
        assertNotNull(bean.service);
    }

    @Test
    void testConstructorIsAutowired() throws Exception {
        BeanFactoryDefinition<?> def = definition(MyConstructorBean.class);
        def.setProperties(Map.of("name", "Camel"));

        MyConstructorBean bean = (MyConstructorBean) BeanModelHelper.newInstance(def, context);

        assertSame(spring.getBean(MyService.class), bean.service);
        assertEquals("Camel", bean.nameAtInit);
    }

    @Test
    void testPropertyWinsOverPropertyInject() throws Exception {
        BeanFactoryDefinition<?> def = definition(MyInjectedBean.class);
        def.setProperties(Map.of("name", "Camel"));

        MyInjectedBean bean = (MyInjectedBean) BeanModelHelper.newInstance(def, context);

        assertEquals("Camel", bean.name);
        assertEquals("Camel", bean.nameAtInit);
        // injected as the DSL does not set it
        assertEquals("injected", bean.otherAtInit);
        // the next bean is injected as normal
        assertEquals("injected", context.getInjector().newInstance(MyInjectedBean.class).name);
    }

    private void assertMyBean(MyBean bean) {
        assertEquals("Camel", bean.nameAtInit);
        assertEquals(1, bean.initCalls);
        assertEquals(List.of("Camel"), postProcessed);
        assertSame(spring.getBean(MyService.class), bean.service);
        assertSame(context, bean.contextAtSetter);
    }

    private static BeanFactoryDefinition<?> definition(Class<?> type) {
        BeanFactoryDefinition<RouteTemplateDefinition> def = new BeanFactoryDefinition<>();
        def.setName("myBean");
        def.setType(type.getName());
        return def;
    }

    public static class MyService {
    }

    public static class MyBean implements InitializingBean, CamelContextAware {

        @Autowired
        private MyService service;
        private CamelContext camelContext;
        private String name;
        private CamelContext contextAtSetter;
        private String nameAtInit;
        private int initCalls;

        public void setName(String name) {
            this.name = name;
            this.contextAtSetter = camelContext;
        }

        @Override
        public void afterPropertiesSet() {
            nameAtInit = name;
            initCalls++;
        }

        @Override
        public CamelContext getCamelContext() {
            return camelContext;
        }

        @Override
        public void setCamelContext(CamelContext camelContext) {
            this.camelContext = camelContext;
        }
    }

    public static class MyInjectedBean implements InitializingBean {

        @PropertyInject(value = "name", defaultValue = "injected")
        private String name;
        @PropertyInject(value = "other", defaultValue = "injected")
        private String other;
        private String nameAtInit;
        private String otherAtInit;

        public void setName(String name) {
            this.name = name;
        }

        @Override
        public void afterPropertiesSet() {
            nameAtInit = name;
            otherAtInit = other;
        }
    }

    public static class MyConstructorBean implements InitializingBean {

        private final MyService service;
        private String name;
        private String nameAtInit;

        // the DSL requires a public no-arg constructor
        public MyConstructorBean() {
            this(null);
        }

        public MyConstructorBean(MyService service) {
            this.service = service;
        }

        public void setName(String name) {
            this.name = name;
        }

        @Override
        public void afterPropertiesSet() {
            nameAtInit = name;
        }
    }
}
