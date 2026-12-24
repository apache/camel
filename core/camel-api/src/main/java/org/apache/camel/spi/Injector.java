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

import java.util.function.Consumer;

/**
 * Pluggable strategy for instantiating objects, optionally performing dependency injection as part of creation.
 * <p>
 * Camel uses the injector whenever it needs to create an instance of a user-supplied type (beans, processors, type
 * converters, and so on) so that the surrounding runtime controls instantiation. The default implementation uses
 * straightforward reflection, while runtimes such as Spring or Quarkus provide implementations that resolve and inject
 * dependencies through their own container. The {@link #newInstance(Class)} overloads support creation via a public
 * no-arg constructor, a static factory method, a factory class, and with or without bean post processing applied by
 * {@link CamelBeanPostProcessor}. {@link #supportsAutoWiring()} reports whether the injector can autowire constructor
 * dependencies.
 * <p>
 * See <a href="https://camel.apache.org/manual/bean-integration.html">Bean Integration</a> in the Camel user manual.
 *
 * @see CamelBeanPostProcessor
 */
public interface Injector {

    /**
     * Instantiates a new instance of the given type; possibly injecting values into the object in the process (bean
     * post processing)
     *
     * @param  type the type of object to create
     * @return      a newly created instance
     */
    <T> T newInstance(Class<T> type);

    /**
     * Instantiates a new instance of the given type by using the factory method (this will not perform bean post
     * processing)
     *
     * @param  type          the type of object to create
     * @param  factoryMethod to create the new instance via factory method which must be public static and return the
     *                       type
     * @return               a newly created instance
     */
    <T> T newInstance(Class<T> type, String factoryMethod);

    /**
     * Instantiates a new instance of the given type by using the factory class (this will not perform bean post
     * processing)
     *
     * @param  type          the type of object to create
     * @param  factoryClass  to create the new instance via factory class
     * @param  factoryMethod to create the new instance via factory method which must be public static and return the
     *                       type
     * @return               a newly created instance
     */
    <T> T newInstance(Class<T> type, Class<?> factoryClass, String factoryMethod);

    /**
     * Instantiates a new instance of the given type; possibly injecting values into the object in the process (bean
     * post processing if enabled)
     *
     * @param  type            the type of object to create
     * @param  postProcessBean whether to post process the bean
     * @return                 a newly created instance
     */
    <T> T newInstance(Class<T> type, boolean postProcessBean);

    /**
     * Instantiates a new instance of the given type, and configures it before the init callbacks of the runtime are
     * called (such as {@code afterPropertiesSet} and {@code @PostConstruct} with Spring).
     * <p>
     * The default implementation is for injectors without such callbacks, and configures the instance after it has been
     * created by {@link #newInstance(Class)}.
     *
     * @param  type       the type of object to create
     * @param  configurer configures the created instance, such as setting its properties
     * @return            a newly created and configured instance
     * @since             4.25
     */
    default <T> T newInstance(Class<T> type, Consumer<T> configurer) {
        T answer = newInstance(type);
        configurer.accept(answer);
        return answer;
    }

    /**
     * Whether the injector supports creating new instances using auto-wiring. If this is possible then bean instances
     * is attempt first to be created this way and if not, then the bean can only be created if there is a public no-arg
     * constructor.
     */
    boolean supportsAutoWiring();

}
