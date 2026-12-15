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
package org.apache.camel.support;

import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.CamelContext;
import org.apache.camel.Component;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.PropertiesReload;
import org.apache.camel.spi.PropertiesSource;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.SecretRotationException;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default {@link ContextReloadStrategy}.
 */
@ManagedResource(description = "Managed DefaultContextReloadStrategy")
public class DefaultContextReloadStrategy extends ServiceSupport implements ContextReloadStrategy {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultContextReloadStrategy.class);

    // one reload at a time: a reload removes all the routes and then creates them again from their definitions, so two
    // reloads that overlap would each create a copy of every route
    private final Lock reloadLock = new ReentrantLock();
    private CamelContext camelContext;
    private volatile int succeeded;
    private volatile int failed;
    private volatile Exception lastError;

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @ManagedOperation(description = "Trigger on-demand reloading")
    public void onReload() {
        onReload("JMX Management");
    }

    /**
     * Reloads the CamelContext. Reloads run one at a time: a reload requested while another one runs (from JMX, the
     * developer console or a secret refresh task, for example) waits for it to complete, and then runs.
     */
    @Override
    public void onReload(Object source) {
        reloadLock.lock();
        try {
            doReload(source);
        } finally {
            reloadLock.unlock();
        }
    }

    @Override
    public boolean tryReload(Object source) {
        reloadLock.lock();
        try {
            int failedBefore = failed;
            try {
                // Call the overridable onReload method while holding the same lock. This preserves subclasses that
                // customize onReload, while preventing another reload from changing this invocation's result.
                onReload(source);
            } catch (Exception e) {
                return false;
            }
            return failed == failedBefore;
        } finally {
            reloadLock.unlock();
        }
    }

    private void doReload(Object source) {
        LOG.info("Reloading CamelContext ({}) triggered by: {}", camelContext.getName(), source);
        try {
            lastError = null;
            EventHelper.notifyContextReloading(getCamelContext(), source);
            reloadProperties(source);
            // the order matters: the components must hold the newly resolved secrets before they are asked
            // to re-authenticate, and both must happen before the routes come back up, so that the new
            // consumers and producers are created against an already re-authenticated resource
            reloadComponentProperties(source);
            notifySecretRotation(source);
            reloadRoutes(source);
            incSucceededCounter();
            EventHelper.notifyContextReloaded(getCamelContext(), source);
        } catch (Exception e) {
            // Secret-rotation callbacks can fail with an exception message that contains credential material. Keep
            // the normal diagnostic sanitized, but retain the full stack trace for operators who enable DEBUG.
            if (e instanceof SecretRotationException) {
                LOG.debug("Secret rotation callback failed; full exception details follow at DEBUG", e);
            }
            Exception reported = e instanceof SecretRotationException
                    ? new SecretRotationException("Secret rotation listener failed") : e;
            lastError = reported;
            incFailedCounter();
            LOG.warn("Error reloading CamelContext ({}) due to: {}", camelContext.getName(), reported.getMessage(), reported);
            EventHelper.notifyContextReloadFailure(getCamelContext(), source, reported);
        }
    }

    protected void reloadRoutes(Object source) throws Exception {
        getCamelContext().getRouteController().reloadAllRoutes();
    }

    protected void reloadProperties(Object source) throws Exception {
        PropertiesComponent pc = getCamelContext().getPropertiesComponent();
        for (PropertiesSource ps : pc.getPropertiesSources()) {
            // reload by restarting
            ServiceHelper.stopAndShutdownService(ps);
            ServiceHelper.startService(ps);
        }
    }

    /**
     * Re-applies the configuration properties whose value is a property placeholder, so that components are
     * re-configured with what those placeholders resolve to now.
     * <p>
     * A component option such as <code>camel.component.kafka.saslJaasConfig</code> has its placeholder resolved once,
     * when the component is configured, and the resolved value is what is stored on the component. Reloading the routes
     * rebuilds the endpoints from that same already-resolved value, so without this step a rotated secret would never
     * reach the component. Only <code>camel.</code> options whose value is a placeholder are handed to the listener, as
     * they are the only ones whose resolved value can change while the raw configuration stays the same.
     */
    protected void reloadComponentProperties(Object source) throws Exception {
        PropertiesReload pr = getCamelContext().hasService(PropertiesReload.class);
        if (pr == null) {
            // component re-configuration is only supported when running with Camel Main
            return;
        }

        PropertiesComponent pc = getCamelContext().getPropertiesComponent();
        Properties prop = pc.loadProperties();
        // filter on camel. rather than on the individual option prefixes: PropertiesReload is a generic SPI and
        // each implementation decides which options it acts on. MainPropertiesReload, for example, re-applies only
        // camel.component., camel.dataformat. and camel.language., and silently ignores everything else
        // stringPropertyNames is a live view of the keys, so snapshot before removing
        Set<String> keys = new LinkedHashSet<>(prop.stringPropertyNames());
        for (String key : keys) {
            Object value = prop.get(key);
            boolean placeholder = key.startsWith("camel.")
                    && value instanceof String str && str.contains(PropertiesComponent.PREFIX_TOKEN);
            if (!placeholder) {
                prop.remove(key);
            }
        }
        if (!prop.isEmpty()) {
            LOG.debug("Re-applying {} property placeholder based options to components", prop.size());
            pr.onReload(source != null ? source.toString() : "ContextReload", prop);
        }
    }

    /**
     * Notifies every {@link SecretRotationAware} component and registry bean that the secrets they captured may have
     * been rotated, so they can re-authenticate before the routes are restarted.
     * <p>
     * An ordinary listener exception is logged and skipped. A listener that throws {@link SecretRotationException}
     * marks the reload as failed after all listeners have been notified, allowing the provider to retry.
     */
    protected void notifySecretRotation(Object source) {
        SecretRotationException criticalFailure = null;
        Set<SecretRotationAware> targets = new LinkedHashSet<>();
        for (String name : getCamelContext().getComponentNames()) {
            Component component = getCamelContext().hasComponent(name);
            if (component instanceof SecretRotationAware sra) {
                targets.add(sra);
            }
        }
        targets.addAll(getCamelContext().getRegistry().findByType(SecretRotationAware.class));

        for (SecretRotationAware target : targets) {
            try {
                target.onSecretRotation(source);
            } catch (SecretRotationException e) {
                // Continue notifying every listener, but do not report a successful context reload if a critical
                // resource (for example a Spring SSL bundle) could not be refreshed safely.
                if (criticalFailure == null) {
                    criticalFailure = e;
                } else {
                    criticalFailure.addSuppressed(e);
                }
            } catch (Exception e) {
                LOG.warn("Error re-authenticating a SecretRotationAware resource ({}) due to exception type {}."
                         + " This exception is ignored.",
                        target.getClass().getName(), e.getClass().getSimpleName());
                LOG.debug("SecretRotationAware callback failed for {}", target.getClass().getName(), e);
            }
        }
        if (criticalFailure != null) {
            throw criticalFailure;
        }
    }

    @ManagedAttribute(description = "Number of reloads succeeded")
    public int getReloadCounter() {
        return succeeded;
    }

    @ManagedAttribute(description = "Number of reloads failed")
    public int getFailedCounter() {
        return failed;
    }

    public void setSucceeded(int succeeded) {
        reloadLock.lock();
        try {
            this.succeeded = succeeded;
        } finally {
            reloadLock.unlock();
        }
    }

    public void setFailed(int failed) {
        reloadLock.lock();
        try {
            this.failed = failed;
        } finally {
            reloadLock.unlock();
        }
    }

    @ManagedOperation(description = "Reset counters")
    public void resetCounters() {
        reloadLock.lock();
        try {
            succeeded = 0;
            failed = 0;
        } finally {
            reloadLock.unlock();
        }
    }

    @Override
    public Exception getLastError() {
        return lastError;
    }

    protected void incSucceededCounter() {
        succeeded++;
    }

    protected void incFailedCounter() {
        failed++;
    }

}
