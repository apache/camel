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
package org.apache.camel.component.velocity;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Map;
import java.util.Properties;

import org.apache.camel.Category;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.component.ResourceEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.velocity.VelocityContext;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.context.Context;
import org.apache.velocity.runtime.RuntimeConstants;

/**
 * Render a Velocity template with the data of the message and use the text it writes as the new message body.
 */
@UriEndpoint(firstVersion = "1.2.0", scheme = "velocity", title = "Velocity", syntax = "velocity:resourceUri",
             remote = false, producerOnly = true, category = { Category.TRANSFORMATION },
             headersClass = VelocityConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The template gets the body as body, as it is: text, or a Map, a List or a"
                                                + " POJO to read from; convert bytes or a stream to a String first. The"
                                                + " template is the resource, or the CamelVelocityTemplate or"
                                                + " CamelVelocityResourceUri header with allowTemplateFromHeader=true, and"
                                                + " never the body"),
           producerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String",
                                   description = "The text the template writes, also when it is JSON or XML: unmarshal it to"
                                                 + " read its fields. The headers are kept"))
public class VelocityEndpoint extends ResourceEndpoint {

    /**
     * The name of the logger of the Velocity runtime.
     */
    static final String VELOCITY_LOG_NAME = "org.apache.camel.component.velocity.Velocity";

    private VelocityEngine velocityEngine;

    @UriParam(description = "Whether the producer reads the CamelVelocityResourceUri, CamelVelocityTemplate,"
                            + " CamelVelocityContext and CamelVelocitySupplementalContext headers. If false, the producer"
                            + " ignores all four headers. Enable it only when the route sets these headers, not a message"
                            + " sender.")
    private boolean allowTemplateFromHeader;
    @UriParam(defaultValue = "true",
              description = "Whether the file resource loader of the VelocityEngine caches the templates that a template"
                            + " includes with #parse or #include. It does not apply to the template of resourceUri, which the"
                            + " producer reads itself and contentCache caches. Not used when the velocityEngine option of the"
                            + " component is set, and the propertiesFile can override it.")
    private boolean loaderCache = true;
    @UriParam(description = "The name of the character encoding (charset) that the producer uses to read the template of"
                            + " resourceUri, for example UTF-8. If not set, the default charset of the JVM is used. Not used for"
                            + " the template of the CamelVelocityTemplate header, which is already text, nor for the templates"
                            + " that #parse or #include loads.")
    private String encoding;
    @UriParam(description = "The URI of a Java properties file with the configuration of the VelocityEngine that the endpoint"
                            + " creates, for example file:velocity.properties, or a path on the classpath when the URI has no"
                            + " scheme. Its properties replace the defaults that Camel sets, such as the resource loaders and"
                            + " loaderCache. Not used when the velocityEngine option of the component is set.")
    private String propertiesFile;

    public VelocityEndpoint() {
    }

    public VelocityEndpoint(String uri, VelocityComponent component, String resourceUri) {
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
        return "velocity:" + getResourceUri();
    }

    VelocityEngine getVelocityEngine() throws Exception {
        getInternalLock().lock();
        try {
            if (velocityEngine == null) {
                velocityEngine = new VelocityEngine();

                // set the class resolver as a property so we can access it from CamelVelocityClasspathResourceLoader
                velocityEngine.addProperty("CamelClassResolver", getCamelContext().getClassResolver());

                // set default properties
                Properties properties = new Properties();
                properties.setProperty(RuntimeConstants.FILE_RESOURCE_LOADER_CACHE, isLoaderCache() ? "true" : "false");
                properties.setProperty(RuntimeConstants.RESOURCE_LOADERS, "file, class");
                properties.setProperty("resource.loader.class.description", "Camel Velocity Classpath Resource Loader");
                properties.setProperty("resource.loader.class.class", CamelVelocityClasspathResourceLoader.class.getName());
                properties.setProperty(RuntimeConstants.RUNTIME_LOG_NAME, VELOCITY_LOG_NAME);

                // load the velocity properties from property file which may overrides the default ones
                if (ObjectHelper.isNotEmpty(getPropertiesFile())) {
                    InputStream reader
                            = ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), getPropertiesFile());
                    try {
                        properties.load(reader);
                        log.info("Loaded the velocity configuration file {}", getPropertiesFile());
                    } finally {
                        IOHelper.close(reader, getPropertiesFile(), log);
                    }
                }

                log.debug("Initializing VelocityEngine with properties {}", properties);
                // help the velocityEngine to load the CamelVelocityClasspathResourceLoader
                ClassLoader old = Thread.currentThread().getContextClassLoader();
                try {
                    ClassLoader delegate = new CamelVelocityDelegateClassLoader(old);
                    Thread.currentThread().setContextClassLoader(delegate);
                    velocityEngine.init(properties);
                } finally {
                    Thread.currentThread().setContextClassLoader(old);
                }
            }
            return velocityEngine;
        } finally {
            getInternalLock().unlock();
        }
    }

    public void setVelocityEngine(VelocityEngine velocityEngine) {
        this.velocityEngine = velocityEngine;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the producer reads the CamelVelocityResourceUri, CamelVelocityTemplate, CamelVelocityContext and
     * CamelVelocitySupplementalContext headers. If false, the producer ignores all four headers. Enable it only when
     * the route sets these headers, not a message sender.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isLoaderCache() {
        return loaderCache;
    }

    /**
     * Whether the file resource loader of the VelocityEngine caches the templates that a template includes with #parse
     * or #include. It does not apply to the template of resourceUri, which the producer reads itself and contentCache
     * caches. Not used when the velocityEngine option of the component is set, and the propertiesFile can override it.
     */
    public void setLoaderCache(boolean loaderCache) {
        this.loaderCache = loaderCache;
    }

    /**
     * The name of the character encoding (charset) that the producer uses to read the template of resourceUri, for
     * example UTF-8. If not set, the default charset of the JVM is used. Not used for the template of the
     * CamelVelocityTemplate header, which is already text, nor for the templates that #parse or #include loads.
     */
    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public String getEncoding() {
        return encoding;
    }

    /**
     * The URI of a Java properties file with the configuration of the VelocityEngine that the endpoint creates, for
     * example file:velocity.properties, or a path on the classpath when the URI has no scheme. Its properties replace
     * the defaults that Camel sets, such as the resource loaders and loaderCache. Not used when the velocityEngine
     * option of the component is set.
     */
    public void setPropertiesFile(String file) {
        propertiesFile = file;
    }

    public String getPropertiesFile() {
        return propertiesFile;
    }

    public VelocityEndpoint findOrCreateEndpoint(String uri, String newResourceUri) {
        // only replace the resource URI (the path) and keep the scheme and the options of this endpoint, as the
        // resource URI can also be part of an option value, such as propertiesFile=letter.vm.properties
        String scheme = StringHelper.before(uri, ":");
        String query = StringHelper.after(uri, "?");
        String newUri = scheme + ":" + newResourceUri + (query != null ? "?" + query : "");
        log.debug("Getting endpoint with URI: {}", newUri);
        return getCamelContext().getEndpoint(newUri, VelocityEndpoint.class);
    }

    @Override
    protected void onExchange(Exchange exchange) throws Exception {
        String path = getResourceUri();
        ObjectHelper.notNull(path, "resourceUri");

        if (allowTemplateFromHeader) {
            String newResourceUri = exchange.getIn().getHeader(VelocityConstants.VELOCITY_RESOURCE_URI, String.class);
            if (newResourceUri != null) {
                exchange.getIn().removeHeader(VelocityConstants.VELOCITY_RESOURCE_URI);

                log.debug("{} set to {} creating new endpoint to handle exchange", VelocityConstants.VELOCITY_RESOURCE_URI,
                        newResourceUri);
                VelocityEndpoint newEndpoint = findOrCreateEndpoint(getEndpointUri(), newResourceUri);
                newEndpoint.onExchange(exchange);
                return;
            }
        }

        Reader reader;
        String content = null;
        if (allowTemplateFromHeader) {
            content = exchange.getIn().getHeader(VelocityConstants.VELOCITY_TEMPLATE, String.class);
        }
        if (content != null) {
            // use content from header
            reader = new StringReader(content);
            if (log.isDebugEnabled()) {
                log.debug("Velocity content read from header {} for endpoint {}", VelocityConstants.VELOCITY_TEMPLATE,
                        getEndpointUri());
            }
            // remove the header to avoid it being propagated in the routing
            exchange.getIn().removeHeader(VelocityConstants.VELOCITY_TEMPLATE);
        } else {
            if (log.isDebugEnabled()) {
                log.debug("Velocity content read from resource {} with resourceUri: {} for endpoint {}", getResourceUri(), path,
                        getEndpointUri());
            }
            reader = getEncoding() != null
                    ? new InputStreamReader(getResourceAsInputStream(), getEncoding())
                    : new InputStreamReader(getResourceAsInputStream());
        }

        // getResourceAsInputStream also considers the content cache
        StringWriter buffer = new StringWriter();
        String logTag = getClass().getName();
        Context velocityContext = null;
        if (allowTemplateFromHeader) {
            velocityContext = exchange.getIn().getHeader(VelocityConstants.VELOCITY_CONTEXT, Context.class);
        }
        if (velocityContext == null) {
            Map<String, Object> variableMap = ExchangeHelper.createVariableMap(exchange, isAllowContextMapAll());
            if (allowTemplateFromHeader) {
                @SuppressWarnings("unchecked")
                Map<String, Object> supplementalMap
                        = exchange.getIn().getHeader(VelocityConstants.VELOCITY_SUPPLEMENTAL_CONTEXT, Map.class);
                if (supplementalMap != null) {
                    variableMap.putAll(supplementalMap);
                }
            }
            velocityContext = new VelocityContext(variableMap);
        }

        // let velocity parse and generate the result in buffer
        VelocityEngine engine = getVelocityEngine();
        log.debug("Velocity is evaluating using velocity context: {}", velocityContext);
        engine.evaluate(velocityContext, buffer, logTag, reader);

        // now lets output the results to the exchange
        ExchangeHelper.setInOutBodyPatternAware(exchange, buffer.toString());
    }
}
