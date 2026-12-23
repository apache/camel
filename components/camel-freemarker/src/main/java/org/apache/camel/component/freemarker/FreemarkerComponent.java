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
package org.apache.camel.component.freemarker;

import java.net.URL;
import java.util.Map;

import freemarker.cache.NullCacheStorage;
import freemarker.cache.SoftCacheStorage;
import freemarker.cache.URLTemplateLoader;
import freemarker.template.Configuration;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.ObjectHelper;

/**
 * Freemarker component.
 */
@Component("freemarker")
public class FreemarkerComponent extends DefaultComponent {

    @Metadata(defaultValue = "true",
              description = "Whether the endpoints of the component cache their template, unless the contentCache option of"
                            + " the endpoint says otherwise. The producer reads a resourceUri with a scheme, such as classpath:"
                            + " or file:, once and keeps its content. A resourceUri without a scheme is loaded by FreeMarker,"
                            + " whose template cache checks whether the template changed once templateUpdateDelay has passed. If"
                            + " false, FreeMarker caches no templates and the producer reads the template on each exchange.")
    private boolean contentCache = true;
    @Metadata(label = "security", security = "insecure:dev", insecureValue = "true",
              description = "Whether the producer reads the CamelFreemarkerResourceUri, CamelFreemarkerTemplate and"
                            + " CamelFreemarkerDataModel headers. If false, the producer ignores all three headers. A template"
                            + " from a header uses the SAFER class resolver of FreeMarker for the ?new built-in, unless the"
                            + " Configuration has a class resolver other than the default, and can do all else that FreeMarker"
                            + " allows, such as calling the methods of the objects in the data model and including other"
                            + " templates. The CamelFreemarkerResourceUri header can name any resource, such as a file or an"
                            + " http URL, and selects only the template: the options of the endpoint stay as they are. Enable"
                            + " it only when the route sets these headers, not a message sender.")
    private boolean allowTemplateFromHeader;
    @Metadata(description = "Whether the data model that the producer builds from the exchange also has the exchange, in,"
                            + " request, out, response, exchangeProperty, exchangeProperties and camelContext entries. If false,"
                            + " it has only the body, header, headers, variable, variables and exception entries. Enabling it"
                            + " gives the template the whole Exchange and CamelContext API. The default for the endpoints of the"
                            + " component.")
    private boolean allowContextMapAll;
    @Metadata(description = "Whether FreeMarker looks for a localized variant of a template first: for foo.ftl and the locale"
                            + " en_US, the default locale of the JVM, it tries foo_en_US.ftl, foo_en.ftl and then foo.ftl. Only"
                            + " for the templates that FreeMarker loads, which are a resourceUri without a scheme and the"
                            + " templates of #include and #import. Not used when the configuration option is set.")
    private boolean localizedLookup;
    @Metadata(label = "advanced",
              description = "The freemarker.template.Configuration for the endpoints of the component, each of which uses a"
                            + " copy (clone) of it. If not set, the component creates one with incompatible improvements 2.3.34"
                            + " and a template loader that loads the templates through Camel, from the classpath unless the"
                            + " name has a scheme such as file:, and applies localizedLookup.")
    private Configuration configuration;
    private Configuration noCacheConfiguration;

    public FreemarkerComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        // should we use regular configuration or no cache (content cache is default true)
        Configuration config;
        String encoding = getAndRemoveParameter(parameters, "encoding", String.class);
        boolean cache = getAndRemoveParameter(parameters, "contentCache", Boolean.class, contentCache);
        Integer templateUpdateDelay = getAndRemoveParameter(parameters, "templateUpdateDelay", Integer.class);
        if (cache) {
            config = getConfiguration();
            // 0 is valid: FreeMarker then checks the template for changes on every use
            if (templateUpdateDelay != null && templateUpdateDelay >= 0) {
                config.setTemplateUpdateDelayMilliseconds(1000L * templateUpdateDelay);
            }
        } else {
            config = getNoCacheConfiguration();
        }

        FreemarkerEndpoint endpoint = new FreemarkerEndpoint(uri, this, remaining);
        if (ObjectHelper.isNotEmpty(encoding)) {
            endpoint.setEncoding(encoding);
        }
        endpoint.setAllowTemplateFromHeader(allowTemplateFromHeader);
        endpoint.setAllowContextMapAll(allowContextMapAll);
        endpoint.setContentCache(cache);
        endpoint.setConfiguration(config);
        endpoint.setTemplateUpdateDelay(templateUpdateDelay);

        setProperties(endpoint, parameters);

        // if its a http resource then append any remaining parameters and update the resource uri
        if (ResourceHelper.isHttpUri(remaining)) {
            remaining = ResourceHelper.appendParameters(remaining, parameters);
            endpoint.setResourceUri(remaining);
        }

        return endpoint;
    }

    public Configuration getConfiguration() {
        lock.lock();
        try {
            if (configuration == null) {
                configuration = new Configuration(Configuration.VERSION_2_3_34);
                configuration.setLocalizedLookup(isLocalizedLookup());
                configuration.setTemplateLoader(new URLTemplateLoader() {

                    @Override
                    protected URL getURL(String name) {
                        try {
                            return ResourceHelper.resolveMandatoryResourceAsUrl(getCamelContext(), name);
                        } catch (Exception e) {
                            // freemarker prefers to ask for locale first (eg xxx_en_GB, xxX_en), and then fallback without locale
                            // so we should return null to signal the resource could not be found
                            return null;
                        }
                    }
                });
            }
            Configuration answer = (Configuration) configuration.clone();
            if (!answer.isCacheStorageExplicitlySet()) {
                // a clone shares the template cache storage of the original, and clears it, so give each copy its own
                // storage, so an endpoint does not clear or share the cached templates of the other endpoints
                answer.setCacheStorage(new SoftCacheStorage());
            }
            return answer;
        } finally {
            lock.unlock();
        }
    }

    /**
     * The freemarker.template.Configuration for the endpoints of the component, each of which uses a copy (clone) of
     * it. If not set, the component creates one with incompatible improvements 2.3.34 and a template loader that loads
     * the templates through Camel, from the classpath unless the name has a scheme such as file:, and applies
     * localizedLookup.
     */
    public void setConfiguration(Configuration configuration) {
        this.configuration = configuration;
    }

    public boolean isContentCache() {
        return contentCache;
    }

    /**
     * Whether the endpoints of the component cache their template, unless the contentCache option of the endpoint says
     * otherwise. The producer reads a resourceUri with a scheme, such as classpath: or file:, once and keeps its
     * content. A resourceUri without a scheme is loaded by FreeMarker, whose template cache checks whether the template
     * changed once templateUpdateDelay has passed. If false, FreeMarker caches no templates and the producer reads the
     * template on each exchange.
     */
    public void setContentCache(boolean contentCache) {
        this.contentCache = contentCache;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the producer reads the CamelFreemarkerResourceUri, CamelFreemarkerTemplate and CamelFreemarkerDataModel
     * headers. If false, the producer ignores all three headers. A template from a header uses the SAFER class resolver
     * of FreeMarker for the ?new built-in, unless the Configuration has a class resolver other than the default, and
     * can do all else that FreeMarker allows, such as calling the methods of the objects in the data model and
     * including other templates. The CamelFreemarkerResourceUri header can name any resource, such as a file or an http
     * URL, and selects only the template: the options of the endpoint stay as they are. Enable it only when the route
     * sets these headers, not a message sender.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isAllowContextMapAll() {
        return allowContextMapAll;
    }

    /**
     * Whether the data model that the producer builds from the exchange also has the exchange, in, request, out,
     * response, exchangeProperty, exchangeProperties and camelContext entries. If false, it has only the body, header,
     * headers, variable, variables and exception entries. Enabling it gives the template the whole Exchange and
     * CamelContext API. The default for the endpoints of the component.
     */
    public void setAllowContextMapAll(boolean allowContextMapAll) {
        this.allowContextMapAll = allowContextMapAll;
    }

    public boolean isLocalizedLookup() {
        return localizedLookup;
    }

    /**
     * Whether FreeMarker looks for a localized variant of a template first: for foo.ftl and the locale en_US, the
     * default locale of the JVM, it tries foo_en_US.ftl, foo_en.ftl and then foo.ftl. Only for the templates that
     * FreeMarker loads, which are a resourceUri without a scheme and the templates of #include and #import. Not used
     * when the configuration option is set.
     */
    public void setLocalizedLookup(boolean localizedLookup) {
        this.localizedLookup = localizedLookup;
    }

    private Configuration getNoCacheConfiguration() {
        lock.lock();
        try {
            if (noCacheConfiguration == null) {
                // create a clone of the regular configuration
                noCacheConfiguration = (Configuration) getConfiguration().clone();
                // set this one to not use cache
                noCacheConfiguration.setCacheStorage(new NullCacheStorage());
            }
            return noCacheConfiguration;
        } finally {
            lock.unlock();
        }
    }

}
