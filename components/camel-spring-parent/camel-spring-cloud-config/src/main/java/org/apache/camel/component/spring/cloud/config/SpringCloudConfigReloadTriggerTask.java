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

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.annotations.PeriodicTask;
import org.apache.camel.support.SecretRotationRetryPolicy;
import org.apache.camel.support.service.ServiceSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.config.ConfigData;

/**
 * A periodic task that monitors Spring Cloud Config properties for changes and triggers a Camel context reload when
 * property values have changed.
 * <p>
 * It compares the current property values in Spring Cloud Config with cached values stored in
 * {@link SpringConfigRemaindersCache}. When a property value has changed, it triggers the reload of the Camel context
 * using the {@link ContextReloadStrategy} service. A reload that fails is tried again at the next checks, up to
 * {@link SecretRotationRetryPolicy#DEFAULT_MAX_RELOAD_ATTEMPTS} times.
 * </p>
 *
 * @see ContextReloadStrategy
 * @see SpringConfigRemaindersCache
 * @see SpringConfigProvider
 */
@PeriodicTask("spring-config-refresh")
public class SpringCloudConfigReloadTriggerTask extends ServiceSupport implements CamelContextAware, Runnable {

    private static final Logger LOG = LoggerFactory.getLogger(SpringCloudConfigReloadTriggerTask.class);

    private CamelContext camelContext;
    // the cache cannot tell whether a change is pending, as a reload that fails can have updated it
    private boolean reloadPending;
    private int failedReloads;

    @Override
    public synchronized void run() {
        // iterate a copy as the properties function can add entries concurrently
        Map<String, String> remainders = SpringConfigRemaindersCache.snapshot();
        if (remainders.isEmpty()) {
            return;
        }

        // the properties function has the Spring environment (if any), so both ask the server for the same configuration
        if (!(camelContext.getPropertiesComponent()
                .getPropertiesFunction("spring-config") instanceof SpringCloudConfigPropertiesFunction function)) {
            return;
        }
        ConfigData configData;
        try {
            configData = function.loadConfigData();
        } catch (RuntimeCamelException e) {
            // already logged, so check again next time
            return;
        }

        if (function.pollChanged()) {
            reloadPending = true;
            failedReloads = 0;
        }
        for (Map.Entry<String, String> entry : remainders.entrySet()) {
            String value = SpringConfigProvider.getProperty(configData, entry.getKey());
            if (value != null && !value.equals(entry.getValue())) {
                // the reload does not resolve every placeholder again, so remember the new value to not reload each time
                SpringConfigRemaindersCache.put(entry.getKey(), value);
                reloadPending = true;
                failedReloads = 0;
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
        if (reload.tryReload(this)) {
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
