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
package org.apache.camel.component.spring.cloud.config;

import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.support.service.ServiceSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.config.ConfigData;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;

/**
 * Properties Function implementation that provides integration with Spring Cloud Config. This class allows Camel to
 * resolve property placeholders using values from Spring Cloud Config.
 * <p>
 * When a property placeholder with the prefix "spring-config:" is encountered in Camel routes or configuration, this
 * function will be called to resolve the property value from Spring Cloud Config sources.
 * <p>
 * The implementation resolves properties through the Spring {@link Environment} if available, and otherwise from the
 * Config Server directly. The environment holds the values that were loaded at startup, so when refresh is enabled the
 * Config Server is asked first, and the environment is only used for what the server does not have. When the request to
 * the server fails, the last value read from the server is used, or else the environment.
 * <p>
 * Usage example in Camel routes or configuration:
 *
 * <pre>
 * {{spring-config:my.property.name}}
 * </pre>
 *
 */
@org.apache.camel.spi.annotations.PropertiesFunction("spring-config")
public class SpringCloudConfigPropertiesFunction extends ServiceSupport
        implements PropertiesFunction, CamelContextAware, EnvironmentAware {

    private static final Logger LOG = LoggerFactory.getLogger(SpringCloudConfigPropertiesFunction.class);

    private CamelContext camelContext;

    private Environment environment;

    private volatile boolean failing;

    private final AtomicBoolean changed = new AtomicBoolean();

    /**
     * Resolves the specified property from Spring Cloud Config.
     * <p>
     * The resolution process follows these steps:
     * <ol>
     * <li>If a Spring Environment is available and refresh is not enabled, resolve the property from it</li>
     * <li>Otherwise, retrieve the configuration from Spring Config directly</li>
     * <li>Search through all available property sources for the property</li>
     * <li>Cache the result for future lookups by {@link SpringCloudConfigReloadTriggerTask}</li>
     * <li>If the Config Server does not have the property, fall back to the Spring Environment</li>
     * <li>If the request to the Config Server fails and a Spring Environment is available, use the last value read from
     * the server, or else the Spring Environment</li>
     * </ol>
     *
     * @param  remainder             the property name to resolve (without the "spring-config:" prefix)
     * @return                       the property value, or null if not found
     * @throws RuntimeCamelException if the Spring Config data cannot be retrieved, and there is no Spring Environment
     */
    @Override
    public String apply(String remainder) {
        if (environment != null && !isRefreshEnabled()) {
            return environment.getProperty(remainder);
        }

        String result;
        try {
            result = SpringConfigProvider.getProperty(loadConfigData(), remainder);
            if (result != null && SpringConfigRemaindersCache.get().containsKey(remainder)
                    && !result.equals(SpringConfigRemaindersCache.get().get(remainder))) {
                // the reload task no longer sees this change, as the cache is updated below
                changed.set(true);
            }
        } catch (RuntimeCamelException e) {
            if (environment == null) {
                throw new RuntimeCamelException(e.getMessage() + " for property " + remainder);
            }
            result = SpringConfigRemaindersCache.get().get(remainder);
            LOG.debug("Using the {} value of property {}", result != null ? "last known" : "startup", remainder);
        }
        // keep the value of the server as is (null if it has none), as the reload task compares it with the server
        SpringConfigRemaindersCache.put(remainder, result);

        if (environment != null) {
            // the environment also resolves the ${ } placeholders in the values
            return result != null ? environment.resolvePlaceholders(result) : environment.getProperty(remainder);
        }
        return result;
    }

    /**
     * Whether a placeholder was resolved to another value than before, since the last call of this method.
     */
    boolean pollChanged() {
        return changed.getAndSet(false);
    }

    /**
     * Retrieves the configuration from the Config Server. A failure is logged as a warning once, until the server
     * answers again, as this is called for each placeholder and each refresh.
     *
     * @throws RuntimeCamelException if the configuration cannot be retrieved
     */
    ConfigData loadConfigData() {
        try {
            ConfigData answer = new SpringConfigProvider().getConfigData(camelContext, environment);
            if (failing) {
                failing = false;
                LOG.info("Retrieved the config data from Spring Config again");
            }
            return answer;
        } catch (RuntimeCamelException e) {
            if (failing) {
                LOG.debug(e.getMessage());
            } else {
                failing = true;
                LOG.warn("{}. Changed properties are not seen until this works again.", e.getMessage());
            }
            throw e;
        }
    }

    private boolean isRefreshEnabled() {
        // there is no CamelContext during the early resolution of properties on Spring Boot
        return camelContext != null && camelContext.getVaultConfiguration().springConfig().isRefreshEnabled();
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    public CamelContext getCamelContext() {
        return this.camelContext;
    }

    @Override
    public String getName() {
        return "spring-config";
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }
}
