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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.boot.context.config.ConfigData;
import org.springframework.boot.context.properties.source.ConfigurationProperty;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.util.PropertyPlaceholderHelper;
import org.springframework.util.SystemPropertyUtils;

/**
 * The properties that were read from the Config Server with one request.
 */
final class SpringConfigProperties {

    private static final PropertyPlaceholderHelper PLACEHOLDER_HELPER = new PropertyPlaceholderHelper(
            SystemPropertyUtils.PLACEHOLDER_PREFIX, SystemPropertyUtils.PLACEHOLDER_SUFFIX,
            SystemPropertyUtils.VALUE_SEPARATOR, SystemPropertyUtils.ESCAPE_CHARACTER, true);

    // the highest precedence first
    private final List<PropertySource<?>> propertySources;
    private final Iterable<ConfigurationPropertySource> relaxedSources;

    SpringConfigProperties(ConfigData configData) {
        // the property sources of the config data are in ascending order of precedence
        propertySources = new ArrayList<>(configData.getPropertySources());
        Collections.reverse(propertySources);
        relaxedSources = ConfigurationPropertySources.from(propertySources);
    }

    /**
     * The value of the property as it is on the Config Server, or null if the server does not have the property. The
     * name is relaxed as in the environment of Spring Boot, so my-app.max-size also finds myApp.maxSize.
     */
    String getProperty(String key) {
        if (ConfigurationPropertyName.isValid(key)) {
            ConfigurationPropertyName name = ConfigurationPropertyName.of(key);
            for (ConfigurationPropertySource source : relaxedSources) {
                ConfigurationProperty property = source.getConfigurationProperty(name);
                if (property != null) {
                    return property.getValue().toString();
                }
            }
        }
        for (PropertySource<?> source : propertySources) {
            Object value = source.getProperty(key);
            if (value != null) {
                return value.toString();
            }
        }
        return null;
    }

    /**
     * Resolves the ${ } placeholders in a value of the Config Server, from the server first as the environment has the
     * values from startup.
     */
    String resolvePlaceholders(String value, Environment environment) {
        return PLACEHOLDER_HELPER.replacePlaceholders(value, name -> {
            String answer = getProperty(name);
            return answer != null ? answer : environment.getProperty(name);
        });
    }
}
