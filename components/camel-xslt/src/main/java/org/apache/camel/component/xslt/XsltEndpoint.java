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
package org.apache.camel.component.xslt;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import javax.xml.transform.ErrorListener;
import javax.xml.transform.Source;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.URIResolver;
import javax.xml.transform.stream.StreamSource;

import org.xml.sax.EntityResolver;

import org.apache.camel.CamelContext;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Exchange;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.ClassResolver;
import org.apache.camel.spi.Injector;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ProcessorEndpoint;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.builder.ExpressionBuilder;
import org.apache.camel.support.builder.xml.XMLConverterHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Transform XML messages with an XSLT stylesheet.
 */
@ManagedResource(description = "Managed XsltEndpoint")
@UriEndpoint(firstVersion = "1.3.0", scheme = "xslt", title = "XSLT", syntax = "xslt:resourceUri", producerOnly = true,
             remote = false, category = { Category.CORE, Category.TRANSFORMATION }, headersClass = XsltConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                  format = "xml", dependsOn = "source",
                                  byOption = @BodyType.When(option = "failOnNullBody", value = "false",
                                                            carriers = {
                                                                    Carrier.NULL, Carrier.TEXT, Carrier.BYTES,
                                                                    Carrier.STREAM, Carrier.FILE, Carrier.POJO }),
                                  description = "The XML to transform: text, bytes, a stream, a file, a DOM or another"
                                                + " javax.xml.transform.Source. A Map, a List or no body fails"),
           producerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", dependsOn = "resultHandlerFactory",
                                   byOption = {
                                           @BodyType.When(option = "output", value = "bytes", carriers = Carrier.BYTES,
                                                          javaType = "byte[]"),
                                           @BodyType.When(option = "output", value = "DOM", carriers = Carrier.POJO,
                                                          javaType = "org.w3c.dom.Document"),
                                           @BodyType.When(option = "output", value = "file", carriers = Carrier.FILE,
                                                          javaType = "java.io.File") },
                                   description = "The result of the transformation"))
public class XsltEndpoint extends ProcessorEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(XsltEndpoint.class);

    private volatile boolean cacheCleared;
    private volatile XsltBuilder xslt;
    private final Lock reloadLock = new ReentrantLock();
    private Map<String, Object> parameters;

    @UriPath(description = "The stylesheet to transform with. Camel's default URI resolver loads it from the classpath "
                           + "when it has no scheme, and also supports file:, http:, https:, ref: (a resource in the "
                           + "registry) and bean: (the result of a bean method, such as bean:myBean.myMethod). The "
                           + "xsl:include and xsl:import references of the stylesheet are resolved relative to it.")
    @Metadata(required = true)
    private String resourceUri;
    @UriParam(description = "Whether a message can replace the stylesheet of the endpoint with the CamelXsltResourceUri "
                            + "header (the URI of another stylesheet) or the CamelXsltStylesheet header (the stylesheet "
                            + "itself, compiled for each message). Enable it only when these headers are set by the "
                            + "route, not taken from incoming messages.")
    private boolean allowTemplateFromHeader;
    @UriParam(defaultValue = "true",
              description = "Whether to load and compile the stylesheet once, at startup, and reuse it for every "
                            + "message. When false, the stylesheet is loaded and compiled again for each message, which "
                            + "picks up changes during development. A cached stylesheet can be reloaded at runtime with "
                            + "the JMX operation clearCachedStylesheet.")
    private boolean contentCache = true;
    @UriParam(label = "advanced", description = "The fully qualified class name of the javax.xml.transform.TransformerFactory "
                                                + "implementation to compile the stylesheet with. Not used when transformerFactory is set. "
                                                + "The endpoint option takes precedence over the component option.")
    private String transformerFactoryClass;
    @UriParam(label = "advanced",
              description = "A custom javax.xml.transform.TransformerFactory to compile the stylesheet with. When set, "
                            + "transformerFactoryClass is not used.")
    private TransformerFactory transformerFactory;
    @UriParam(label = "advanced",
              description = "A custom org.apache.camel.component.xslt.ResultHandlerFactory that creates, for each "
                            + "message, the javax.xml.transform.Result the transformer writes to and sets the message "
                            + "body from it. Used instead of the output option.")
    private ResultHandlerFactory resultHandlerFactory;
    @UriParam(defaultValue = "true", description = "Whether to fail when the input is null or cannot be converted to a "
                                                   + "javax.xml.transform.Source. When false, an empty XML document is transformed instead.")
    private boolean failOnNullBody = true;
    @UriParam(defaultValue = "string",
              description = "The type of the message body that holds the result: string (java.lang.String), bytes "
                            + "(byte[]), DOM (org.w3c.dom.Document) or file. With file, the transformer writes the result "
                            + "to the file named in the CamelXsltFileName header and the body becomes that java.io.File. "
                            + "The JDK XSLT processor fails when the parent directory of the file does not exist; Saxon "
                            + "creates it.")
    private XsltOutput output = XsltOutput.string;
    @UriParam(defaultValue = "0",
              description = "The number of javax.xml.transform.Transformer instances to keep for reuse, so that a "
                            + "message does not need a new Transformer from the compiled stylesheet "
                            + "(Templates.newTransformer()). 0 creates a new Transformer for each message.")
    private int transformerCacheSize;
    @UriParam(label = "advanced",
              description = "A custom javax.xml.transform.ErrorListener for the warnings and errors of the stylesheet "
                            + "compilation and of the transformation. It replaces the default listener, which logs the "
                            + "compilation errors and, during the transformation, stores the warnings and errors on the "
                            + "exchange as the properties CamelXsltWarning, CamelXsltError and CamelXsltFatalError and "
                            + "fails the exchange on an error.")
    private ErrorListener errorListener;
    @UriParam(label = "advanced",
              description = "A custom javax.xml.transform.URIResolver to load the stylesheet (resourceUri), its "
                            + "xsl:include and xsl:import references, and the documents of the document() function. "
                            + "Camel's default resolver loads them as Camel resources (classpath:, file:, http:, ref: or "
                            + "bean:), relative to the stylesheet.")
    private URIResolver uriResolver;
    @UriParam(description = "Whether to delete the file named in the CamelXsltFileName header when the exchange is "
                            + "done, whether it completed or failed. Use it with output=file when the result file is only "
                            + "needed during routing.")
    private boolean deleteOutputFile;
    @UriParam(label = "advanced",
              description = "A custom org.xml.sax.EntityResolver that resolves the external entities of the input "
                            + "document. It is set on the XMLReader of the input only when the input reaches the "
                            + "transformer as a javax.xml.transform.sax.SAXSource. It is not called for a message body "
                            + "that Camel parses, such as a String or InputStream, as external entities are disabled for "
                            + "it, but a DOCTYPE declaration in such a body is then accepted.")
    private EntityResolver entityResolver;
    @UriParam(label = "advanced",
              description = "A strategy that configures the javax.xml.transform.TransformerFactory, for example its "
                            + "features or attributes, before the stylesheet is compiled with it. The endpoint option "
                            + "takes precedence over the component option.")
    private TransformerFactoryConfigurationStrategy transformerFactoryConfigurationStrategy;
    @UriParam(label = "advanced",
              description = "A consumer (org.apache.camel.component.xslt.XsltMessageLogger) for the text that the "
                            + "xsl:message instructions of the stylesheet output during the transformation. Only the "
                            + "xslt-saxon component passes this text to it; the xslt component does not use it.")
    private XsltMessageLogger xsltMessageLogger;
    @UriParam(description = "Where to read the input from instead of the message body: header:name for a header, "
                            + "exchangeProperty:name (or property:name) for an exchange property, or variable:name for a "
                            + "variable. A name without a prefix is a variable. When empty, the message body is used.")
    private String source;
    @UriParam(label = "advanced", defaultValue = "0",
              description = "The maximum total number of XPath operators in the stylesheet, set as the "
                            + "jdk.xml.xpathTotalOpLimit attribute on the TransformerFactory of the endpoint; a "
                            + "stylesheet that exceeds it fails to compile. 0 or less (default) leaves the JDK default "
                            + "of jdk.xml.xpathTotalOpLimit in effect (10000 unless overridden by the -Djdk.xml.xpathTotalOpLimit "
                            + "system property or jaxp.properties). The endpoint option takes precedence over the component "
                            + "option. A TransformerFactory that does not support this attribute, such as the one of Saxon, "
                            + "ignores it.")
    private int xpathTotalOpLimit;

    public XsltEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @ManagedOperation(description = "Clears the cached XSLT stylesheet, forcing to re-load the stylesheet on next request")
    public void clearCachedStylesheet() {
        this.cacheCleared = true;
    }

    @ManagedAttribute(description = "Whether the XSLT stylesheet is cached")
    public boolean isCacheStylesheet() {
        return contentCache;
    }

    public XsltEndpoint findOrCreateEndpoint(String uri, String newResourceUri) {
        String newUri = uri.replace(resourceUri, newResourceUri);
        LOG.trace("Getting endpoint with URI: {}", newUri);
        return getCamelContext().getEndpoint(newUri, XsltEndpoint.class);
    }

    @Override
    protected void onExchange(Exchange exchange) throws Exception {
        if (allowTemplateFromHeader) {
            String template = exchange.getIn().getHeader(XsltConstants.XSLT_STYLESHEET, String.class);
            String newResourceUri = exchange.getIn().getHeader(XsltConstants.XSLT_RESOURCE_URI, String.class);
            if (newResourceUri != null) {
                exchange.getIn().removeHeader(XsltConstants.XSLT_RESOURCE_URI);
            }
            if (newResourceUri != null && template == null) {
                LOG.trace("{} set to {} creating new endpoint to handle exchange", XsltConstants.XSLT_RESOURCE_URI,
                        newResourceUri);
                XsltEndpoint newEndpoint = findOrCreateEndpoint(getEndpointUri(), newResourceUri);
                newEndpoint.onExchange(exchange);
                return;
            }
            // the stylesheet header wins over the resource URI header
            if (template != null) {
                // need to create a new builder that uses this template as source
                LOG.trace("Using XSLT stylesheet from header: {}", XsltConstants.XSLT_STYLESHEET);
                XsltBuilder builder = createBuilderForCustomStylesheet(template, exchange);
                builder.process(exchange);
                return;
            }
        }
        if (!contentCache || cacheCleared) {
            reloadLock.lock();
            try {
                if (!contentCache || cacheCleared) {
                    loadResource(resourceUri, xslt);
                }
            } finally {
                reloadLock.unlock();
            }
        }
        super.onExchange(exchange);
    }

    protected XsltBuilder createBuilderForCustomStylesheet(String template, Exchange exchange) throws Exception {
        InputStream is = getCamelContext().getTypeConverter().mandatoryConvertTo(InputStream.class, exchange, template);
        XsltBuilder builder = createXsltBuilder();
        builder.setTransformerSource(new StreamSource(is));
        return builder;
    }

    @ManagedAttribute(description = "Whether to allow to use resource template from header or not (default false).")
    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether a message can replace the stylesheet of the endpoint with the CamelXsltResourceUri header (the URI of
     * another stylesheet) or the CamelXsltStylesheet header (the stylesheet itself, compiled for each message). Enable
     * it only when these headers are set by the route, not taken from incoming messages.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isCacheCleared() {
        return cacheCleared;
    }

    public void setCacheCleared(boolean cacheCleared) {
        this.cacheCleared = cacheCleared;
    }

    public XsltBuilder getXslt() {
        return xslt;
    }

    public void setXslt(XsltBuilder xslt) {
        this.xslt = xslt;
    }

    @ManagedAttribute(description = "Path to the template")
    public String getResourceUri() {
        return resourceUri;
    }

    /**
     * The stylesheet to transform with. Camel's default URI resolver loads it from the classpath when it has no scheme,
     * and also supports file:, http:, https:, ref: (a resource in the registry) and bean: (the result of a bean method,
     * such as bean:myBean.myMethod). The xsl:include and xsl:import references of the stylesheet are resolved relative
     * to it.
     */
    public void setResourceUri(String resourceUri) {
        this.resourceUri = resourceUri;
    }

    public String getTransformerFactoryClass() {
        return transformerFactoryClass;
    }

    /**
     * The fully qualified class name of the javax.xml.transform.TransformerFactory implementation to compile the
     * stylesheet with. Not used when transformerFactory is set. The endpoint option takes precedence over the component
     * option.
     */
    public void setTransformerFactoryClass(String transformerFactoryClass) {
        this.transformerFactoryClass = transformerFactoryClass;
    }

    public TransformerFactory getTransformerFactory() {
        return transformerFactory;
    }

    /**
     * A custom javax.xml.transform.TransformerFactory to compile the stylesheet with. When set, transformerFactoryClass
     * is not used.
     */
    public void setTransformerFactory(TransformerFactory transformerFactory) {
        this.transformerFactory = transformerFactory;
    }

    public ResultHandlerFactory getResultHandlerFactory() {
        return resultHandlerFactory;
    }

    /**
     * A custom org.apache.camel.component.xslt.ResultHandlerFactory that creates, for each message, the
     * javax.xml.transform.Result the transformer writes to and sets the message body from it. Used instead of the
     * output option.
     */
    public void setResultHandlerFactory(ResultHandlerFactory resultHandlerFactory) {
        this.resultHandlerFactory = resultHandlerFactory;
    }

    @ManagedAttribute(description = "Whether or not to throw an exception if the input body is null")
    public boolean isFailOnNullBody() {
        return failOnNullBody;
    }

    /**
     * Whether to fail when the input is null or cannot be converted to a javax.xml.transform.Source. When false, an
     * empty XML document is transformed instead.
     */
    public void setFailOnNullBody(boolean failOnNullBody) {
        this.failOnNullBody = failOnNullBody;
    }

    @ManagedAttribute(description = "What kind of option to use.")
    public XsltOutput getOutput() {
        return output;
    }

    /**
     * The type of the message body that holds the result: string (java.lang.String), bytes (byte[]), DOM
     * (org.w3c.dom.Document) or file. With file, the transformer writes the result to the file named in the
     * CamelXsltFileName header and the body becomes that java.io.File. The JDK XSLT processor fails when the parent
     * directory of the file does not exist; Saxon creates it.
     */
    public void setOutput(XsltOutput output) {
        this.output = output;
    }

    public int getTransformerCacheSize() {
        return transformerCacheSize;
    }

    /**
     * The number of javax.xml.transform.Transformer instances to keep for reuse, so that a message does not need a new
     * Transformer from the compiled stylesheet (Templates.newTransformer()). 0 creates a new Transformer for each
     * message.
     */
    public void setTransformerCacheSize(int transformerCacheSize) {
        this.transformerCacheSize = transformerCacheSize;
    }

    public ErrorListener getErrorListener() {
        return errorListener;
    }

    /**
     * A custom javax.xml.transform.ErrorListener for the warnings and errors of the stylesheet compilation and of the
     * transformation. It replaces the default listener, which logs the compilation errors and, during the
     * transformation, stores the warnings and errors on the exchange as the properties CamelXsltWarning, CamelXsltError
     * and CamelXsltFatalError and fails the exchange on an error.
     */
    public void setErrorListener(ErrorListener errorListener) {
        this.errorListener = errorListener;
    }

    @ManagedAttribute(description = "Cache for the resource content (the stylesheet file) when it is loaded on startup.")
    public boolean isContentCache() {
        return contentCache;
    }

    /**
     * Whether to load and compile the stylesheet once, at startup, and reuse it for every message. When false, the
     * stylesheet is loaded and compiled again for each message, which picks up changes during development. A cached
     * stylesheet can be reloaded at runtime with the JMX operation clearCachedStylesheet.
     */
    public void setContentCache(boolean contentCache) {
        this.contentCache = contentCache;
    }

    public URIResolver getUriResolver() {
        return uriResolver;
    }

    /**
     * A custom javax.xml.transform.URIResolver to load the stylesheet (resourceUri), its xsl:include and xsl:import
     * references, and the documents of the document() function. Camel's default resolver loads them as Camel resources
     * (classpath:, file:, http:, ref: or bean:), relative to the stylesheet.
     */
    public void setUriResolver(URIResolver uriResolver) {
        this.uriResolver = uriResolver;
    }

    public boolean isDeleteOutputFile() {
        return deleteOutputFile;
    }

    /**
     * Whether to delete the file named in the CamelXsltFileName header when the exchange is done, whether it completed
     * or failed. Use it with output=file when the result file is only needed during routing.
     */
    public void setDeleteOutputFile(boolean deleteOutputFile) {
        this.deleteOutputFile = deleteOutputFile;
    }

    public EntityResolver getEntityResolver() {
        return entityResolver;
    }

    /**
     * A custom org.xml.sax.EntityResolver that resolves the external entities of the input document. It is set on the
     * XMLReader of the input only when the input reaches the transformer as a javax.xml.transform.sax.SAXSource. It is
     * not called for a message body that Camel parses, such as a String or InputStream, as external entities are
     * disabled for it, but a DOCTYPE declaration in such a body is then accepted.
     */
    public void setEntityResolver(EntityResolver entityResolver) {
        this.entityResolver = entityResolver;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    /**
     * Additional parameters to configure on the javax.xml.transform.Transformer.
     */
    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    public TransformerFactoryConfigurationStrategy getTransformerFactoryConfigurationStrategy() {
        return transformerFactoryConfigurationStrategy;
    }

    /**
     * A strategy that configures the javax.xml.transform.TransformerFactory, for example its features or attributes,
     * before the stylesheet is compiled with it. The endpoint option takes precedence over the component option.
     */
    public void setTransformerFactoryConfigurationStrategy(
            TransformerFactoryConfigurationStrategy transformerFactoryConfigurationStrategy) {
        this.transformerFactoryConfigurationStrategy = transformerFactoryConfigurationStrategy;
    }

    public XsltMessageLogger getXsltMessageLogger() {
        return xsltMessageLogger;
    }

    /**
     * A consumer (org.apache.camel.component.xslt.XsltMessageLogger) for the text that the xsl:message instructions of
     * the stylesheet output during the transformation. Only the xslt-saxon component passes this text to it; the xslt
     * component does not use it.
     */
    public void setXsltMessageLogger(XsltMessageLogger xsltMessageLogger) {
        this.xsltMessageLogger = xsltMessageLogger;
    }

    /**
     * Loads the resource.
     *
     * @param  resourceUri          the resource to load
     * @throws TransformerException is thrown if error loading resource
     * @throws IOException          is thrown if error loading resource
     */
    protected void loadResource(String resourceUri, XsltBuilder xslt) throws TransformerException, IOException {
        LOG.trace("{} loading schema resource: {}", this, resourceUri);
        Source source = xslt.getUriResolver().resolve(resourceUri, null);
        if (source == null) {
            throw new IOException("Cannot load schema resource " + resourceUri);
        } else {
            xslt.setTransformerSource(source);
        }
        // now loaded so clear flag
        cacheCleared = false;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        // the processor is the xslt builder
        setXslt(createXsltBuilder());

        // must load resource first which sets a template and do a stylesheet compilation to catch errors early
        // load resource from classpath otherwise load in doStart()
        if (contentCache && ResourceHelper.isClasspathUri(resourceUri)) {
            loadResource(resourceUri, xslt);
        }
        setProcessor(xslt);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (contentCache && !ResourceHelper.isClasspathUri(resourceUri)) {
            loadResource(resourceUri, xslt);
        }
    }

    protected XsltBuilder createXsltBuilder() throws Exception {
        final CamelContext ctx = getCamelContext();
        final ClassResolver resolver = ctx.getClassResolver();
        final Injector injector = ctx.getInjector();

        LOG.debug("{} using schema resource: {}", this, resourceUri);

        final XsltBuilder xslt = injector.newInstance(XsltBuilder.class);

        TransformerFactory factory = transformerFactory;
        if (factory == null) {
            final String trFactoryClass = transformerFactoryClass != null
                    ? transformerFactoryClass
                    : ((XsltComponent) getComponent()).getTransformerFactoryClass();
            if (trFactoryClass != null) {
                // provide the class loader of this component to work in OSGi environments
                Class<TransformerFactory> factoryClass = resolver.resolveMandatoryClass(trFactoryClass,
                        TransformerFactory.class, XsltComponent.class.getClassLoader());
                LOG.debug("Using TransformerFactoryClass {}", factoryClass);
                factory = injector.newInstance(factoryClass);
            }
        }

        // resolve the effective xpathTotalOpLimit: endpoint value takes precedence, then component value
        int effectiveXpathTotalOpLimit = xpathTotalOpLimit > 0
                ? xpathTotalOpLimit
                : ((XsltComponent) getComponent()).getXpathTotalOpLimit();

        final TransformerFactoryConfigurationStrategy tfConfigStrategy = transformerFactoryConfigurationStrategy != null
                ? transformerFactoryConfigurationStrategy
                : ((XsltComponent) getComponent()).getTransformerFactoryConfigurationStrategy();

        // if xpathTotalOpLimit or a configuration strategy is configured but no factory was explicitly set, create the
        // default one here, so we can set the limit per-factory instance instead of using a JVM-global system property,
        // and the strategy configures the factory that is used
        if (factory == null && (effectiveXpathTotalOpLimit > 0 || tfConfigStrategy != null)) {
            factory = new XMLConverterHelper().createTransformerFactory();
        }

        if (factory != null) {
            if (tfConfigStrategy != null) {
                tfConfigStrategy.configure(factory, this);
            }

            if (effectiveXpathTotalOpLimit > 0) {
                try {
                    LOG.debug("Setting jdk.xml.xpathTotalOpLimit={} on TransformerFactory", effectiveXpathTotalOpLimit);
                    factory.setAttribute("jdk.xml.xpathTotalOpLimit", effectiveXpathTotalOpLimit);
                } catch (IllegalArgumentException e) {
                    LOG.debug("TransformerFactory does not support jdk.xml.xpathTotalOpLimit");
                }
            }

            LOG.debug("Using TransformerFactory {}", factory);
            xslt.setTransformerFactory(factory);
        }

        if (errorListener != null) {
            xslt.errorListener(errorListener);
        }
        xslt.setFailOnNullBody(failOnNullBody);
        xslt.transformerCacheSize(transformerCacheSize);
        xslt.setUriResolver(uriResolver);
        xslt.setEntityResolver(entityResolver);
        xslt.setDeleteOutputFile(deleteOutputFile);
        xslt.setSource(ExpressionBuilder.singleInputExpression(getSource()));

        configureOutput(xslt, output.name());

        if (resultHandlerFactory != null) {
            xslt.setResultHandlerFactory(resultHandlerFactory);
        }

        if (xsltMessageLogger != null) {
            xslt.setXsltMessageLogger(xsltMessageLogger);
        }

        // any additional transformer parameters then make a copy to avoid side-effects
        if (parameters != null) {
            Map<String, Object> copy = new HashMap<>(parameters);
            xslt.setParameters(copy);
        }

        return xslt;
    }

    protected void configureOutput(XsltBuilder xslt, String output) throws Exception {
        if (ObjectHelper.isEmpty(output)) {
            return;
        }

        if ("string".equalsIgnoreCase(output)) {
            xslt.outputString();
        } else if ("bytes".equalsIgnoreCase(output)) {
            xslt.outputBytes();
        } else if ("DOM".equalsIgnoreCase(output)) {
            xslt.outputDOM();
        } else if ("file".equalsIgnoreCase(output)) {
            xslt.outputFile();
        } else {
            throw new IllegalArgumentException("Unknown output type: " + output);
        }
    }

    public String getSource() {
        return source;
    }

    /**
     * Where to read the input from instead of the message body: header:name for a header, exchangeProperty:name (or
     * property:name) for an exchange property, or variable:name for a variable. A name without a prefix is a variable.
     * When empty, the message body is used.
     */
    public void setSource(String source) {
        this.source = source;
    }

    public int getXpathTotalOpLimit() {
        return xpathTotalOpLimit;
    }

    /**
     * The maximum total number of XPath operators in the stylesheet, set as the jdk.xml.xpathTotalOpLimit attribute on
     * the TransformerFactory of the endpoint; a stylesheet that exceeds it fails to compile. 0 or less (default) leaves
     * the JDK default of jdk.xml.xpathTotalOpLimit in effect (10000 unless overridden by the
     * -Djdk.xml.xpathTotalOpLimit system property or jaxp.properties). The endpoint option takes precedence over the
     * component option. A TransformerFactory that does not support this attribute, such as the one of Saxon, ignores
     * it.
     */
    public void setXpathTotalOpLimit(int xpathTotalOpLimit) {
        this.xpathTotalOpLimit = xpathTotalOpLimit;
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopService(getXslt());
    }
}
