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
package org.apache.camel.component.xquery;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import net.sf.saxon.Configuration;
import net.sf.saxon.lib.ModuleURIResolver;
import net.sf.saxon.query.StaticQueryContext;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ProcessorEndpoint;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.builder.ExpressionBuilder;
import org.apache.camel.support.service.ServiceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Query and/or transform XML payloads using XQuery and Saxon.
 */
@UriEndpoint(firstVersion = "1.0.0", scheme = "xquery", title = "XQuery", syntax = "xquery:resourceUri",
             producerOnly = true, remote = false, category = { Category.TRANSFORMATION })
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                  format = "xml", dependsOn = "source",
                                  description = "The XML to query: text, bytes, a stream, a file, a DOM or another"
                                                + " javax.xml.transform.Source. A Map or no body fails"),
           producerOut = @BodyType(value = Carrier.POJO, javaType = "org.w3c.dom.Document", dependsOn = "resultType",
                                   byOption = {
                                           @BodyType.When(option = "resultsFormat", value = "Bytes", carriers = Carrier.BYTES,
                                                          javaType = "byte[]"),
                                           @BodyType.When(option = "resultsFormat", value = "BytesSource",
                                                          carriers = Carrier.POJO,
                                                          javaType = "org.apache.camel.util.xml.BytesSource"),
                                           @BodyType.When(option = "resultsFormat", value = "DOMSource",
                                                          carriers = Carrier.POJO,
                                                          javaType = "javax.xml.transform.dom.DOMSource"),
                                           @BodyType.When(option = "resultsFormat", value = "List", carriers = Carrier.LIST),
                                           @BodyType.When(option = "resultsFormat", value = "String", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "resultsFormat", value = "StringSource",
                                                          carriers = Carrier.POJO,
                                                          javaType = "org.apache.camel.util.xml.StringSource") },
                                   description = "The result of the query as a DOM Document. A query that gives text, a number"
                                                 + " or more than one element fails with the default DOM: set resultsFormat to"
                                                 + " String or List"))
public class XQueryEndpoint extends ProcessorEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(XQueryEndpoint.class);

    private volatile XQueryBuilder xquery;

    @UriPath(description = "The XQuery query to run: a resource on the classpath (the default), or with a prefix such as"
                           + " classpath:, file:, http:, ref: or bean:. The producer loads and compiles it once, when the"
                           + " endpoint starts, and reads it with the default charset of the JVM.")
    @Metadata(required = true)
    private String resourceUri;
    @UriParam(label = "advanced",
              description = "A custom Saxon Configuration to compile and run the query with. Without it, the producer"
                            + " creates a Configuration whose ParseOptions apply the stripsAllWhiteSpace option, disallow"
                            + " DOCTYPE declarations and do not load external entities or DTDs. A Configuration set here is"
                            + " used as it is, without these ParseOptions. It must be the Configuration of a custom "
                            + "staticQueryContext, when both are set.")
    private Configuration configuration;
    @UriParam(label = "advanced",
              description = "Saxon configuration properties that the producer sets on the Configuration with"
                            + " setConfigurationProperty, as a map of feature name to value, such as"
                            + " http://saxon.sf.net/feature/allow-external-functions. They are also set on a custom"
                            + " configuration. When set on the endpoint, they replace the configurationProperties of the"
                            + " component.")
    private Map<String, Object> configurationProperties = new HashMap<>();
    @UriParam(label = "advanced",
              description = "A custom Saxon StaticQueryContext to compile the query with, for example with a base URI,"
                            + " declared namespaces or a module URI resolver. The producer works on a copy of it, so it is not"
                            + " mutated; namespacePrefixes adds to its namespaces and a moduleURIResolver set explicitly on the endpoint replaces its resolver; otherwise the resolver of the supplied context is used instead of the component resolver. The Configuration of the supplied context decides the XML parser settings, so the hardened ParseOptions are not applied to it.")
    private StaticQueryContext staticQueryContext;
    @UriParam(label = "advanced",
              description = "Additional external variables of the query, as a map of variable name to value, for the"
                            + " variables that the query declares with declare variable $name external. Besides these, the"
                            + " query gets each exchange property by its name, each header as in.headers.name, the body as"
                            + " in.body and the Exchange as exchange. The producer sets these parameters on the"
                            + " DynamicQueryContext after the exchange properties, so they replace an exchange property of"
                            + " the same name. Values become typed XML Schema atomic values where possible: String and Character as"
                            + " xs:string, Boolean as xs:boolean, Byte, Short, Integer and Long as xs:integer, BigInteger"
                            + " as xs:integer, BigDecimal as xs:decimal, Double as xs:double and Float as xs:float, with"
                            + " java.util.Date values as xs:dateTime, byte[]"
                            + " as xs:base64Binary, URI and URL as xs:anyURI, QName as xs:QName, a DOM Node or Source as"
                            + " a node, a Saxon Item, NodeInfo or XdmValue as itself, and a Collection or array as a"
                            + " sequence of its converted elements. Any other value is passed as an external Java object"
                            + " (ObjectValue).")
    private Map<String, Object> parameters = new HashMap<>();
    @UriParam(description = "The namespaces to declare in the StaticQueryContext of the query, as a map of prefix to"
                            + " namespace URI, so the query can use these prefixes without declaring them in its prolog. The"
                            + " prefixes xml and xmlns are skipped.")
    private Map<String, String> namespacePrefixes = new HashMap<>();
    @UriParam(defaultValue = "DOM",
              description = "The type of the result that the producer sets as the message body. DOM: an"
                            + " org.w3c.dom.Document, which fails when the result is text, a number or more than one"
                            + " element. Bytes: the result serialized by Saxon to a byte[], with the serialization"
                            + " parameters of the properties option; BytesSource: the same as a BytesSource. String: the"
                            + " string values of the result items concatenated, which is the text without the XML markup;"
                            + " StringSource: the same as a StringSource. List: a java.util.List of the result items, with a"
                            + " Saxon NodeInfo for each node and a Java object for each atomic value. DOMSource: a"
                            + " javax.xml.transform.dom.DOMSource wrapping the DOM Document. The resultType option takes precedence over this option.")
    private ResultFormat resultsFormat = ResultFormat.DOM;
    @UriParam(label = "advanced",
              description = "The serialization parameters (output properties) of the result, such as method, indent or"
                            + " omit-xml-declaration (the names of javax.xml.transform.OutputKeys). They replace the output"
                            + " declarations of the query, and Saxon drops an invalid one with a warning. Saxon uses them"
                            + " when it writes the result, with the resultsFormat Bytes, BytesSource, DOM and DOMSource, and not with"
                            + " String, StringSource and List.")
    private Properties properties = new Properties();
    @UriParam(description = "The Java type of the result, which takes precedence over the resultsFormat option:"
                            + " java.lang.String gives the String format, java.util.Collection or a subtype such as"
                            + " java.util.List the List format, javax.xml.transform.dom.DOMSource the DOMSource format and"
                            + " org.w3c.dom.Node or org.w3c.dom.Document the DOM format. Any other type fails with an"
                            + " IllegalArgumentException.")
    private Class<?> resultType;
    @UriParam(defaultValue = "true",
              description = "Whether Saxon removes all the whitespace-only text nodes of the input document"
                            + " (AllElementsSpaceStrippingRule). If false, it removes only the ignorable whitespace, which is"
                            + " the whitespace in element-only content that a DTD or schema declares"
                            + " (IgnorableSpaceStrippingRule). It applies when the producer builds the Saxon tree of the"
                            + " input, and not when the configuration or staticQueryContext option is set.")
    private boolean stripsAllWhiteSpace = true;
    @UriParam(label = "advanced",
              description = "A custom Saxon ModuleURIResolver that loads the library modules of the import module"
                            + " declarations of the query. A resolver set on the endpoint takes precedence over the moduleURIResolver of the component and over a resolver on a supplied staticQueryContext. If no resolver is set on the endpoint, a resolver on a supplied staticQueryContext takes precedence over the component resolver.")
    private ModuleURIResolver moduleURIResolver;
    private boolean moduleURIResolverExplicit;
    @UriParam(description = "Whether the producer first tries to convert the message body to a"
                            + " javax.xml.transform.stax.StAXSource for Saxon to read, before SAXSource, StreamSource and"
                            + " DOMSource. It is not used when the body is already a javax.xml.transform.Source or converts"
                            + " to a Saxon Item.")
    private boolean allowStAX;
    @UriParam(description = "Source to use, instead of message body. You can prefix with variable:, header:, or property:"
                            + " to specify kind of source. Otherwise, the source is assumed to be a variable. Use empty or"
                            + " null to use default source, which is the message body.")
    private String source;

    public XQueryEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException(
                "The xquery endpoint " + getEndpointUri() + " supports only the producer: use it in to() instead of from()");
    }

    public String getResourceUri() {
        return resourceUri;
    }

    /**
     * The XQuery query to run: a resource on the classpath (the default), or with a prefix such as classpath:, file:,
     * http:, ref: or bean:. The producer loads and compiles it once, when the endpoint starts, and reads it with the
     * default charset of the JVM.
     */
    public void setResourceUri(String resourceUri) {
        this.resourceUri = resourceUri;
    }

    public Configuration getConfiguration() {
        return configuration;
    }

    /**
     * A custom Saxon Configuration to compile and run the query with. Without it, the producer creates a Configuration
     * whose ParseOptions apply the stripsAllWhiteSpace option, disallow DOCTYPE declarations and do not load external
     * entities or DTDs. A Configuration set here is used as it is, without these ParseOptions. It must be the
     * Configuration of a custom staticQueryContext, when both are set.
     */
    public void setConfiguration(Configuration configuration) {
        this.configuration = configuration;
    }

    public Map<String, Object> getConfigurationProperties() {
        return configurationProperties;
    }

    /**
     * Saxon configuration properties that the producer sets on the Configuration with setConfigurationProperty, as a
     * map of feature name to value, such as http://saxon.sf.net/feature/allow-external-functions. They are also set on
     * a custom configuration. When set on the endpoint, they replace the configurationProperties of the component.
     */
    public void setConfigurationProperties(Map<String, Object> configurationProperties) {
        this.configurationProperties = configurationProperties;
    }

    public StaticQueryContext getStaticQueryContext() {
        return staticQueryContext;
    }

    /**
     * A custom Saxon StaticQueryContext to compile the query with, for example with a base URI, declared namespaces or
     * a module URI resolver. The producer works on a copy of it, so it is not mutated; namespacePrefixes adds to its
     * namespaces and a moduleURIResolver set explicitly on the endpoint replaces its resolver; otherwise the resolver
     * of the supplied context is used instead of the component resolver. The Configuration of the supplied context
     * decides the XML parser settings, so the hardened ParseOptions are not applied to it.
     */
    public void setStaticQueryContext(StaticQueryContext staticQueryContext) {
        this.staticQueryContext = staticQueryContext;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    /**
     * Additional external variables of the query, as a map of variable name to value, for the variables that the query
     * declares with declare variable $name external. Besides these, the query gets each exchange property by its name,
     * each header as in.headers.name, the body as in.body and the Exchange as exchange. The producer sets these
     * parameters on the DynamicQueryContext after the exchange properties, so they replace an exchange property of the
     * same name. Values become typed XML Schema atomic values where possible: String and Character as xs:string,
     * Boolean as xs:boolean, Byte, Short, Integer and Long as xs:integer, BigInteger as xs:integer, BigDecimal as
     * xs:decimal, Double as xs:double and Float as xs:float, with java.util.Date values as xs:dateTime, byte[] as
     * xs:base64Binary, URI and URL as xs:anyURI, QName as xs:QName, a DOM Node or Source as a node, a Saxon Item,
     * NodeInfo or XdmValue as itself, and a Collection or array as a sequence of its converted elements. Any other
     * value is passed as an external Java object (ObjectValue).
     */
    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    public Map<String, String> getNamespacePrefixes() {
        return namespacePrefixes;
    }

    /**
     * The namespaces to declare in the StaticQueryContext of the query, as a map of prefix to namespace URI, so the
     * query can use these prefixes without declaring them in its prolog. The prefixes xml and xmlns are skipped.
     */
    public void setNamespacePrefixes(Map<String, String> namespacePrefixes) {
        this.namespacePrefixes = namespacePrefixes;
    }

    public ResultFormat getResultsFormat() {
        return resultsFormat;
    }

    /**
     * The type of the result that the producer sets as the message body. DOM: an org.w3c.dom.Document, which fails when
     * the result is text, a number or more than one element. Bytes: the result serialized by Saxon to a byte[], with
     * the serialization parameters of the properties option; BytesSource: the same as a BytesSource. String: the string
     * values of the result items concatenated, which is the text without the XML markup; StringSource: the same as a
     * StringSource. List: a java.util.List of the result items, with a Saxon NodeInfo for each node and a Java object
     * for each atomic value. DOMSource: a javax.xml.transform.dom.DOMSource wrapping the DOM Document. The resultType
     * option takes precedence over this option.
     */
    public void setResultsFormat(ResultFormat resultsFormat) {
        this.resultsFormat = resultsFormat;
    }

    public Properties getProperties() {
        return properties;
    }

    /**
     * The serialization parameters (output properties) of the result, such as method, indent or omit-xml-declaration
     * (the names of javax.xml.transform.OutputKeys). They replace the output declarations of the query, and Saxon drops
     * an invalid one with a warning. Saxon uses them when it writes the result, with the resultsFormat Bytes,
     * BytesSource, DOM and DOMSource, and not with String, StringSource and List.
     */
    public void setProperties(Properties properties) {
        this.properties = properties;
    }

    public Class<?> getResultType() {
        return resultType;
    }

    /**
     * The Java type of the result, which takes precedence over the resultsFormat option: java.lang.String gives the
     * String format, java.util.Collection or a subtype such as java.util.List the List format,
     * javax.xml.transform.dom.DOMSource the DOMSource format and org.w3c.dom.Node or org.w3c.dom.Document the DOM
     * format. Any other type fails with an IllegalArgumentException.
     */
    public void setResultType(Class<?> resultType) {
        this.resultType = resultType;
    }

    public boolean isStripsAllWhiteSpace() {
        return stripsAllWhiteSpace;
    }

    /**
     * Whether Saxon removes all the whitespace-only text nodes of the input document (AllElementsSpaceStrippingRule).
     * If false, it removes only the ignorable whitespace, which is the whitespace in element-only content that a DTD or
     * schema declares (IgnorableSpaceStrippingRule). It applies when the producer builds the Saxon tree of the input,
     * and not when the configuration or staticQueryContext option is set.
     */
    public void setStripsAllWhiteSpace(boolean stripsAllWhiteSpace) {
        this.stripsAllWhiteSpace = stripsAllWhiteSpace;
    }

    public ModuleURIResolver getModuleURIResolver() {
        return moduleURIResolver;
    }

    /**
     * A custom Saxon ModuleURIResolver that loads the library modules of the import module declarations of the query. A
     * resolver set on the endpoint takes precedence over the moduleURIResolver of the component and over a resolver on
     * a supplied staticQueryContext. If no resolver is set on the endpoint, a resolver on a supplied staticQueryContext
     * takes precedence over the component resolver.
     */
    public void setModuleURIResolver(ModuleURIResolver moduleURIResolver) {
        this.moduleURIResolver = moduleURIResolver;
        this.moduleURIResolverExplicit = moduleURIResolver != null;
    }

    void setDefaultModuleURIResolver(ModuleURIResolver moduleURIResolver) {
        this.moduleURIResolver = moduleURIResolver;
        this.moduleURIResolverExplicit = false;
    }

    public boolean isAllowStAX() {
        return allowStAX;
    }

    /**
     * Whether the producer first tries to convert the message body to a javax.xml.transform.stax.StAXSource for Saxon
     * to read, before SAXSource, StreamSource and DOMSource. It is not used when the body is already a
     * javax.xml.transform.Source or converts to a Saxon Item.
     */
    public void setAllowStAX(boolean allowStAX) {
        this.allowStAX = allowStAX;
    }

    public String getSource() {
        return source;
    }

    /**
     * Source to use, instead of message body. You can prefix with variable:, header:, or property: to specify kind of
     * source. Otherwise, the source is assumed to be a variable. Use empty or null to use default source, which is the
     * message body.
     */
    public void setSource(String source) {
        this.source = source;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        if (ResourceHelper.isClasspathUri(resourceUri)) {
            doInitXQuery();
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (!ResourceHelper.isClasspathUri(resourceUri)) {
            doInitXQuery();
        }
        ServiceHelper.startService(xquery);
    }

    protected void doInitXQuery() throws Exception {
        LOG.debug("{} using schema resource: {}", this, resourceUri);
        InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(getCamelContext(), resourceUri);

        this.xquery = XQueryBuilder.xquery(is);
        this.xquery.setConfiguration(getConfiguration());
        this.xquery.setConfigurationProperties(getConfigurationProperties());
        this.xquery.setStaticQueryContext(getStaticQueryContext());
        this.xquery.setParameters(getParameters());
        this.xquery.setNamespaces(namespacePrefixes);
        this.xquery.setResultsFormat(getResultsFormat());
        this.xquery.setProperties(getProperties());
        this.xquery.setResultType(getResultType());
        this.xquery.setStripsAllWhiteSpace(isStripsAllWhiteSpace());
        this.xquery.setAllowStAX(isAllowStAX());
        // A resolver on a supplied staticQueryContext takes precedence over the component resolver;
        // only a resolver set explicitly on this endpoint replaces it
        if (moduleURIResolverExplicit || getStaticQueryContext() == null
                || getStaticQueryContext().getModuleURIResolver() == null) {
            this.xquery.setModuleURIResolver(getModuleURIResolver());
        }
        this.xquery.setSource(ExpressionBuilder.singleInputExpression(getSource()));
        this.xquery.init(getCamelContext());

        setProcessor(xquery);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        ServiceHelper.stopService(xquery);
    }
}
