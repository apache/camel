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

import java.util.Map;
import java.util.Objects;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.annotations.PeriodicTask;
import org.apache.camel.support.SecretRotationRetryPolicy;
import org.apache.camel.support.service.ServiceSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A periodic task that monitors Spring Cloud Config properties for changes and triggers a Camel context reload when
 * property values have changed.
 * <p>
 * It compares the current property values in Spring Cloud Config with the values that
 * {@link SpringCloudConfigPropertiesFunction} resolved before. When a property value has changed, it triggers the
 * reload of the Camel context using the {@link ContextReloadStrategy} service. A reload that fails is tried again at
 * the next checks, up to {@link SecretRotationRetryPolicy#DEFAULT_MAX_RELOAD_ATTEMPTS} times.
 * </p>
 *
 * @see ContextReloadStrategy
 * @see SpringCloudConfigPropertiesFunction
 * @see SpringConfigProvider
 */
@PeriodicTask("spring-config-refresh")
public class SpringCloudConfigReloadTriggerTask extends ServiceSupport implements CamelContextAware, Runnable {

    private static final Logger LOG = LoggerFactory.getLogger(SpringCloudConfigReloadTriggerTask.class);

    private CamelContext camelContext;
    // a change is only seen once, so remember it until the reload succeeds
    private boolean reloadPending;
    private int failedReloads;

    @Override
    public synchronized void run() {
        // the function has the Spring environment (if any) and the properties that were resolved
        if (!(camelContext.getPropertiesComponent()
                .getPropertiesFunction("spring-config") instanceof SpringCloudConfigPropertiesFunction function)) {
            return;
        }
        Map<String, String> resolved = function.resolvedProperties();
        if (resolved.isEmpty()) {
            return;
        }
        SpringConfigProperties properties;
        try {
            properties = function.loadProperties();
        } catch (RuntimeCamelException e) {
            // already logged, so check again next time
            return;
        }

        for (Map.Entry<String, String> entry : resolved.entrySet()) {
            String value = properties.getProperty(entry.getKey());
            if (!Objects.equals(value, entry.getValue())) {
                // also when removed, so that it is seen as a change when it is added again
                function.updateResolvedProperty(entry.getKey(), value);
                if (value != null && !function.isInUse(properties, value, entry.getValue())) {
                    reloadPending = true;
                    failedReloads = 0;
                }
            }
        }

        if (reloadPending) {
            ContextReloadStrategy reload = camelContext.hasService(ContextReloadStrategy.class);
            if (reload != null) {
                reload(reload);
            }
        }
    }

    private void reload(ContextReloadStrategy reload) {
        boolean reloaded;
        try {
            reloaded = reload.tryReload(this);
        } catch (Exception e) {
            // from a custom strategy
            LOG.warn("Error reloading CamelContext due to {}", e.getMessage(), e);
            reloaded = false;
        }
        if (reloaded) {
            reloadPending = false;
            failedReloads = 0;
            return;
        }
        failedReloads = SecretRotationRetryPolicy.increment(failedReloads);
        if (SecretRotationRetryPolicy.isExhausted(failedReloads, SecretRotationRetryPolicy.DEFAULT_MAX_RELOAD_ATTEMPTS)) {
            LOG.error("Reloading the CamelContext after a change in Spring Config failed {} times."
                      + " Not trying again until a property changes.",
                    failedReloads);
            reloadPending = false;
            failedReloads = 0;
        } else {
            LOG.warn("Reloading the CamelContext after a change in Spring Config failed (attempt {} of {})."
                     + " Trying again at the next check.",
                    failedReloads, SecretRotationRetryPolicy.DEFAULT_MAX_RELOAD_ATTEMPTS);
        }
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    public CamelContext getCamelContext() {
        return this.camelContext;
    }
}
