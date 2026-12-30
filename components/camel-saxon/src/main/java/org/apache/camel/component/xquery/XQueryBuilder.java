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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringWriter;
import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.Result;
import javax.xml.transform.Source;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stax.StAXSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.w3c.dom.Document;
import org.w3c.dom.Node;

import net.sf.saxon.Configuration;
import net.sf.saxon.dom.DocumentWrapper;
import net.sf.saxon.lib.ModuleURIResolver;
import net.sf.saxon.lib.ParseOptions;
import net.sf.saxon.om.AllElementsSpaceStrippingRule;
import net.sf.saxon.om.GroundedValue;
import net.sf.saxon.om.IgnorableSpaceStrippingRule;
import net.sf.saxon.om.Item;
import net.sf.saxon.om.NamespaceUri;
import net.sf.saxon.om.NodeInfo;
import net.sf.saxon.om.SequenceIterator;
import net.sf.saxon.om.StructuredQName;
import net.sf.saxon.om.TreeInfo;
import net.sf.saxon.query.DynamicQueryContext;
import net.sf.saxon.query.StaticQueryContext;
import net.sf.saxon.query.XQueryExpression;
import net.sf.saxon.s9api.XdmValue;
import net.sf.saxon.trans.XPathException;
import net.sf.saxon.value.AnyURIValue;
import net.sf.saxon.value.Base64BinaryValue;
import net.sf.saxon.value.BigDecimalValue;
import net.sf.saxon.value.BooleanValue;
import net.sf.saxon.value.DateTimeValue;
import net.sf.saxon.value.DoubleValue;
import net.sf.saxon.value.EmptySequence;
import net.sf.saxon.value.FloatValue;
import net.sf.saxon.value.Int64Value;
import net.sf.saxon.value.IntegerValue;
import net.sf.saxon.value.ObjectValue;
import net.sf.saxon.value.QNameValue;
import net.sf.saxon.value.SequenceExtent;
import net.sf.saxon.value.StringValue;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.RuntimeExpressionException;
import org.apache.camel.converter.jaxp.XMLReaderPool;
import org.apache.camel.spi.NamespaceAware;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.xml.BytesSource;
import org.apache.camel.util.xml.StringSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Creates an XQuery builder.
 * <p/>
 * The XQueryExpression, as you would expect, can be executed repeatedly, as often as you want, in the same or in
 * different threads.
 */
public abstract class XQueryBuilder implements Expression, Predicate, NamespaceAware, Processor {
    private static final Logger LOG = LoggerFactory.getLogger(XQueryBuilder.class);

    // DocumentBuilderFactory is not thread-safe, so it is created once and builder creation is synchronized on it
    private static final DocumentBuilderFactory DOCUMENT_BUILDER_FACTORY = createDocumentBuilderFactory();
    private Configuration configuration;
    private boolean defaultConfiguration;
    private Map<String, Object> configurationProperties = new HashMap<>();
    private XQueryExpression expression;
    private StaticQueryContext staticQueryContext;
    private Map<String, Object> parameters = new HashMap<>();
    private final Map<String, String> namespacePrefixes = new HashMap<>();
    private ResultFormat resultsFormat = ResultFormat.DOM;
    private Properties properties = new Properties();
    private Class<?> resultType;
    private boolean stripsAllWhiteSpace = true;
    private ModuleURIResolver moduleURIResolver;
    private boolean allowStAX;
    private Expression source;

    @Override
    public String toString() {
        return "XQuery[" + expression + "]";
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        Object body = evaluate(exchange);
        exchange.getMessage().setBody(body);

        // propagate headers
        exchange.getMessage().getHeaders().putAll(exchange.getIn().getHeaders());
    }

    @Override
    public void init(CamelContext context) {
        // must use synchronized for concurrency issues and only let it initialize once
        LOG.debug("Initializing XQueryBuilder {}", this);
        if (configuration == null && staticQueryContext != null) {
            // a supplied static query context brings its own Configuration with it
            configuration = staticQueryContext.getConfiguration();
        }
        if (configuration == null) {
            configuration = new Configuration();
            defaultConfiguration = true;
            // Harden the default Saxon Configuration against XML external entity (XXE) processing.
            // A message body that already arrives as a javax.xml.transform.Source is handed straight to
            // Saxon (see getSource and createDynamicContext) and therefore bypasses the hardened SAX/StAX
            // type converters that plain String, byte[] and InputStream bodies go through. Disable DOCTYPE
            // declarations and external entity/DTD resolution so that untrusted XML cannot pull in local
            // files or remote resources. This mirrors the secure defaults already applied by Camel's
            // XmlConverter and by camel-xslt-saxon.
            ParseOptions parseOptions = new ParseOptions()
                    .withSpaceStrippingRule(isStripsAllWhiteSpace()
                            ? AllElementsSpaceStrippingRule.getInstance() : IgnorableSpaceStrippingRule.getInstance())
                    .withParserFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                    .withParserFeature("http://xml.org/sax/features/external-general-entities", false)
                    .withParserFeature("http://xml.org/sax/features/external-parameter-entities", false)
                    .withParserFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            configuration.setParseOptions(parseOptions);
            LOG.debug("Created new Configuration {}", configuration);
        } else {
            LOG.debug("Using existing Configuration {}", configuration);
        }

        if (configurationProperties != null && !configurationProperties.isEmpty()) {
            for (Map.Entry<String, Object> entry : configurationProperties.entrySet()) {
                configuration.setConfigurationProperty(entry.getKey(), entry.getValue());
            }
        }
        if (staticQueryContext == null) {
            staticQueryContext = getConfiguration().newStaticQueryContext();
        } else if (staticQueryContext.getConfiguration() != getConfiguration()) {
            throw new IllegalArgumentException(
                    "The supplied staticQueryContext is bound to a different Saxon Configuration than the"
                                               + " configured configuration");
        } else {
            // work on a copy so declaring namespaces and setting a module resolver below
            // does not mutate the caller's context
            staticQueryContext = new StaticQueryContext(staticQueryContext);
        }
        if (moduleURIResolver != null) {
            staticQueryContext.setModuleURIResolver(moduleURIResolver);
        }

        Set<Map.Entry<String, String>> entries = namespacePrefixes.entrySet();
        for (Map.Entry<String, String> entry : entries) {
            String prefix = entry.getKey();
            String uri = entry.getValue();
            // skip invalid prefix or uri according to XQuery spec
            boolean invalid = "xml".equals(prefix) || "xmlns".equals(prefix);
            if (!invalid) {
                LOG.debug("Declaring namespace [prefix: {}, uri: {}]", prefix, uri);
                staticQueryContext.declareNamespace(prefix, NamespaceUri.of(uri));
                staticQueryContext.setInheritNamespaces(true);
            }
        }
        try {
            expression = createQueryExpression(staticQueryContext);
        } catch (Exception e) {
            throw RuntimeCamelException.wrapRuntimeException(e);
        }
    }

    @Override
    public <T> T evaluate(Exchange exchange, Class<T> type) {
        Object result = evaluate(exchange);
        return exchange.getContext().getTypeConverter().convertTo(type, result);
    }

    public Object evaluate(Exchange exchange) {
        try {
            LOG.debug("Evaluation: {} for exchange: {}", expression, exchange);

            if (resultType != null) {
                if (resultType.equals(String.class)) {
                    return evaluateAsString(exchange);
                } else if (Object.class.equals(resultType) || Collection.class.isAssignableFrom(resultType)) {
                    return evaluateAsList(exchange);
                } else if (DOMSource.class.isAssignableFrom(resultType)) {
                    return evaluateAsDOMSource(exchange);
                } else if (Node.class.isAssignableFrom(resultType)) {
                    // covers Node as well as Document, which extends Node
                    return evaluateAsDOM(exchange);
                } else {
                    throw new IllegalArgumentException("ResultType: " + resultType.getCanonicalName() + " not supported");
                }
            }
            switch (resultsFormat) {
                case Bytes:
                    return evaluateAsBytes(exchange);
                case BytesSource:
                    return evaluateAsBytesSource(exchange);
                case DOM:
                    return evaluateAsDOM(exchange);
                case DOMSource:
                    return evaluateAsDOMSource(exchange);
                case List:
                    return evaluateAsList(exchange);
                case StringSource:
                    return evaluateAsStringSource(exchange);
                case String:
                default:
                    return evaluateAsString(exchange);
            }
        } catch (Exception e) {
            throw new RuntimeExpressionException(e);
        }
    }

    public List<?> evaluateAsList(Exchange exchange) throws Exception {
        LOG.debug("evaluateAsList: {} for exchange: {}", expression, exchange);

        return getExpression().evaluate(createDynamicContext(exchange));
    }

    public Object evaluateAsStringSource(Exchange exchange) throws Exception {
        LOG.debug("evaluateAsString: {} for exchange: {}", expression, exchange);

        String text = evaluateAsString(exchange);
        return new StringSource(text);
    }

    public Object evaluateAsBytesSource(Exchange exchange) throws Exception {
        LOG.debug("evaluateAsBytesSource: {} for exchange: {}", expression, exchange);

        byte[] bytes = evaluateAsBytes(exchange);
        return new BytesSource(bytes);
    }

    public Node evaluateAsDOM(Exchange exchange) throws Exception {
        LOG.debug("evaluateAsDOM: {} for exchange: {}", expression, exchange);

        Document document;
        synchronized (DOCUMENT_BUILDER_FACTORY) {
            document = DOCUMENT_BUILDER_FACTORY.newDocumentBuilder().newDocument();
        }
        DOMResult result = new DOMResult(document);
        DynamicQueryContext context = createDynamicContext(exchange);
        XQueryExpression expression = getExpression();
        expression.run(context, result, properties);
        return result.getNode();
    }

    public DOMSource evaluateAsDOMSource(Exchange exchange) throws Exception {
        LOG.debug("evaluateAsDOMSource: {} for exchange: {}", expression, exchange);
        return new DOMSource(evaluateAsDOM(exchange));
    }

    public byte[] evaluateAsBytes(Exchange exchange) throws Exception {
        LOG.debug("evaluateAsBytes: {} for exchange: {}", expression, exchange);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Result result = new StreamResult(buffer);
        getExpression().run(createDynamicContext(exchange), result, properties);

        byte[] answer = buffer.toByteArray();
        buffer.close();
        return answer;
    }

    public String evaluateAsString(Exchange exchange) throws Exception {
        LOG.debug("evaluateAsString: {} for exchange: {}", expression, exchange);

        StringWriter buffer = new StringWriter();
        SequenceIterator iter = getExpression().iterator(createDynamicContext(exchange));
        for (Item item = iter.next(); item != null; item = iter.next()) {
            buffer.append(item.getStringValue());
        }

        String answer = buffer.toString();
        buffer.close();
        return answer;
    }

    @Override
    public boolean matches(Exchange exchange) {
        LOG.debug("Matches: {} for exchange: {}", expression, exchange);
        try {
            List<?> list = evaluateAsList(exchange);
            return matches(list);
        } catch (Exception e) {
            throw new RuntimeExpressionException(e);
        }
    }

    @Deprecated
    public void assertMatches(String text, Exchange exchange) throws AssertionError {
        List<?> list;

        try {
            list = evaluateAsList(exchange);
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        if (!matches(list)) {
            throw new AssertionError(this + " failed on " + exchange + " as evaluated: " + list);
        }
    }

    // Static helper methods
    //-------------------------------------------------------------------------

    /**
     * Creates a new {@link XQueryBuilder} to evaluate against the expression from the string.
     *
     * Important: The builder must be initialized before use.
     */
    public static XQueryBuilder xquery(final String queryText) {
        return new XQueryBuilder() {
            protected XQueryExpression createQueryExpression(StaticQueryContext staticQueryContext)
                    throws XPathException {
                return staticQueryContext.compileQuery(queryText);
            }
        };
    }

    /**
     * Creates a new {@link XQueryBuilder} to evaluate against the expression loaded from the reader.
     *
     * Important: The builder must be initialized before use.
     */
    public static XQueryBuilder xquery(final Reader reader) {
        return new XQueryBuilder() {
            protected XQueryExpression createQueryExpression(StaticQueryContext staticQueryContext)
                    throws XPathException, IOException {
                try {
                    return staticQueryContext.compileQuery(reader);
                } finally {
                    IOHelper.close(reader);
                }
            }
        };
    }

    /**
     * Creates a new {@link XQueryBuilder} to evaluate against the expression loaded from the input stream.
     *
     * Important: The builder must be initialized before use.
     */
    public static XQueryBuilder xquery(final InputStream in, final String characterSet) {
        return new XQueryBuilder() {
            protected XQueryExpression createQueryExpression(StaticQueryContext staticQueryContext)
                    throws XPathException {
                try {
                    return staticQueryContext.compileQuery(in, characterSet);
                } finally {
                    IOHelper.close(in);
                }
            }
        };
    }

    /**
     * Creates a new {@link XQueryBuilder} to evaluate against the expression loaded from the input stream.
     *
     * Important: The builder must be initialized before use.
     */
    public static XQueryBuilder xquery(final InputStream in) {
        return new XQueryBuilder() {
            protected XQueryExpression createQueryExpression(StaticQueryContext staticQueryContext)
                    throws XPathException {
                try {
                    return staticQueryContext.compileQuery(in, ObjectHelper.getDefaultCharacterSet());
                } finally {
                    IOHelper.close(in);
                }
            }
        };
    }

    // Fluent API
    // -------------------------------------------------------------------------
    public XQueryBuilder parameter(String name, Object value) {
        parameters.put(name, value);
        return this;
    }

    public XQueryBuilder namespace(String prefix, String uri) {
        namespacePrefixes.put(prefix, uri);
        return this;
    }

    public XQueryBuilder resultType(Class<?> resultType) {
        setResultType(resultType);
        return this;
    }

    public XQueryBuilder asBytes() {
        setResultsFormat(ResultFormat.Bytes);
        return this;
    }

    public XQueryBuilder asBytesSource() {
        setResultsFormat(ResultFormat.BytesSource);
        return this;
    }

    public XQueryBuilder asDOM() {
        setResultsFormat(ResultFormat.DOM);
        return this;
    }

    public XQueryBuilder asDOMSource() {
        setResultsFormat(ResultFormat.DOMSource);
        return this;
    }

    public XQueryBuilder asList() {
        setResultsFormat(ResultFormat.List);
        return this;
    }

    public XQueryBuilder asString() {
        setResultsFormat(ResultFormat.String);
        return this;
    }

    public XQueryBuilder asStringSource() {
        setResultsFormat(ResultFormat.StringSource);
        return this;
    }

    public XQueryBuilder stripsAllWhiteSpace() {
        setStripsAllWhiteSpace(true);
        return this;
    }

    public XQueryBuilder stripsIgnorableWhiteSpace() {
        setStripsAllWhiteSpace(false);
        return this;
    }

    /**
     * Enables to allow using StAX.
     * <p/>
     * When enabled StAX is preferred as the first choice as {@link Source}.
     */
    public XQueryBuilder allowStAX() {
        setAllowStAX(true);
        return this;
    }

    // Properties
    // -------------------------------------------------------------------------

    /**
     * Configures the namespace context from the given DOM element
     */
    @Override
    public void setNamespaces(Map<String, String> namespaces) {
        namespacePrefixes.putAll(namespaces);
    }

    @Override
    public Map<String, String> getNamespaces() {
        return namespacePrefixes;
    }

    public XQueryExpression getExpression() {
        return expression;
    }

    public Configuration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(Configuration configuration) {
        this.configuration = configuration;
    }

    public Map<String, Object> getConfigurationProperties() {
        return configurationProperties;
    }

    public void setConfigurationProperties(Map<String, Object> configurationProperties) {
        this.configurationProperties = Collections.unmodifiableMap(new HashMap<>(configurationProperties));
    }

    public StaticQueryContext getStaticQueryContext() {
        return staticQueryContext;
    }

    public void setStaticQueryContext(StaticQueryContext staticQueryContext) {
        this.staticQueryContext = staticQueryContext;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    public Properties getProperties() {
        return properties;
    }

    public void setProperties(Properties properties) {
        this.properties = properties;
    }

    public ResultFormat getResultsFormat() {
        return resultsFormat;
    }

    public void setResultsFormat(ResultFormat resultsFormat) {
        this.resultsFormat = resultsFormat;
    }

    public Class<?> getResultType() {
        return resultType;
    }

    public void setResultType(Class<?> resultType) {
        this.resultType = resultType;
    }

    public ModuleURIResolver getModuleURIResolver() {
        return moduleURIResolver;
    }

    public void setModuleURIResolver(ModuleURIResolver moduleURIResolver) {
        this.moduleURIResolver = moduleURIResolver;
    }

    public boolean isStripsAllWhiteSpace() {
        return stripsAllWhiteSpace;
    }

    public void setStripsAllWhiteSpace(boolean stripsAllWhiteSpace) {
        this.stripsAllWhiteSpace = stripsAllWhiteSpace;
    }

    public boolean isAllowStAX() {
        return allowStAX;
    }

    public void setAllowStAX(boolean allowStAX) {
        this.allowStAX = allowStAX;
    }

    public Expression getSource() {
        return source;
    }

    public void setSource(Expression source) {
        this.source = source;
    }

    // Implementation methods
    // -------------------------------------------------------------------------

    /**
     * A factory method to create the XQuery expression
     */
    protected abstract XQueryExpression createQueryExpression(StaticQueryContext staticQueryContext)
            throws XPathException, IOException;

    /**
     * Creates a dynamic context for the given exchange
     */
    protected DynamicQueryContext createDynamicContext(Exchange exchange) throws Exception {
        Configuration config = getConfiguration();
        DynamicQueryContext dynamicQueryContext = new DynamicQueryContext(config);

        Object payload = source != null ? source.evaluate(exchange, Object.class) : exchange.getMessage().getBody();
        Item item = exchange.getContext().getTypeConverter().tryConvertTo(Item.class, exchange, payload);
        if (item != null) {
            dynamicQueryContext.setContextItem(item);
        } else {
            // the underlying input stream, which we need to close to avoid locking files or other resources
            InputStream is = null;
            try {
                Source source;
                // only convert to input stream if really needed
                if (isInputStreamNeeded(payload)) {
                    is = exchange.getContext().getTypeConverter().convertTo(InputStream.class, exchange, payload);
                    source = getSource(exchange, is);
                } else {
                    source = getSource(exchange, payload);
                }
                if (source == null) {
                    // indicate it was not possible to convert to a Source type
                    throw new NoTypeConversionAvailableException(payload, Source.class);
                }
                TreeInfo doc = config.buildDocumentTree(source);
                dynamicQueryContext.setContextItem(doc.getRootNode());
            } finally {
                // can deal if it is null
                IOHelper.close(is);
            }
        }

        configureQuery(dynamicQueryContext, exchange);
        // call the reset if the in message body is StreamCache
        MessageHelper.resetStreamCache(exchange.getIn());
        return dynamicQueryContext;
    }

    /**
     * Checks whether we need an {@link InputStream} to access the message body.
     * <p/>
     * Depending on the content in the message body, we may not need to convert to {@link InputStream}.
     *
     * @return <tt>true</tt> to convert to {@link InputStream} beforehand converting to {@link Source} afterwards.
     */
    protected boolean isInputStreamNeeded(Object payload) {
        if (payload == null) {
            return false;
        }

        if (payload instanceof Source) {
            return false;
        } else if (payload instanceof String) {
            return false;
        } else if (payload instanceof byte[]) {
            return false;
        } else if (payload instanceof Node) {
            return false;
        }

        // yes an input stream is needed
        return true;
    }

    /**
     * Converts the inbound body to a {@link Source}, if the body is <b>not</b> already a {@link Source}.
     * <p/>
     * This implementation will prefer to source in the following order:
     * <ul>
     * <li>StAX - Is StAX is allowed</li>
     * <li>SAX - SAX as 2nd choice</li>
     * <li>Stream - Stream as 3rd choice</li>
     * <li>DOM - DOM as 4th choice</li>
     * </ul>
     */
    protected Source getSource(Exchange exchange, Object body) {
        // body may already be a source
        if (body instanceof Source) {
            return (Source) body;
        }

        Source source = null;
        if (isAllowStAX()) {
            source = exchange.getContext().getTypeConverter().tryConvertTo(StAXSource.class, exchange, body);
        }
        if (source == null) {
            // then try SAX
            SAXSource saxSource = exchange.getContext().getTypeConverter().tryConvertTo(SAXSource.class, exchange, body);
            if (saxSource != null && !defaultConfiguration) {
                // the Configuration of the user decides whether a DOCTYPE is accepted, and not the reader of Camel
                XMLReaderPool.allowDoctype(saxSource.getXMLReader());
            }
            source = saxSource;
        }
        if (source == null) {
            // then try stream
            source = exchange.getContext().getTypeConverter().tryConvertTo(StreamSource.class, exchange, body);
        }
        if (source == null) {
            // and fallback to DOM
            source = exchange.getContext().getTypeConverter().tryConvertTo(DOMSource.class, exchange, body);
        }
        return source;
    }

    /**
     * Configures the dynamic context with exchange specific parameters
     */
    protected void configureQuery(DynamicQueryContext dynamicQueryContext, Exchange exchange) {
        Set<String> externalVariables = new HashSet<>();
        for (StructuredQName name : expression.getExecutable().getGlobalParameters().keySet()) {
            // match by Clark name, so a variable in a namespace does not collide with the same local name
            // in another (or no) namespace
            String clarkName = name.getClarkName();
            externalVariables.add(clarkName);
            if (clarkName.startsWith("{")) {
                // a parameter may also use the EQName form, Q{namespace}local
                externalVariables.add("Q" + clarkName);
            }
        }
        addParameters(dynamicQueryContext, exchange.getAllProperties(), "", externalVariables);
        addParameters(dynamicQueryContext, exchange.getIn().getHeaders(), "in.headers.", externalVariables);
        if (externalVariables.contains("in.body") || !isConsumable(exchange.getIn().getBody())
                || (source == null && (exchange.getIn().getBody() instanceof Source
                        || exchange.getIn().getBody() instanceof Node))) {
            Object body = exchange.getIn().getBody();
            // Reuse the context item for a Source or DOM body, so that it is not read a second time.
            GroundedValue value = source == null && (body instanceof Source || body instanceof Node)
                    ? dynamicQueryContext.getContextItem()
                    : getAsParameter(body);
            dynamicQueryContext.setParameter(StructuredQName.fromClarkName("in.body"), value);
        }
        addParameters(dynamicQueryContext, getParameters(), "", externalVariables);
        dynamicQueryContext.setParameter(StructuredQName.fromClarkName("exchange"), getAsParameter(exchange));
        if (exchange.hasOut() && exchange.getPattern().isOutCapable()) {
            if (externalVariables.contains("out.body") || !isConsumable(exchange.getOut().getBody())) {
                dynamicQueryContext.setParameter(StructuredQName.fromClarkName("out.body"),
                        getAsParameter(exchange.getOut().getBody()));
            }
            addParameters(dynamicQueryContext, exchange.getOut().getHeaders(), "out.headers.", externalVariables);
        }
    }

    protected void addParameters(DynamicQueryContext dynamicQueryContext, Map<String, Object> map) {
        addParameters(dynamicQueryContext, map, "", null);
    }

    protected void addParameters(DynamicQueryContext dynamicQueryContext, Map<String, Object> map, String prefix) {
        addParameters(dynamicQueryContext, map, prefix, null);
    }

    // Saxon does not report external variables that declare a default value, so only
    // values that are expensive or consumable to convert are filtered by name.
    private static boolean isConsumable(Object value) {
        return isConsumable(value, null);
    }

    private static boolean isConsumable(Object value, Set<Object> visited) {
        if (value instanceof Source || value instanceof Node || value instanceof InputStream
                || value instanceof Reader) {
            return true;
        }
        // a consumable value nested in a collection or array is converted too, so the containing
        // value must not be bound either (and must not be converted more than once). Only reference
        // arrays are scanned, as a primitive array cannot hold a consumable value. The visited set
        // is created lazily, the first time the code looks inside a collection or an array
        if (value instanceof Collection<?> collection) {
            Set<Object> seen = visited != null ? visited : Collections.newSetFromMap(new IdentityHashMap<>());
            return seen.add(collection) && collection.stream().anyMatch(element -> isConsumable(element, seen));
        } else if (value instanceof Object[] array) {
            Set<Object> seen = visited != null ? visited : Collections.newSetFromMap(new IdentityHashMap<>());
            if (seen.add(array)) {
                for (Object element : array) {
                    if (isConsumable(element, seen)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static DocumentBuilderFactory createDocumentBuilderFactory() {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setExpandEntityReferences(false);
        factory.setXIncludeAware(false);
        // harden against XXE like the other DocumentBuilderFactory instances in Camel, even
        // though the factory is only used to create empty documents for the query result
        setFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true);
        setFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true);
        setFeature(factory, "http://xml.org/sax/features/external-general-entities", false);
        setFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false);
        setFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        return factory;
    }

    private static void setFeature(DocumentBuilderFactory factory, String feature, boolean value) {
        try {
            factory.setFeature(feature, value);
        } catch (ParserConfigurationException e) {
            LOG.warn("DocumentBuilderFactory doesn't support the feature {} with value {}, due to {}.", feature, value,
                    e.getMessage());
        }
    }

    private void addParameters(
            DynamicQueryContext dynamicQueryContext, Map<String, Object> map, String prefix,
            Set<String> externalVariables) {
        if (map != null) {
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                String name = prefix + entry.getKey();
                if (externalVariables == null || externalVariables.contains(name) || !isConsumable(entry.getValue())) {
                    dynamicQueryContext.setParameter(StructuredQName.fromClarkName(name), getAsParameter(entry.getValue()));
                }
            }
        }
    }

    protected GroundedValue getAsParameter(Object value) {
        if (value == null) {
            return EmptySequence.getInstance();
        } else if (value instanceof GroundedValue grounded) {
            // includes Saxon Item and NodeInfo values, which are used as-is
            return grounded;
        } else if (value instanceof XdmValue xdm) {
            return xdm.getUnderlyingValue();
        } else if (value instanceof String string) {
            return new StringValue(string);
        } else if (value instanceof Boolean bool) {
            return BooleanValue.get(bool);
        } else if (value instanceof Character character) {
            return new StringValue(character.toString());
        } else if (value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long) {
            return Int64Value.makeIntegerValue(((Number) value).longValue());
        } else if (value instanceof BigInteger bigInteger) {
            return IntegerValue.makeIntegerValue(bigInteger);
        } else if (value instanceof BigDecimal bigDecimal) {
            return new BigDecimalValue(bigDecimal);
        } else if (value instanceof Double doubleValue) {
            return DoubleValue.makeDoubleValue(doubleValue);
        } else if (value instanceof Float floatValue) {
            return FloatValue.makeFloatValue(floatValue);
        } else if (value instanceof Number number) {
            try {
                return new BigDecimalValue(new BigDecimal(number.toString()));
            } catch (NumberFormatException e) {
                return new ObjectValue<>(value);
            }
        } else if (value instanceof byte[] bytes) {
            return new Base64BinaryValue(bytes);
        } else if (value instanceof Date date) {
            return DateTimeValue.fromJavaInstant(date.toInstant());
        } else if (value instanceof URI uri) {
            return new AnyURIValue(uri.toString());
        } else if (value instanceof URL url) {
            return new AnyURIValue(url.toString());
        } else if (value instanceof QName qname) {
            return new QNameValue(qname.getPrefix(), NamespaceUri.of(qname.getNamespaceURI()), qname.getLocalPart());
        } else if (value instanceof UUID uuid) {
            return new StringValue(uuid.toString());
        } else if (value instanceof Enum<?> enumValue) {
            return new StringValue(enumValue.name());
        } else if (value instanceof Node node) {
            return wrapNode(node);
        } else if (value instanceof DOMSource domSource && domSource.getNode() != null) {
            return wrapNode(domSource.getNode());
        } else if (value instanceof Source source) {
            try {
                return getConfiguration().buildDocumentTree(source).getRootNode();
            } catch (XPathException e) {
                throw new RuntimeCamelException("Failed to build a document from the XQuery parameter source", e);
            }
        } else if (value instanceof Collection<?> collection) {
            return asSequence(collection);
        } else if (value.getClass().isArray()) {
            List<Object> elements = new ArrayList<>(Array.getLength(value));
            for (int i = 0; i < Array.getLength(value); i++) {
                elements.add(Array.get(value, i));
            }
            return asSequence(elements);
        } else {
            return new ObjectValue<>(value);
        }
    }

    private GroundedValue asSequence(Iterable<?> values) {
        List<Item> items = new ArrayList<>();
        for (Object element : values) {
            for (Item item : getAsParameter(element).asIterable()) {
                items.add(item);
            }
        }
        return items.isEmpty() ? EmptySequence.getInstance() : SequenceExtent.makeSequenceExtent(items);
    }

    private NodeInfo wrapNode(Node node) {
        Node root = node.getNodeType() == Node.DOCUMENT_NODE ? node : node.getOwnerDocument();
        return new DocumentWrapper(root, null, getConfiguration()).wrap(node);
    }

    protected boolean matches(List<?> results) {
        return ObjectHelper.matches(results);
    }

}
