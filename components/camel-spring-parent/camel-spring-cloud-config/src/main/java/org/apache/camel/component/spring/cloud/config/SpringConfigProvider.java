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

import java.util.Arrays;
import java.util.HashMap;

import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.vault.SpringCloudConfigConfiguration;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.boot.bootstrap.BootstrapRegistry;
import org.springframework.boot.bootstrap.ConfigurableBootstrapContext;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigData;
import org.springframework.boot.context.config.ConfigDataLoaderContext;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.logging.DeferredLogs;
import org.springframework.cloud.config.client.ConfigClientFailFastException;
import org.springframework.cloud.config.client.ConfigClientProperties;
import org.springframework.cloud.config.client.ConfigClientRequestTemplateFactory;
import org.springframework.cloud.config.client.ConfigServerConfigDataLoader;
import org.springframework.cloud.config.client.ConfigServerConfigDataLocationResolver;
import org.springframework.cloud.config.client.ConfigServerConfigDataResource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.util.StringUtils;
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
     * Retrieves configuration data as {@link #getConfigData(CamelContext)}, with the same settings (such as the server,
     * credentials, application, profiles and label) that Spring Boot uses to load the configuration into the
     * environment at startup, unless they are set in the vault configuration of Camel.
     *
     * @param environment the Spring environment of the application, or null if there is none
     */
    ConfigData getConfigData(CamelContext camelContext, Environment environment) {
        String reason;
        try {
            return load(camelContext, environment);
        } catch (ConfigClientFailFastException e) {
            reason = reason(e);
        } catch (RuntimeException e) {
            // such as TLS settings that are not valid
            reason = "cannot create the client due to " + NestedExceptionUtils.getMostSpecificCause(e).getClass().getName();
        }
        // do not keep the exception as cause, as its message can have the URIs, which can have a password
        throw new RuntimeCamelException("Cannot retrieve any config data from Spring Config: " + reason);
    }

    private static ConfigData load(CamelContext camelContext, Environment environment) {
        ConfigServerConfigDataLoader configServerConfigDataLoader = new ConfigServerConfigDataLoader(new DeferredLogs());
        ConfigClientProperties configClientProperties = createConfigClientProperties(camelContext, environment);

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

        return configServerConfigDataLoader.doLoad(configDataLoaderContext, configServerConfigDataResource);
    }

    private static ConfigClientProperties createConfigClientProperties(CamelContext camelContext, Environment environment) {
        ConfigClientProperties answer
                = new ConfigClientProperties(environment != null ? environment : new StandardEnvironment());
        int defaultReadTimeout = answer.getRequestReadTimeout();
        if (environment != null) {
            configureFromSpring(answer, camelContext, environment);
        } else {
            answer.setName(camelContext.getName());
        }
        if (answer.getRequestReadTimeout() == defaultReadTimeout) {
            answer.setRequestReadTimeout(READ_TIMEOUT);
        }

        // the options of Camel win over the ones of Spring
        SpringCloudConfigConfiguration configuration = camelContext.getVaultConfiguration().springConfig();
        SpringCloudConfigConfiguration defaults = new SpringCloudConfigConfiguration();
        String uris = configuration.getUris();
        if (uris != null && !uris.isEmpty() && !uris.equals(defaults.getUris())) {
            String[] uri = Arrays.stream(uris.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
            if (!Arrays.equals(uri, answer.getUri())) {
                // do not send the credentials of Spring to another server than the one they are for
                answer.setUsername(null);
                answer.setPassword(null);
                answer.setToken(null);
                answer.setHeaders(new HashMap<>());
            }
            answer.setUri(uri);
        }
        if (configuration.getPassword() != null || !defaults.getUsername().equals(configuration.getUsername())) {
            answer.setUsername(configuration.getUsername());
        }
        if (configuration.getPassword() != null) {
            answer.setPassword(configuration.getPassword());
        }
        if (configuration.getToken() != null) {
            answer.setToken(configuration.getToken());
        }
        if (configuration.getLabel() != null) {
            answer.setLabel(configuration.getLabel());
        }
        // Spring takes the default profile as not set, and then uses the active profiles
        if (configuration.getProfile() != null
                && (environment == null || !ConfigClientProperties.DEFAULT_PROFILE.equals(configuration.getProfile()))) {
            answer.setProfile(configuration.getProfile());
        }
        return answer;
    }

    /**
     * Uses the settings that Spring Boot used to load the configuration at startup, or else the spring.cloud.config
     * properties, with the same rules for the application and the profiles.
     */
    private static void configureFromSpring(
            ConfigClientProperties target, CamelContext camelContext, Environment environment) {
        String activeProfiles = target.getProfile();
        ConfigClientProperties resolved = camelContext.getRegistry().lookupByNameAndType(
                ConfigServerConfigDataLocationResolver.PROPERTIES_BEAN_NAME, ConfigClientProperties.class);
        if (resolved != null) {
            // a copy, as Spring also uses the bean
            BeanUtils.copyProperties(resolved, target);
        } else {
            Binder.get(environment).bind(ConfigClientProperties.PREFIX, Bindable.ofInstance(target));
        }
        // Spring takes the default values as not set
        if (!StringUtils.hasText(target.getName())
                || ConfigClientProperties.DEFAULT_APPLICATION.equals(target.getName())) {
            target.setName(environment.getProperty("spring.application.name", ConfigClientProperties.DEFAULT_APPLICATION));
        }
        if (!StringUtils.hasText(target.getProfile())
                || ConfigClientProperties.DEFAULT_PROFILE.equals(target.getProfile())) {
            target.setProfile(activeProfiles);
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
            return "invalid URI of the Config Server";
        }
        return cause.getClass().getName();
    }
}
