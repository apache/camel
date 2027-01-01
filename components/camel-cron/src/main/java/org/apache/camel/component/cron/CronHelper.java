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
package org.apache.camel.component.cron;

import java.io.InputStream;
import java.net.URL;
import java.util.Enumeration;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

import org.apache.camel.CamelContext;
import org.apache.camel.component.cron.api.CamelCronService;
import org.apache.camel.spi.FactoryFinder;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.ResolverHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CronHelper {

    private static final Logger LOG = LoggerFactory.getLogger(CronHelper.class);

    private static final String FACTORY_KEY = "cron/cron-service";

    private CronHelper() {
    }

    /**
     * Helper to lookup/create an instance of {@link CamelCronService}.
     * <p>
     * Without a name, the only {@link CamelCronService} of the registry is used, or else the one that a module on the
     * classpath provides. With a name, the bean of the registry with this name is used, or else the cron service of a
     * module on the classpath whose id is the name, such as quartz or spring. A name that matches neither fails.
     * <p>
     * Without a name, and with a cron service from more than one module on the classpath, the first one on the
     * classpath is used, and a WARN is logged.
     *
     * @throws IllegalArgumentException if {@code name} is set but matches neither a registry bean nor a classpath cron
     *                                  service id
     */
    public static CamelCronService resolveCamelCronService(CamelContext context, String name) {
        // Lookup the registry first
        CamelCronService service = ObjectHelper.isEmpty(name)
                ? CamelContextHelper.findSingleByType(context, CamelCronService.class)
                : CamelContextHelper.lookup(context, name, CamelCronService.class);

        if (service != null) {
            // If the service is bound to the registry we assume it is already
            // configured so let's return it as it is.
            return service;
        }

        if (ObjectHelper.isEmpty(name)) {
            // Fallback to factory finder
            service = ResolverHelper.resolveBootstrapService(context, FACTORY_KEY, CamelCronService.class).orElse(null);
            if (service != null) {
                warnIfSeveralCronServices(context, service);
            }
            return service;
        }

        // the cron service of a module on the classpath, by its id, such as cron/cron-service-quartz
        service = ResolverHelper.resolveBootstrapService(context, FACTORY_KEY + "-" + name, CamelCronService.class)
                .orElse(null);
        if (service != null) {
            return service;
        }
        // a module that has no cron service file of its id: its cron service when the id matches
        service = ResolverHelper.resolveBootstrapService(context, FACTORY_KEY, CamelCronService.class).orElse(null);
        if (service != null && name.equals(service.getId())) {
            return service;
        }
        throw new IllegalArgumentException(
                "Cannot find the CamelCronService " + name + " of the cronService option: no CamelCronService bean has"
                                           + " this name, and no module on the classpath provides a cron service with"
                                           + " this id (such as quartz for camel-quartz, or spring for camel-spring)"
                                           + (service != null
                                                   ? "; the cron service on the classpath has the id "
                                                     + service.getId()
                                                   : ""));
    }

    /**
     * Which cron service is used depends on the order of the classpath when more than one module has one, and they do
     * not read all schedules the same way.
     */
    private static void warnIfSeveralCronServices(CamelContext context, CamelCronService used) {
        Set<String> ids = new TreeSet<>();
        try {
            ids.add(used.getId());
            Enumeration<URL> urls = context.getClassResolver().loadAllResourcesAsURL(FactoryFinder.DEFAULT_PATH + FACTORY_KEY);
            while (urls != null && urls.hasMoreElements()) {
                Properties properties = new Properties();
                try (InputStream is = urls.nextElement().openStream()) {
                    properties.load(is);
                }
                Class<CamelCronService> type
                        = context.getClassResolver().resolveClass(properties.getProperty("class"), CamelCronService.class);
                // the same module can be found twice on the classpath
                if (type != null && type != used.getClass()) {
                    ids.add(org.apache.camel.support.ObjectHelper.newInstance(type).getId());
                }
            }
        } catch (Exception e) {
            // only to warn, so do not fail
            LOG.debug("Cannot find all the cron services on the classpath. This exception is ignored.", e);
        }
        if (ids.size() > 1) {
            LOG.warn("There are {} cron services on the classpath: {}. Using {}, as it is the first one on the classpath,"
                     + " and this can be another one when the application is started in another way. Use the cronService"
                     + " option of the cron component to choose, such as camel.component.cron.cron-service={}",
                    ids.size(), ids, used.getId(), used.getId());
        }
    }

}
