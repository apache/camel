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
package org.apache.camel.main.download;

import java.io.InputStream;
import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.StaticService;
import org.apache.camel.spi.Language;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.LifecycleStrategySupport;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.OrderedLocationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DependencyDownloaderPropertiesComponent extends ServiceSupport implements StaticService {

    private static final Logger LOG = LoggerFactory.getLogger(DependencyDownloaderPropertiesComponent.class);

    private final CamelContext camelContext;
    private final KnownDependenciesResolver knownDependenciesResolver;
    private final DependencyDownloader downloader;
    private final boolean silent;
    private Properties properties;

    public DependencyDownloaderPropertiesComponent(CamelContext camelContext,
                                                   KnownDependenciesResolver knownDependenciesResolver,
                                                   boolean silent) {
        this.camelContext = camelContext;
        this.downloader = camelContext.hasService(DependencyDownloader.class);
        this.knownDependenciesResolver = knownDependenciesResolver;
        this.silent = silent;
    }

    @Override
    protected void doBuild() throws Exception {
        // a lifecycle strategy and not an event notifier: the management strategy, which holds the event notifiers, is
        // only created when the CamelContext is built, and KameletMain adds this service before.
        // The scan now runs before MainAutowiredLifecycleStrategy (ordered last), and no longer after all the lifecycle
        // strategies: the beans that it binds (such as the DataSource of spring.datasource.url) are in the registry
        // before Camel Main autowires the components created so far.
        camelContext.addLifecycleStrategy(new LifecycleStrategySupport() {
            @Override
            public void onContextInitializing(CamelContext context) {
                try {
                    // scan properties and detect dependencies to download and services to auto-configure
                    properties = camelContext.getPropertiesComponent().loadProperties();
                    resolveKnownDependencies();
                    autoConfigureServices();
                } catch (Exception e) {
                    // the event notifier used before logged and ignored a failure, so keep doing that
                    LOG.warn("Error resolving dependencies and auto-configuring services from properties."
                             + " This exception will be ignored.",
                            e);
                }
            }
        });
    }

    protected void autoConfigureServices() {
        for (String key : properties.stringPropertyNames()) {
            autoConfigure(key);
        }
    }

    protected void resolveKnownDependencies() {
        for (String key : properties.stringPropertyNames()) {
            // check both key and values (and combined)
            String value = properties.getProperty(key);
            KnownDependenciesResolver.download(downloader, knownDependenciesResolver.mavenGavsForClass(key));
            KnownDependenciesResolver.download(downloader, knownDependenciesResolver.mavenGavsForClass(value));
            String line = key + "=" + value;
            KnownDependenciesResolver.download(downloader, knownDependenciesResolver.mavenGavsForClass(line));
        }
    }

    protected void autoConfigure(String key) {
        var config = new OrderedLocationProperties();
        config.putAll("camel-main", camelContext.getPropertiesComponent().loadProperties());

        // is there any special auto configuration scripts?
        InputStream is = getClass().getResourceAsStream("/auto-configure/" + key + ".java");
        if (is != null) {
            try {
                // ensure java-joor is downloaded
                DependencyDownloader downloader = camelContext.hasService(DependencyDownloader.class);
                // these are extra dependencies used in special use-case so download as hidden
                downloader.downloadHiddenDependency("org.apache.camel", "camel-joor", camelContext.getVersion());
                // execute script via java-joor
                String script = IOHelper.loadText(is);
                Language lan = camelContext.resolveLanguage("java");
                Expression exp = lan.createExpression(script);
                Object out = exp.evaluate(new DefaultExchange(camelContext), Object.class);
                if (ObjectHelper.isNotEmpty(out)) {
                    LOG.info("{}", out);
                }
            } catch (Exception e) {
                throw RuntimeCamelException.wrapRuntimeException(e);
            } finally {
                IOHelper.close(is);
            }
        }
    }

}
