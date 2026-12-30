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
package org.apache.camel.spi;

import java.util.function.Predicate;

import org.apache.camel.BindToRegistry;
import org.jspecify.annotations.Nullable;

/**
 * Processes beans as they are created or registered, applying Camel's annotation-based dependency injection.
 * <p>
 * For every bean it inspects, the post processor wires up the Camel injection annotations such as
 * {@link org.apache.camel.EndpointInject}, {@link org.apache.camel.Produce}, {@link org.apache.camel.Consume},
 * {@link org.apache.camel.BeanInject}, and {@link org.apache.camel.PropertyInject}, and binds
 * {@link org.apache.camel.BindToRegistry} beans into the {@link Registry}. Processing runs in two phases,
 * {@link #postProcessBeforeInitialization(Object, String)} and {@link #postProcessAfterInitialization(Object, String)},
 * mirroring the well-known Spring BeanPostProcessor lifecycle so a bean can be enriched both before and after its own
 * init callbacks. Runtimes that already perform their own injection (Spring, Quarkus, CDI) supply their own
 * implementations, while the default runtime uses reflection. Custom injection for 3rd-party annotations can be plugged
 * in via {@link CamelBeanPostProcessorInjector}, and {@link CamelDependencyInjectionAnnotationFactory} controls how
 * {@link org.apache.camel.BindToRegistry} beans are bound. Bean post processing can be disabled via
 * {@link #setEnabled(boolean)} for runtimes that do not use these Camel features.
 * <p>
 * See <a href="https://camel.apache.org/manual/bean-integration.html#_using_beaninject">Bean Injection</a> in the Camel
 * user manual.
 *
 * @see   CamelBeanPostProcessorInjector
 * @see   CamelDependencyInjectionAnnotationFactory
 * @see   Injector
 * @since 3.0
 */
public interface CamelBeanPostProcessor {

    /**
     * Apply this post processor to the given new bean instance <i>before</i> any bean initialization callbacks (like
     * <code>afterPropertiesSet</code> or a custom init-method). The bean will already be populated with property
     * values. The returned bean instance may be a wrapper around the original.
     *
     * @param  bean      the new bean instance
     * @param  beanName  the name of the bean
     * @return           the bean instance to use, either the original or a wrapped one; if <code>null</code>, no
     *                   subsequent BeanPostProcessors will be invoked
     * @throws Exception is thrown if error post processing bean
     */
    default @Nullable Object postProcessBeforeInitialization(Object bean, @Nullable String beanName) throws Exception {
        return bean;
    }

    /**
     * Apply this post processor to the given new bean instance <i>after</i> any bean initialization callbacks (like
     * <code>afterPropertiesSet</code> or a custom init-method). The bean will already be populated with property
     * values. The returned bean instance may be a wrapper around the original.
     *
     * @param  bean      the new bean instance
     * @param  beanName  the name of the bean
     * @return           the bean instance to use, either the original or a wrapped one; if <code>null</code>, no
     *                   subsequent BeanPostProcessors will be invoked
     * @throws Exception is thrown if error post processing bean
     */
    default @Nullable Object postProcessAfterInitialization(Object bean, @Nullable String beanName) throws Exception {
        return bean;
    }

    /**
     * Can be used to turn off bean post processing.
     *
     * Be careful to turn this off, as this means that beans that use Camel annotations such as
     * {@link org.apache.camel.EndpointInject}, {@link org.apache.camel.ProducerTemplate},
     * {@link org.apache.camel.Produce}, {@link org.apache.camel.Consume} etc will not be injected and in use.
     *
     * Turning this off should only be done if you are sure you do not use any of these Camel features.
     */
    default void setEnabled(boolean enabled) {
        // noop
    }

    /**
     * Whether bean post processing is enabled.
     */
    default boolean isEnabled() {
        return true;
    }

    /**
     * Sets whether to unbind any existing beans before binding a bean to the registry.
     *
     * @see #isUnbindEnabled()
     */
    default void setUnbindEnabled(boolean unbindEnabled) {
        // noop
    }

    /**
     * Can be used to unbind any existing beans before binding a bean to the registry.
     *
     * Be careful to enable this, as this will unbind all beans with the given id. This is used in special use-cases
     * such as reloading of Camel routes which triggered updating beans that have their implementation re-compiled and
     * re-loaded.
     */
    default boolean isUnbindEnabled() {
        return false;
    }

    /**
     * Adds a custom bean post injector
     *
     * @param injector the custom injector
     */
    default void addCamelBeanPostProjectInjector(CamelBeanPostProcessorInjector injector) {
        // noop
    }

    /**
     * Custom strategy for handling {@link BindToRegistry} beans and whether they are lazy or not.
     */
    void setLazyBeanStrategy(Predicate<BindToRegistry> strategy);

    /**
     * Custom strategy for handling {@link BindToRegistry} beans and whether they are lazy or not.
     */
    Predicate<BindToRegistry> getLazyBeanStrategy();

}
