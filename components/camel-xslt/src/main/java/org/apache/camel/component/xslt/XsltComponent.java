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

import java.util.Map;

import javax.xml.transform.URIResolver;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The <a href="http://camel.apache.org/xslt.html">XSLT Component</a> is for performing XSLT transformations of messages
 */
@Component("xslt")
public class XsltComponent extends DefaultComponent {

    private static final Logger LOG = LoggerFactory.getLogger(XsltComponent.class);

    @Metadata(label = "advanced",
              description = "A custom javax.xml.transform.URIResolver for the endpoints of this component that do not "
                            + "set their own: it loads the stylesheet, its xsl:include and xsl:import references, and the "
                            + "documents of the document() function. When set, uriResolverFactory is not used.")
    private URIResolver uriResolver;
    @Metadata(label = "advanced",
              description = "A custom factory (org.apache.camel.component.xslt.XsltUriResolverFactory) that creates the "
                            + "javax.xml.transform.URIResolver of each endpoint from the resource URI of the endpoint, "
                            + "for example to resolve references relative to the stylesheet. Not used when uriResolver is "
                            + "set.")
    private XsltUriResolverFactory uriResolverFactory;
    @Metadata(description = "Whether a message can replace the stylesheet of the endpoint with the CamelXsltResourceUri "
                            + "header (the URI of another stylesheet) or the CamelXsltStylesheet header (the stylesheet "
                            + "itself, compiled for each message). Enable it only when these headers are set by the "
                            + "route, not taken from incoming messages.")
    private boolean allowTemplateFromHeader;
    @Metadata(defaultValue = "true",
              description = "Whether the endpoints load and compile their stylesheet once, at startup, and reuse it for "
                            + "every message. When false, the stylesheet is loaded and compiled again for each message, "
                            + "which picks up changes during development. A cached stylesheet can be reloaded at runtime "
                            + "with the JMX operation clearCachedStylesheet.")
    private boolean contentCache = true;
    @Metadata(label = "advanced",
              description = "A strategy that configures the javax.xml.transform.TransformerFactory, for example its "
                            + "features or attributes, before the stylesheet is compiled with it. Used by the endpoints "
                            + "that do not set their own.")
    private TransformerFactoryConfigurationStrategy transformerFactoryConfigurationStrategy;
    @Metadata(label = "advanced", description = "The fully qualified class name of the javax.xml.transform.TransformerFactory "
                                                + "implementation to compile the stylesheets with, for the endpoints that do not set their "
                                                + "own.")
    private String transformerFactoryClass;
    @Metadata(label = "advanced", defaultValue = "0",
              description = "The maximum total number of XPath operators in a stylesheet, set as the "
                            + "jdk.xml.xpathTotalOpLimit attribute on the TransformerFactory of each endpoint that does "
                            + "not set its own; a stylesheet that exceeds it fails to compile. 0 or less (default) leaves "
                            + "the JDK default of jdk.xml.xpathTotalOpLimit in effect (10000 unless overridden by the "
                            + "-Djdk.xml.xpathTotalOpLimit system property or jaxp.properties). A TransformerFactory that "
                            + "does not support this attribute, such as the one of Saxon, ignores it.")
    private int xpathTotalOpLimit;

    public XsltComponent() {
    }

    public XsltUriResolverFactory getUriResolverFactory() {
        return uriResolverFactory;
    }

    /**
     * A custom factory (org.apache.camel.component.xslt.XsltUriResolverFactory) that creates the
     * javax.xml.transform.URIResolver of each endpoint from the resource URI of the endpoint, for example to resolve
     * references relative to the stylesheet. Not used when uriResolver is set.
     */
    public void setUriResolverFactory(XsltUriResolverFactory uriResolverFactory) {
        this.uriResolverFactory = uriResolverFactory;
    }

    public URIResolver getUriResolver() {
        return uriResolver;
    }

    /**
     * A custom javax.xml.transform.URIResolver for the endpoints of this component that do not set their own: it loads
     * the stylesheet, its xsl:include and xsl:import references, and the documents of the document() function. When
     * set, uriResolverFactory is not used.
     */
    public void setUriResolver(URIResolver uriResolver) {
        this.uriResolver = uriResolver;
    }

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

    public boolean isContentCache() {
        return contentCache;
    }

    /**
     * Whether the endpoints load and compile their stylesheet once, at startup, and reuse it for every message. When
     * false, the stylesheet is loaded and compiled again for each message, which picks up changes during development. A
     * cached stylesheet can be reloaded at runtime with the JMX operation clearCachedStylesheet.
     */
    public void setContentCache(boolean contentCache) {
        this.contentCache = contentCache;
    }

    public TransformerFactoryConfigurationStrategy getTransformerFactoryConfigurationStrategy() {
        return transformerFactoryConfigurationStrategy;
    }

    /**
     * A strategy that configures the javax.xml.transform.TransformerFactory, for example its features or attributes,
     * before the stylesheet is compiled with it. Used by the endpoints that do not set their own.
     */
    public void setTransformerFactoryConfigurationStrategy(
            TransformerFactoryConfigurationStrategy transformerFactoryConfigurationStrategy) {
        this.transformerFactoryConfigurationStrategy = transformerFactoryConfigurationStrategy;
    }

    public String getTransformerFactoryClass() {
        return transformerFactoryClass;
    }

    /**
     * The fully qualified class name of the javax.xml.transform.TransformerFactory implementation to compile the
     * stylesheets with, for the endpoints that do not set their own.
     */
    public void setTransformerFactoryClass(String transformerFactoryClass) {
        this.transformerFactoryClass = transformerFactoryClass;
    }

    public int getXpathTotalOpLimit() {
        return xpathTotalOpLimit;
    }

    /**
     * The maximum total number of XPath operators in a stylesheet, set as the jdk.xml.xpathTotalOpLimit attribute on
     * the TransformerFactory of each endpoint that does not set its own; a stylesheet that exceeds it fails to compile.
     * 0 or less (default) leaves the JDK default of jdk.xml.xpathTotalOpLimit in effect (10000 unless overridden by the
     * -Djdk.xml.xpathTotalOpLimit system property or jaxp.properties). A TransformerFactory that does not support this
     * attribute, such as the one of Saxon, ignores it.
     */
    public void setXpathTotalOpLimit(int xpathTotalOpLimit) {
        this.xpathTotalOpLimit = xpathTotalOpLimit;
    }

    @Override
    protected Endpoint createEndpoint(String uri, final String remaining, Map<String, Object> parameters) throws Exception {
        XsltEndpoint endpoint = createXsltEndpoint(uri);
        configureEndpoint(endpoint, remaining, parameters);
        return endpoint;
    }

    protected XsltEndpoint createXsltEndpoint(String uri) {
        return new XsltEndpoint(uri, this);
    }

    protected void configureEndpoint(Endpoint endpoint, final String remaining, Map<String, Object> parameters)
            throws Exception {
        XsltEndpoint xslt = (XsltEndpoint) endpoint;
        xslt.setContentCache(isContentCache());
        xslt.setAllowTemplateFromHeader(isAllowTemplateFromHeader());

        // lookup custom resolver to use
        URIResolver resolver = resolveAndRemoveReferenceParameter(parameters, "uriResolver", URIResolver.class);
        if (resolver == null) {
            // not in endpoint then use component specific resolver
            resolver = getUriResolver();
        }
        if (resolver == null) {
            // lookup custom resolver factory to use
            XsltUriResolverFactory resolverFactory
                    = resolveAndRemoveReferenceParameter(parameters, "uriResolverFactory", XsltUriResolverFactory.class);
            if (resolverFactory == null) {
                // not in endpoint then use component specific resolver factory
                resolverFactory = getUriResolverFactory();
            }
            if (resolverFactory == null) {
                // fallback to use the Default URI resolver factory
                resolverFactory = new DefaultXsltUriResolverFactory();
            }

            resolver = resolverFactory.createUriResolver(getCamelContext(), remaining);
        }
        xslt.setUriResolver(resolver);

        setProperties(endpoint, parameters);

        String resourceUri = remaining;
        if (ResourceHelper.isHttpUri(resourceUri)) {
            // if its a http uri, then append additional parameters as they are part of the uri
            resourceUri = ResourceHelper.appendParameters(resourceUri, parameters);
        }
        LOG.debug("{} using schema resource: {}", this, resourceUri);
        xslt.setResourceUri(resourceUri);

        if (!parameters.isEmpty()) {
            // additional parameters need to be stored on endpoint as they can be used to configure xslt builder additionally
            xslt.setParameters(parameters);
        }
    }
}
