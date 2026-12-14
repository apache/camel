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
package org.apache.camel.component.tika;

import java.net.URI;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.tika.config.loader.TikaLoader;

@Component("tika")
public class TikaComponent extends DefaultComponent {

    private static final String TIKA_LOADER = "tikaLoader";

    // loading the default Tika loader is expensive (it reads the models of the encoding detectors), so the endpoints
    // without tikaLoader or tikaConfigFile share one
    private TikaLoader defaultTikaLoader;

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        TikaConfiguration tikaConfiguration = new TikaConfiguration();

        TikaLoader loader = resolveAndRemoveReferenceParameter(parameters, TIKA_LOADER, TikaLoader.class);
        if (loader != null) {
            tikaConfiguration.setTikaLoader(loader);
        }
        tikaConfiguration.setOperation(new URI(uri).getHost());
        TikaEndpoint endpoint = createEndpoint(uri, tikaConfiguration);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    protected TikaEndpoint createEndpoint(String uri, TikaConfiguration tikaConfiguration) {
        return new TikaEndpoint(uri, this, tikaConfiguration);
    }

    /**
     * The default Tika loader, with all the parsers and detectors found on the classpath, shared by the endpoints of
     * this component that set neither tikaLoader nor tikaConfigFile. It is created on first use.
     */
    synchronized TikaLoader getOrCreateDefaultTikaLoader() {
        if (defaultTikaLoader == null) {
            defaultTikaLoader = TikaLoader.loadDefault(resolveClassLoader());
        }
        return defaultTikaLoader;
    }

    ClassLoader resolveClassLoader() {
        ClassLoader classLoader = getCamelContext().getApplicationContextClassLoader();
        if (classLoader == null) {
            classLoader = Thread.currentThread().getContextClassLoader();
        }
        if (classLoader == null) {
            classLoader = TikaComponent.class.getClassLoader();
        }
        return classLoader;
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        synchronized (this) {
            defaultTikaLoader = null;
        }
    }
}
