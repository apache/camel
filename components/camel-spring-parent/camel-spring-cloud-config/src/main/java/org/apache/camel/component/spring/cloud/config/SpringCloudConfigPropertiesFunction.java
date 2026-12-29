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

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.support.service.ServiceSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.config.client.ConfigClientProperties;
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
 * Config Server is asked first, and the environment is only used for what the server does not have. The configuration
 * is then read once and kept, until {@link SpringCloudConfigReloadTriggerTask} reads it again. When the request to the
 * server fails, the last configuration read from the server is used, or else the environment.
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

    // the last configuration read from the server when refresh is enabled
    private volatile SpringConfigProperties properties;

    // the value on the server (null if it has none) of each property that was resolved, or the one of the environment if
    // the server could not be reached, which the reload task compares with the current one; only that task replaces a
    // value, so that it does not miss a change
    private final Map<String, String> resolved = new HashMap<>();

    /**
     * Resolves the specified property from Spring Cloud Config.
     * <p>
     * The resolution process follows these steps:
     * <ol>
     * <li>If a Spring Environment is available and refresh is not enabled, resolve the property from it</li>
     * <li>Otherwise, retrieve the configuration from Spring Config directly, or use the one that was kept when refresh
     * is enabled</li>
     * <li>Search through all available property sources for the property</li>
     * <li>Remember the value for {@link SpringCloudConfigReloadTriggerTask}</li>
     * <li>If the Config Server does not have the property, or cannot be reached, fall back to the Spring
     * Environment</li>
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

        SpringConfigProperties current;
        try {
            current = isRefreshEnabled() ? keptProperties() : loadProperties();
        } catch (RuntimeCamelException e) {
            throw new RuntimeCamelException(e.getMessage() + " for property " + remainder);
        }
        String result = current != null ? current.getProperty(remainder) : null;
        String known = current != null ? result : environment.getProperty(remainder);
        synchronized (resolved) {
            if (!resolved.containsKey(remainder)) {
                resolved.put(remainder, known);
            }
        }

        if (environment != null) {
            return result != null
                    ? current.resolvePlaceholders(result, environment) : environment.getProperty(remainder);
        }
        return result;
    }

    /**
     * The configuration that was read last, which is read now if there is none yet.
     *
     * @return                       the configuration, or null if the server cannot be reached and there is a Spring
     *                               Environment to use instead
     * @throws RuntimeCamelException if the configuration cannot be retrieved, and there is no Spring Environment
     */
    private SpringConfigProperties keptProperties() {
        SpringConfigProperties answer = properties;
        if (answer == null) {
            synchronized (this) {
                answer = properties;
                // after a failure the reload task tries again, so that not every placeholder waits for the timeout
                if (answer == null && (environment == null || !failing)) {
                    try {
                        answer = loadProperties();
                    } catch (RuntimeCamelException e) {
                        if (environment == null) {
                            throw e;
                        }
                    }
                }
            }
        }
        return answer;
    }

    /**
     * A copy of the resolved properties, with their value on the server.
     */
    Map<String, String> resolvedProperties() {
        synchronized (resolved) {
            return new HashMap<>(resolved);
        }
    }

    /**
     * Sets the value of a resolved property that the next checks compare with.
     */
    void updateResolvedProperty(String name, String value) {
        synchronized (resolved) {
            resolved.put(name, value);
        }
    }

    /**
     * Whether a new value on the server gives the text that is already in use, such as the value from startup that was
     * used while the server could not be reached.
     */
    boolean isInUse(SpringConfigProperties current, String value, String used) {
        if (environment == null) {
            return false;
        }
        try {
            return current.resolvePlaceholders(value, environment).equals(used);
        } catch (IllegalArgumentException e) {
            // a circular placeholder, which the reload reports
            return false;
        }
    }

    /**
     * Retrieves the configuration from the Config Server, and keeps it. A failure is logged as a warning once, until
     * the server answers again.
     *
     * @throws RuntimeCamelException if the configuration cannot be retrieved
     */
    SpringConfigProperties loadProperties() {
        try {
            SpringConfigProperties answer
                    = new SpringConfigProperties(new SpringConfigProvider().getConfigData(camelContext, environment));
            properties = answer;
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
        return camelContext != null && camelContext.getVaultConfiguration().springConfig().isRefreshEnabled()
                && (environment == null
                        || environment.getProperty(ConfigClientProperties.PREFIX + ".enabled", Boolean.class, true));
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
    public boolean isSensitive() {
        // the values can be secrets
        return true;
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }
}
