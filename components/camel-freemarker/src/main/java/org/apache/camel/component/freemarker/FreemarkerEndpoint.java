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

import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;

import freemarker.core.Environment;
import freemarker.core.TemplateClassResolver;
import freemarker.template.Configuration;
import freemarker.template.Template;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.component.ResourceEndpoint;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.ObjectHelper;

/**
 * Transform messages using FreeMarker templates.
 */
@UriEndpoint(firstVersion = "2.10.0", scheme = "freemarker", title = "Freemarker", syntax = "freemarker:resourceUri",
             remote = false, producerOnly = true, category = { Category.TRANSFORMATION },
             headersClass = FreemarkerConstants.class)
public class FreemarkerEndpoint extends ResourceEndpoint {

    @UriParam(defaultValue = "false",
              description = "Whether the producer reads the CamelFreemarkerResourceUri, CamelFreemarkerTemplate and"
                            + " CamelFreemarkerDataModel headers. If false, the producer ignores all three headers. A template"
                            + " from a header uses the SAFER class resolver of FreeMarker for the ?new built-in, unless the"
                            + " Configuration has a class resolver other than the default, and can do all else that FreeMarker"
                            + " allows, such as calling the methods of the objects in the data model and including other"
                            + " templates. The CamelFreemarkerResourceUri header can name any resource, such as a file or an"
                            + " http URL, and selects only the template: the options of the endpoint stay as they are. Enable"
                            + " it only when the route sets these headers, not a message sender.")
    private boolean allowTemplateFromHeader;
    @UriParam
    private String encoding;
    @UriParam
    private int templateUpdateDelay;
    @UriParam
    private Configuration configuration;

    public FreemarkerEndpoint() {
    }

    public FreemarkerEndpoint(String uri, Component component, String resourceUri) {
        super(uri, component, resourceUri);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public ExchangePattern getExchangePattern() {
        return ExchangePattern.InOut;
    }

    @Override
    protected String createEndpointUri() {
        return "freemarker:" + getResourceUri();
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether to allow to use resource template from header or not (default false).
     *
     * Enabling this allows to specify dynamic templates via message header. However this can be seen as a potential
     * security vulnerability if the header is coming from a malicious user, so use this with care.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    /**
     * Sets the encoding to be used for loading the template file.
     */
    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public String getEncoding() {
        return encoding;
    }

    public int getTemplateUpdateDelay() {
        return templateUpdateDelay;
    }

    /**
     * Number of seconds the loaded template resource will remain in the cache.
     */
    public void setTemplateUpdateDelay(int templateUpdateDelay) {
        this.templateUpdateDelay = templateUpdateDelay;
    }

    public Configuration getConfiguration() {
        return configuration;
    }

    /**
     * Sets the Freemarker configuration to use
     */
    public void setConfiguration(Configuration configuration) {
        this.configuration = configuration;
    }

    /**
     * @deprecated no longer used: the endpoint renders the template that the CamelFreemarkerResourceUri header names
     *             itself, with its own options.
     */
    @Deprecated(since = "4.18.7")
    public FreemarkerEndpoint findOrCreateEndpoint(String uri, String newResourceUri) {
        String newUri = uri.replace(getResourceUri(), newResourceUri);
        log.debug("Getting endpoint with URI: {}", newUri);
        return getCamelContext().getEndpoint(newUri, FreemarkerEndpoint.class);
    }

    @Override
    public void clearContentCache() {
        configuration.clearTemplateCache();
    }

    @Override
    protected void onExchange(Exchange exchange) throws Exception {
        String path = getResourceUri();
        ObjectHelper.notNull(configuration, "configuration");
        ObjectHelper.notNull(path, "resourceUri");

        // whether the template comes from a header instead of the resourceUri of the endpoint
        boolean templateFromHeader = false;
        if (allowTemplateFromHeader) {
            String newResourceUri = exchange.getIn().getHeader(FreemarkerConstants.FREEMARKER_RESOURCE_URI, String.class);
            if (newResourceUri != null) {
                exchange.getIn().removeHeader(FreemarkerConstants.FREEMARKER_RESOURCE_URI);
                log.debug("{} set to {} using this template instead of the template of the endpoint",
                        FreemarkerConstants.FREEMARKER_RESOURCE_URI, newResourceUri);
                path = newResourceUri;
                templateFromHeader = true;
            }
        }

        Reader reader = null;
        String content = null;
        if (allowTemplateFromHeader) {
            content = exchange.getIn().getHeader(FreemarkerConstants.FREEMARKER_TEMPLATE, String.class);
        }
        if (content != null) {
            // use content from header
            reader = new StringReader(content);
            templateFromHeader = true;
            // remove the header to avoid it being propagated in the routing
            exchange.getIn().removeHeader(FreemarkerConstants.FREEMARKER_TEMPLATE);
        }
        Object dataModel = null;
        if (allowTemplateFromHeader) {
            dataModel = exchange.getIn().getHeader(FreemarkerConstants.FREEMARKER_DATA_MODEL, Object.class);
        }
        if (dataModel == null) {
            dataModel = ExchangeHelper.createVariableMap(exchange, isAllowContextMapAll());
        }

        // let freemarker parse and generate the result in buffer
        Template template;
        if (reader == null && ResourceHelper.hasScheme(path)) {
            // favour to use Camel to load via resource loader
            if (templateFromHeader) {
                reader = new InputStreamReader(ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), path));
            } else {
                reader = new InputStreamReader(getResourceAsInputStream());
            }
        }

        if (reader != null) {
            log.debug("Freemarker is evaluating template read from {} using context: {}",
                    content != null ? FreemarkerConstants.FREEMARKER_TEMPLATE : path, dataModel);
            template = new Template("temp", reader, configuration);
        } else {
            log.debug("Freemarker is evaluating {} using context: {}", path, dataModel);
            if (getEncoding() != null) {
                template = configuration.getTemplate(path, getEncoding());
            } else {
                template = configuration.getTemplate(path);
            }
        }
        StringWriter buffer = new StringWriter();
        Environment env = template.createProcessingEnvironment(dataModel, buffer);
        if (templateFromHeader
                && env.getNewBuiltinClassResolver() == TemplateClassResolver.UNRESTRICTED_RESOLVER) {
            // a template from a header uses the safer class resolver for the ?new built-in, unless a class
            // resolver is configured; set on the environment to keep the shared template and configuration as is
            env.setNewBuiltinClassResolver(TemplateClassResolver.SAFER_RESOLVER);
        }
        env.process();
        buffer.flush();

        // now lets store the result
        ExchangeHelper.setInOutBodyPatternAware(exchange, buffer.toString());
    }
}
