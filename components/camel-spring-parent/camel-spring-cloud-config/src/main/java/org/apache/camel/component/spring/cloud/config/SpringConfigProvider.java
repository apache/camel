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

import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.vault.SpringCloudConfigConfiguration;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.bootstrap.BootstrapRegistry;
import org.springframework.boot.bootstrap.ConfigurableBootstrapContext;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigData;
import org.springframework.boot.context.config.ConfigDataLoaderContext;
import org.springframework.boot.logging.DeferredLogs;
import org.springframework.cloud.config.client.ConfigClientFailFastException;
import org.springframework.cloud.config.client.ConfigClientProperties;
import org.springframework.cloud.config.client.ConfigClientRequestTemplateFactory;
import org.springframework.cloud.config.client.ConfigServerConfigDataLoader;
import org.springframework.cloud.config.client.ConfigServerConfigDataResource;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

/**
 * Provider class that retrieves configuration data from a Spring Cloud Config Server.
 * <p>
 * This class serves as a bridge between Apache Camel and Spring Cloud Config, allowing Camel contexts to fetch their
 * configuration from a centralized Spring Cloud Config Server. It handles the authentication and connection details
 * necessary to communicate with the config server.
 * <p>
 * The configuration parameters are sourced from {@link SpringCloudConfigConfiguration} which is obtained from the Camel
 * context's vault configuration.
 *
 * @see org.apache.camel.vault.SpringCloudConfigConfiguration
 * @see org.springframework.cloud.config.client.ConfigServerConfigDataLoader
 */
public class SpringConfigProvider {

    // the default of the client is 185 seconds, which is too long to block the startup or the shared timer
    private static final int READ_TIMEOUT = 30000;

    /**
     * Retrieves configuration data from a Spring Cloud Config Server for the given Camel context.
     * <p>
     * This method sets up the necessary Spring Cloud Config components to connect to a config server using the
     * parameters defined in the Camel context's Spring Cloud Config configuration. It handles authentication
     * credentials, connection URIs, and other configuration properties.
     *
     * @param  camelContext          The Camel context for which to retrieve configuration data. This context is used to
     *                               obtain configuration parameters and to identify the application name to be used
     *                               when fetching configuration from the server.
     * @return                       A {@link ConfigData} object containing the configuration properties retrieved from
     *                               the Spring Cloud Config Server.
     * @throws RuntimeCamelException if the configuration cannot be retrieved, with the reason
     *
     * @see                          org.springframework.boot.context.config.ConfigData
     * @see                          org.apache.camel.CamelContext
     */
    public ConfigData getConfigData(CamelContext camelContext) {
        return getConfigData(camelContext, null);
    }

    /**
     * Retrieves configuration data as {@link #getConfigData(CamelContext)}, for the same application, profiles and
     * label that Spring Boot uses to load the configuration into the environment at startup.
     *
     * @param environment the Spring environment of the application, or null if there is none
     */
    ConfigData getConfigData(CamelContext camelContext, Environment environment) {
        SpringCloudConfigConfiguration configuration = camelContext.getVaultConfiguration().springConfig();
        ConfigServerConfigDataLoader configServerConfigDataLoader = new ConfigServerConfigDataLoader(new DeferredLogs());

        // uses the active profiles of the environment
        ConfigClientProperties configClientProperties
                = new ConfigClientProperties(environment != null ? environment : new StandardEnvironment());
        configClientProperties.setRequestReadTimeout(READ_TIMEOUT);
        configClientProperties.setName(camelContext.getName());
        if (environment != null) {
            configClientProperties.setName(environment.getProperty("spring.cloud.config.name",
                    environment.getProperty("spring.application.name", "application")));
            configClientProperties.setProfile(
                    environment.getProperty("spring.cloud.config.profile", configClientProperties.getProfile()));
            configClientProperties.setLabel(environment.getProperty("spring.cloud.config.label"));
        }
        configClientProperties.setUsername(configuration.getUsername());
        configClientProperties.setPassword(configuration.getPassword());
        configClientProperties.setToken(configuration.getToken());

        if (configuration.getLabel() != null) {
            configClientProperties.setLabel(configuration.getLabel());
        }
        if (configuration.getProfile() != null) {
            configClientProperties.setProfile(configuration.getProfile());
        }
        if (configuration.getUris() != null && !configuration.getUris().isEmpty()) {
            configClientProperties.setUri(configuration.getUris().split(","));
        }

        // Spring Cloud Config does not expose a plain Spring API easy to use
        // This code implements a similar behaviour to Spring Boot Config usage
        ConfigurableBootstrapContext configurableBootstrapContext = new DefaultBootstrapContext();
        ConfigClientRequestTemplateFactory requestTemplateFactory = new ConfigClientRequestTemplateFactory(
                LogFactory.getLog(SpringCloudConfigPropertiesFunction.class), configClientProperties);
        // the factory configures the timeouts
        configurableBootstrapContext.register(RestTemplate.class,
                BootstrapRegistry.InstanceSupplier.of(requestTemplateFactory.create()));
        configurableBootstrapContext.register(ConfigClientProperties.class,
                BootstrapRegistry.InstanceSupplier.of(configClientProperties));
        configurableBootstrapContext.register(ConfigClientRequestTemplateFactory.class,
                BootstrapRegistry.InstanceSupplier.of(requestTemplateFactory));

        ConfigDataLoaderContext configDataLoaderContext = () -> configurableBootstrapContext;

        // not optional, as the loader otherwise returns null and only logs the reason to the deferred logs
        ConfigServerConfigDataResource configServerConfigDataResource
                = new ConfigServerConfigDataResource(configClientProperties, false, null);

        try {
            return configServerConfigDataLoader.doLoad(configDataLoaderContext, configServerConfigDataResource);
        } catch (ConfigClientFailFastException e) {
            // do not keep the exception as cause, as its message has the URIs, which can have a password
            throw new RuntimeCamelException("Cannot retrieve any config data from Spring Config: " + reason(e));
        }
    }

    /**
     * The reason of the failure, without the messages that have a URI, as a URI that is not valid can have its password
     * anywhere.
     */
    private static String reason(ConfigClientFailFastException e) {
        Throwable cause = e.getCause();
        if (cause == null) {
            return "the server has no configuration for the application, profile and label";
        }
        if (cause instanceof RestClientResponseException re) {
            return "HTTP status " + re.getStatusCode().value();
        }
        if (cause instanceof ResourceAccessException && cause.getCause() != null) {
            // an I/O error, such as connection refused
            return cause.getCause().toString();
        }
        if (cause instanceof IllegalStateException || cause instanceof IllegalArgumentException) {
            return "invalid URI in camel.vault.spring-config.uris";
        }
        return cause.getClass().getName();
    }

    /**
     * The effective value of the property on the Config Server, or null if the server does not have the property.
     */
    static String getProperty(ConfigData configData, String key) {
        String answer = null;
        // the property sources are in ascending order of precedence, so the last one wins
        for (PropertySource<?> propertySource : configData.getPropertySources()) {
            Object value = propertySource.getProperty(key);
            if (value != null) {
                answer = value.toString();
            }
        }
        return answer;
    }
}
