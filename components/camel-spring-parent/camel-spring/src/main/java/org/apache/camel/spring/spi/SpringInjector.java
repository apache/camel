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

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Injector;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.support.AbstractBeanFactory;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * A Spring implementation of {@link Injector} allowing Spring to be used to dependency inject newly created POJOs
 */
public class SpringInjector implements Injector {
    // the bean of the current thread which the camel post processor has already processed
    private static final ThreadLocal<Object> POST_PROCESSED = new ThreadLocal<>();

    private final ConfigurableApplicationContext applicationContext;
    private CamelContext camelContext;
    private int autowireMode = AutowireCapableBeanFactory.AUTOWIRE_CONSTRUCTOR;
    private boolean dependencyCheck;

    public SpringInjector(ConfigurableApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @Override
    public <T> T newInstance(Class<T> type) {
        return newInstance(type, true);
    }

    @Override
    public <T> T newInstance(Class<T> type, String factoryMethod) {
        return newInstance(type, null, factoryMethod);
    }

    @Override
    public <T> T newInstance(Class<T> type, Class<?> factoryClass, String factoryMethod) {
        Class<?> target = factoryClass != null ? factoryClass : type;
        T answer = null;
        try {
            // lookup factory method
            Method fm = target.getMethod(factoryMethod);
            if (Modifier.isStatic(fm.getModifiers()) && Modifier.isPublic(fm.getModifiers())
                    && fm.getReturnType() != Void.class) {
                Object obj = fm.invoke(null);
                answer = type.cast(obj);
            }
            // inject camel context if needed
            CamelContextAware.trySetCamelContext(answer, camelContext);
        } catch (Exception e) {
            throw new RuntimeCamelException("Error invoking factory method: " + factoryMethod + " on class: " + target, e);
        }
        return answer;
    }

    @Override
    public <T> T newInstance(Class<T> type, boolean postProcessBean) {
        Object value;
        if (postProcessBean) {
            value = applicationContext.getBeanFactory().createBean(type, autowireMode, dependencyCheck);
        } else {
            value = applicationContext.getBeanFactory().createBean(type, AutowireCapableBeanFactory.AUTOWIRE_NO, false);
        }
        return type.cast(value);
    }

    @Override
    public <T> T newInstance(Class<T> type, Consumer<T> configurer) {
        AutowireCapableBeanFactory factory = applicationContext.getBeanFactory();
        T bean = type.cast(factory.autowire(type, autowireMode, dependencyCheck));
        if (autowireMode == AutowireCapableBeanFactory.AUTOWIRE_CONSTRUCTOR) {
            // only the constructor has been autowired, so inject the annotated fields and methods as well
            factory.autowireBean(bean);
        }
        // the setters may need the camel context
        CamelContextAware.trySetCamelContext(bean, camelContext);
        // inject the camel annotations first, so the configurer wins over them (such as @PropertyInject)
        if (factory instanceof AbstractBeanFactory abf) {
            for (BeanPostProcessor processor : abf.getBeanPostProcessors()) {
                if (processor instanceof org.apache.camel.spi.CamelBeanPostProcessor) {
                    processor.postProcessBeforeInitialization(bean, type.getName());
                }
            }
        }
        configurer.accept(bean);
        // an init callback can create another bean
        Object previous = POST_PROCESSED.get();
        POST_PROCESSED.set(bean);
        try {
            // the init callbacks can use the configured properties (this may return a proxy of the bean)
            return type.cast(factory.initializeBean(bean, type.getName()));
        } finally {
            if (previous != null) {
                POST_PROCESSED.set(previous);
            } else {
                POST_PROCESSED.remove();
            }
        }
    }

    /**
     * Whether {@link #newInstance(Class, Consumer)} has already injected the camel annotations of the bean, so the
     * camel post processor must not do it again.
     *
     * @since 4.25
     */
    public static boolean isPostProcessed(Object bean) {
        return bean != null && POST_PROCESSED.get() == bean;
    }

    @Override
    public boolean supportsAutoWiring() {
        return true;
    }

    public int getAutowireMode() {
        return autowireMode;
    }

    public void setAutowireMode(int autowireMode) {
        this.autowireMode = autowireMode;
    }

    public boolean isDependencyCheck() {
        return dependencyCheck;
    }

    public void setDependencyCheck(boolean dependencyCheck) {
        this.dependencyCheck = dependencyCheck;
    }

    public CamelContext getCamelContext() {
        return camelContext;
    }

    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public ConfigurableApplicationContext getApplicationContext() {
        return applicationContext;
    }
}
