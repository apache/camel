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
package org.apache.camel.component.bean;

import java.util.Map;

import org.apache.camel.BeanScope;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;

/**
 * Invoke a method of a Java bean, looked up by name in the Camel registry or created from a class name.
 */
@UriEndpoint(firstVersion = "1.0.0", scheme = "bean", title = "Bean", syntax = "bean:beanName", producerOnly = true,
             remote = false, category = { Category.CORE, Category.SCRIPT })
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The first parameter of the method gets the body, converted to its type: a"
                                                + " String parameter gets a Map or a POJO as its toString(), so marshal it"
                                                + " first"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   description = "What the method returns, also when it returns null. A void method leaves"
                                                 + " the body unchanged"))
public class BeanEndpoint extends DefaultEndpoint {
    private transient BeanHolder beanHolder;
    private transient BeanProcessor processor;
    @UriPath(label = "common",
             description = "The name of the bean to invoke. The bean component looks it up in the Camel registry and,"
                           + " when no bean has that name, takes it as a class name and creates an instance."
                           + " The class component takes it as the fully qualified class name.")
    @Metadata(required = true)
    private String beanName;
    @UriParam(label = "common",
              description = "The name of the method to invoke on the bean. When not set, Camel chooses the method with"
                            + " the bean binding rules, for example the method annotated with @Handler or the method"
                            + " whose parameter matches the message body. Parameters can follow in parentheses, as types"
                            + " to choose among overloaded methods, such as foo(String), or as values to bind, such as"
                            + " foo(${body}, true).")
    private String method;
    @UriParam(label = "common", defaultValue = "Singleton",
              description = "How long a bean instance is reused. Singleton: the bean is looked up or created once and"
                            + " used for the lifetime of the endpoint, so it must be thread-safe. Request: one instance per"
                            + " exchange, so the bean can keep state while the same exchange calls it several times."
                            + " Prototype: the bean is looked up or created on each call, and a bean from a registry such as"
                            + " Spring or CDI is a new instance only when that registry creates one.")
    private BeanScope scope = BeanScope.Singleton;
    @UriParam(prefix = "bean.", label = "advanced", multiValue = true,
              description = "Properties to set on the bean, each given with the bean. prefix: bean.timeout=5000 calls"
                            + " setTimeout(5000) on the bean. The properties are set each time the bean is looked up or"
                            + " created, once for Singleton scope, so a bean from the registry is changed for every user"
                            + " of it.")
    private Map<String, Object> parameters;

    public BeanEndpoint() {
        setExchangePattern(ExchangePattern.InOut);
    }

    public BeanEndpoint(String endpointUri, Component component, BeanProcessor processor) {
        super(endpointUri, component);
        this.processor = processor;
        setExchangePattern(ExchangePattern.InOut);
    }

    public BeanEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
        setExchangePattern(ExchangePattern.InOut);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new BeanProducer(this, processor);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("You cannot consume from a bean endpoint");
    }

    public BeanProcessor getProcessor() {
        return processor;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (processor == null) {
            ObjectHelper.notNull(beanName, "beanName", this);
            BeanHolder holder = getBeanHolder();
            if (holder == null) {
                ParameterMappingStrategy strategy
                        = ParameterMappingStrategyHelper.createParameterMappingStrategy(getCamelContext());
                BeanComponent bean = getCamelContext().getComponent("bean", BeanComponent.class);
                RegistryBean registryBean
                        = new RegistryBean(getCamelContext(), beanName, strategy, bean);
                if (scope == BeanScope.Singleton) {
                    // if singleton then create a cached holder that use the same singleton instance
                    holder = registryBean.createCacheHolder();
                } else {
                    holder = registryBean;
                }
            } else if (holder instanceof ConstantTypeBeanHolder typeBeanHolder && scope == BeanScope.Singleton) {
                // ClassComponent pre-sets a ConstantTypeBeanHolder which creates a new instance per exchange,
                // so for singleton scope we must cache the bean instance
                holder = typeBeanHolder.createCacheHolder();
            } else if (holder instanceof ConstantBeanHolder
                    && (scope == BeanScope.Prototype || scope == BeanScope.Request)) {
                // ClassComponent pre-sets a ConstantBeanHolder (single instance) when bean.xxx options are present,
                // so for prototype and request scope we must use a type holder that creates new instances
                // (the options are applied to each new instance)
                ParameterMappingStrategy strategy
                        = ParameterMappingStrategyHelper.createParameterMappingStrategy(getCamelContext());
                BeanComponent bean = getCamelContext().getComponent("bean", BeanComponent.class);
                holder = new ConstantTypeBeanHolder(holder.getBeanInfo().getType(), getCamelContext(), strategy, bean);
            }
            if (scope == BeanScope.Request) {
                // wrap in registry scoped
                holder = new RequestBeanHolder(holder);
            }
            processor = new BeanProcessor(holder);
            if (method != null) {
                processor.setMethod(method);
            }
            processor.setScope(scope);
            if (parameters != null) {
                holder.setOptions(parameters);
            }
        }
    }

    // Properties
    //-------------------------------------------------------------------------

    public String getBeanName() {
        return beanName;
    }

    /**
     * The name of the bean to invoke. The bean component looks it up in the Camel registry and, when no bean has that
     * name, takes it as a class name and creates an instance. The class component takes it as the fully qualified class
     * name.
     */
    public void setBeanName(String beanName) {
        this.beanName = beanName;
    }

    public BeanScope getScope() {
        return scope;
    }

    /**
     * How long a bean instance is reused. Singleton: the bean is looked up or created once and used for the lifetime of
     * the endpoint, so it must be thread-safe. Request: one instance per exchange, so the bean can keep state while the
     * same exchange calls it several times. Prototype: the bean is looked up or created on each call, and a bean from a
     * registry such as Spring or CDI is a new instance only when that registry creates one.
     */
    public void setScope(BeanScope scope) {
        this.scope = scope;
    }

    public String getMethod() {
        return method;
    }

    /**
     * The name of the method to invoke on the bean. When not set, Camel chooses the method with the bean binding rules,
     * for example the method annotated with &#64;Handler or the method whose parameter matches the message body.
     * Parameters can follow in parentheses, as types to choose among overloaded methods, such as foo(String), or as
     * values to bind, such as foo(${body}, true).
     */
    public void setMethod(String method) {
        this.method = method;
    }

    public BeanHolder getBeanHolder() {
        return beanHolder;
    }

    public void setBeanHolder(BeanHolder beanHolder) {
        this.beanHolder = beanHolder;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    /**
     * Properties to set on the bean, each given with the bean. prefix: bean.timeout=5000 calls setTimeout(5000) on the
     * bean. The properties are set each time the bean is looked up or created, once for Singleton scope, so a bean from
     * the registry is changed for every user of it.
     */
    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    // Implementation methods
    //-------------------------------------------------------------------------

    @Override
    protected String createEndpointUri() {
        return "bean:" + getBeanName() + (method != null ? "?method=" + method : "");
    }
}
