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
package org.apache.camel.component.thymeleaf;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.ResourceEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.templateresolver.DefaultTemplateResolver;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.templateresolver.ITemplateResolver;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.templateresolver.UrlTemplateResolver;
import org.thymeleaf.templateresolver.WebApplicationTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

/**
 * Transform messages using a Thymeleaf template.
 */
@UriEndpoint(firstVersion = "4.1.0", scheme = "thymeleaf", title = "Thymeleaf", syntax = "thymeleaf:resourceUri",
             remote = false, producerOnly = true, category = { Category.TRANSFORMATION },
             headersClass = ThymeleafConstants.class)
@Metadata(excludeProperties = "contentCache")
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The template gets the body as ${body}, as it is: text, or a Map, a List or a"
                                                + " POJO to read from; no body prints as empty text, and bytes or a stream"
                                                + " are not read as text. The template is the resource, or the"
                                                + " CamelThymeleafTemplate header with allowTemplateFromHeader=true, never the"
                                                + " body"),
           producerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String",
                                   description = "The text the template writes, in its templateMode such as HTML. The headers"
                                                 + " are kept"))
public class ThymeleafEndpoint extends ResourceEndpoint {

    private TemplateEngine templateEngine;
    private boolean customTemplateEngine;
    // the template that the DEFAULT resolver of templateEngine always returns
    private String defaultResolverTemplate;
    // renders the template text that Camel loads itself (resource URI with a scheme)
    private TemplateEngine textTemplateEngine;
    private String template;
    private JakartaServletWebApplication jakartaServletWebApplication;

    @UriParam(label = "advanced", defaultValue = "CLASS_LOADER",
              description = "The Thymeleaf template resolver that turns the template name into the template:"
                            + " CLASS_LOADER (ClassLoaderTemplateResolver) reads a resource from the classpath,"
                            + " FILE (FileTemplateResolver) reads a file, relative to the working directory or absolute,"
                            + " URL (UrlTemplateResolver) reads the template name as a URL,"
                            + " STRING (StringTemplateResolver) uses the template name itself as the template text,"
                            + " DEFAULT (DefaultTemplateResolver) also uses the template name as the template text, and"
                            + " creates the template engine again when the template changes,"
                            + " and WEB_APP (WebApplicationTemplateResolver) reads a resource of a Jakarta Servlet web"
                            + " application, which needs a JakartaServletWebApplication set on the endpoint in Java."
                            + " When the resource URI has a scheme such as classpath:, file: or ref: and the resolver is not"
                            + " URL, Camel loads the template text itself and renders the text as the template, with the"
                            + " templateMode option.",
              javaType = "org.apache.camel.component.thymeleaf.ThymeleafResolverType")
    private ThymeleafResolverType resolver = ThymeleafResolverType.CLASS_LOADER;
    @UriParam(description = "The Thymeleaf template mode: HTML, XML, TEXT, JAVASCRIPT, CSS, or RAW (outputs the template"
                            + " as it is, without processing). With the CLASS_LOADER, FILE, URL and WEB_APP resolvers, a"
                            + " resource name (with prefix and suffix) that ends with a known file extension sets the"
                            + " template mode and this option is ignored: .html, .htm and .xhtml for HTML; .xml, .rss and"
                            + " .atom for XML; .js and .json for JAVASCRIPT; .css for CSS; .txt for TEXT."
                            + " An unknown value falls back to HTML.",
              defaultValue = "HTML",
              enums = "HTML,XML,TEXT,JAVASCRIPT,CSS,RAW")
    private String templateMode;
    @UriParam(label = "advanced",
              description = "The prefix that the template resolver adds to the template name to build the resource name,"
                            + " such as templates/. Used by the CLASS_LOADER, FILE, URL and WEB_APP resolvers.")
    private String prefix;
    @UriParam(label = "advanced",
              description = "The suffix that the template resolver adds to the template name to build the resource name,"
                            + " such as .html. It is not added when the template name already ends with a known file"
                            + " extension (.html, .htm, .xhtml, .xml, .rss, .atom, .js, .json, .css, .txt)."
                            + " Used by the CLASS_LOADER, FILE, URL and WEB_APP resolvers.")
    private String suffix;
    @UriParam(label = "advanced",
              description = "The character encoding, such as UTF-8, that is used to read the template resource."
                            + " When not set, the JVM default charset is used. Used by the CLASS_LOADER, FILE, URL and"
                            + " WEB_APP resolvers, and when Camel loads a template itself (resource URI with a scheme).")
    private String encoding;
    @UriParam(label = "advanced",
              description = "The order of the template resolver in the resolver chain of the template engine. The endpoint"
                            + " configures only one template resolver, so the order has no effect.")
    private Integer order;
    @UriParam(description = "Whether the template resolver checks that the template resource exists before it returns it."
                            + " A missing template then fails with a template resolution error instead of an error when"
                            + " the template is read. Thymeleaf defaults to false. The URL resolver checks a URL other than"
                            + " file: with a HEAD request. The STRING and DEFAULT resolvers always find their template.")
    private Boolean checkExistence;
    @UriParam(description = "How long, in milliseconds, a cached template stays valid in the template cache of the"
                            + " template engine before it is resolved and parsed again. Only used when the template is"
                            + " cacheable. When not set, a cached template stays until the template cache (200 entries)"
                            + " evicts it as the least recently used one. Not used by the DEFAULT resolver.")
    private Long cacheTimeToLive;
    @UriParam(description = "Whether the template engine caches the resolved and parsed template. When not set, the"
                            + " Thymeleaf default applies: true for the CLASS_LOADER, FILE, URL and WEB_APP resolvers, false"
                            + " for STRING and for a template that Camel loads itself (resource URI with a scheme). Set it to false to read a changed template again on every message. The DEFAULT"
                            + " resolver always caches.")
    private Boolean cacheable;
    @UriParam(description = "Whether the CamelThymeleafResourceUri and CamelThymeleafTemplate headers can replace the"
                            + " template of the endpoint. CamelThymeleafResourceUri gives another resource URI, which Camel"
                            + " renders with an endpoint of the same options; CamelThymeleafTemplate is passed to the"
                            + " template engine as the template, read as template text by the STRING and DEFAULT resolvers"
                            + " and as a template name by the others. Camel removes both headers. Enable it only when the"
                            + " message senders are trusted, as whoever sets these headers chooses the template that runs.")
    private boolean allowTemplateFromHeader;

    public ThymeleafEndpoint() {
    }

    public ThymeleafEndpoint(String endpointURI, Component component, String resourceURI) {
        super(endpointURI, component, resourceURI);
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
        return "thymeleaf:" + getResourceUri();
    }

    public String getTemplateMode() {
        return templateMode;
    }

    /**
     * The Thymeleaf template mode: HTML, XML, TEXT, JAVASCRIPT, CSS, or RAW (outputs the template as it is, without
     * processing). With the CLASS_LOADER, FILE, URL and WEB_APP resolvers, a resource name (with prefix and suffix)
     * that ends with a known file extension sets the template mode and this option is ignored: .html, .htm and .xhtml
     * for HTML; .xml, .rss and .atom for XML; .js and .json for JAVASCRIPT; .css for CSS; .txt for TEXT. An unknown
     * value falls back to HTML.
     */
    public void setTemplateMode(String templateMode) {
        this.templateMode = templateMode;
    }

    public ThymeleafResolverType getResolver() {
        return resolver;
    }

    /**
     * The Thymeleaf template resolver that turns the template name into the template: CLASS_LOADER
     * (ClassLoaderTemplateResolver) reads a resource from the classpath, FILE (FileTemplateResolver) reads a file,
     * relative to the working directory or absolute, URL (UrlTemplateResolver) reads the template name as a URL, STRING
     * (StringTemplateResolver) uses the template name itself as the template text, DEFAULT (DefaultTemplateResolver)
     * also uses the template name as the template text, and creates the template engine again when the template
     * changes, and WEB_APP (WebApplicationTemplateResolver) reads a resource of a Jakarta Servlet web application,
     * which needs a JakartaServletWebApplication set on the endpoint in Java. When the resource URI has a scheme such
     * as classpath:, file: or ref: and the resolver is not URL, Camel loads the template text itself and renders the
     * text as the template, with the templateMode option.
     */
    public void setResolver(ThymeleafResolverType resolver) {
        this.resolver = resolver;
    }

    public String getPrefix() {
        return prefix;
    }

    /**
     * The prefix that the template resolver adds to the template name to build the resource name, such as templates/.
     * Used by the CLASS_LOADER, FILE, URL and WEB_APP resolvers.
     */
    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public String getSuffix() {
        return suffix;
    }

    /**
     * The suffix that the template resolver adds to the template name to build the resource name, such as .html. It is
     * not added when the template name already ends with a known file extension (.html, .htm, .xhtml, .xml, .rss,
     * .atom, .js, .json, .css, .txt). Used by the CLASS_LOADER, FILE, URL and WEB_APP resolvers.
     */
    public void setSuffix(String suffix) {
        this.suffix = suffix;
    }

    public String getEncoding() {
        return encoding;
    }

    /**
     * The character encoding, such as UTF-8, that is used to read the template resource. When not set, the JVM default
     * charset is used. Used by the CLASS_LOADER, FILE, URL and WEB_APP resolvers, and when Camel loads a template
     * itself (resource URI with a scheme).
     */
    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public Integer getOrder() {
        return order;
    }

    /**
     * The order of the template resolver in the resolver chain of the template engine. The endpoint configures only one
     * template resolver, so the order has no effect.
     */
    public void setOrder(Integer order) {
        this.order = order;
    }

    public Boolean getCheckExistence() {
        return checkExistence;
    }

    /**
     * Whether the template resolver checks that the template resource exists before it returns it. A missing template
     * then fails with a template resolution error instead of an error when the template is read. Thymeleaf defaults to
     * false. The URL resolver checks a URL other than file: with a HEAD request. The STRING and DEFAULT resolvers
     * always find their template.
     */
    public void setCheckExistence(Boolean checkExistence) {
        this.checkExistence = checkExistence;
    }

    public Long getCacheTimeToLive() {
        return cacheTimeToLive;
    }

    /**
     * How long, in milliseconds, a cached template stays valid in the template cache of the template engine before it
     * is resolved and parsed again. Only used when the template is cacheable. When not set, a cached template stays
     * until the template cache (200 entries) evicts it as the least recently used one. Not used by the DEFAULT
     * resolver.
     */
    public void setCacheTimeToLive(Long cacheTimeToLive) {
        this.cacheTimeToLive = cacheTimeToLive;
    }

    public Boolean getCacheable() {
        return cacheable;
    }

    /**
     * Whether the template engine caches the resolved and parsed template. When not set, the Thymeleaf default applies:
     * true for the CLASS_LOADER, FILE, URL and WEB_APP resolvers, false for STRING and for a template that Camel loads
     * itself (resource URI with a scheme). Set it to false to read a changed template again on every message. The
     * DEFAULT resolver always caches.
     */
    public void setCacheable(Boolean cacheable) {
        this.cacheable = cacheable;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the CamelThymeleafResourceUri and CamelThymeleafTemplate headers can replace the template of the
     * endpoint. CamelThymeleafResourceUri gives another resource URI, which Camel renders with an endpoint of the same
     * options; CamelThymeleafTemplate is passed to the template engine as the template, read as template text by the
     * STRING and DEFAULT resolvers and as a template name by the others. Camel removes both headers. Enable it only
     * when the message senders are trusted, as whoever sets these headers chooses the template that runs.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    protected TemplateEngine getTemplateEngine() {
        getInternalLock().lock();
        try {
            if (templateEngine == null) {
                defaultResolverTemplate = resolver == ThymeleafResolverType.DEFAULT ? template : null;
                ITemplateResolver templateResolver;

                switch (resolver) {
                    case CLASS_LOADER -> {
                        templateResolver = classLoaderTemplateResolver();
                    }
                    case DEFAULT -> {
                        templateResolver = defaultTemplateResolver();
                    }
                    case FILE -> {
                        templateResolver = fileTemplateResolver();
                    }
                    case STRING -> {
                        templateResolver = stringTemplateResolver();
                    }
                    case URL -> {
                        templateResolver = urlTemplateResolver();
                    }
                    case WEB_APP -> {
                        templateResolver = webApplicationTemplateResolver();
                    }
                    default -> {
                        throw new RuntimeCamelException("cannot determine TemplateResolver for type " + resolver);
                    }
                }

                templateEngine = new TemplateEngine();
                templateEngine.setTemplateResolver(templateResolver);
            }

            return templateEngine;
        } finally {
            getInternalLock().unlock();
        }
    }

    /**
     * Gets the template engine that renders the given template with the configured resolver.
     */
    private TemplateEngine getTemplateEngine(String template) {
        getInternalLock().lock();
        try {
            if (templateEngine != null && defaultResolverTemplate != null && !defaultResolverTemplate.equals(template)) {
                // the DEFAULT resolver always returns the template it was created with
                templateEngine = null;
            }
            this.template = template;
            return getTemplateEngine();
        } finally {
            getInternalLock().unlock();
        }
    }

    /**
     * Gets the template engine that renders template text that Camel has loaded itself.
     */
    private TemplateEngine getTextTemplateEngine(String text) {
        if (customTemplateEngine || resolver == ThymeleafResolverType.STRING || resolver == ThymeleafResolverType.DEFAULT) {
            // these resolvers read the template name as the template text
            return getTemplateEngine(text);
        }
        getInternalLock().lock();
        try {
            if (textTemplateEngine == null) {
                this.template = text;
                TemplateEngine engine = new TemplateEngine();
                engine.setTemplateResolver(stringTemplateResolver());
                textTemplateEngine = engine;
            }
            return textTemplateEngine;
        } finally {
            getInternalLock().unlock();
        }
    }

    /**
     * To use the {@link TemplateEngine} otherwise a new engine is created
     */
    public void setTemplateEngine(TemplateEngine templateEngine) {
        getInternalLock().lock();
        try {
            this.templateEngine = templateEngine;
            this.customTemplateEngine = templateEngine != null;
            this.defaultResolverTemplate = null;
        } finally {
            getInternalLock().unlock();
        }
    }

    public void setJakartaServletWebApplication(JakartaServletWebApplication jakartaServletWebApplication) {
        this.jakartaServletWebApplication = jakartaServletWebApplication;
    }

    public void setTemplate(String template) {
        this.template = template;
    }

    @Override
    public void clearContentCache() {
        if (templateEngine != null) {
            templateEngine.clearTemplateCache();
        }
        if (textTemplateEngine != null) {
            textTemplateEngine.clearTemplateCache();
        }
    }

    public ThymeleafEndpoint findOrCreateEndpoint(String uri, String newResourceUri) {
        // build the new uri from the scheme, the new resource uri and the query, so that options
        // that contain the resource uri as text (such as prefix=templates/) are not changed as well
        String scheme = StringHelper.before(uri, ":");
        String query = StringHelper.after(uri, "?");
        String newUri = scheme + ":" + newResourceUri + (query != null ? "?" + query : "");
        log.debug("Getting endpoint with URI: {}", newUri);
        return getCamelContext().getEndpoint(newUri, ThymeleafEndpoint.class);
    }

    @Override
    protected void onExchange(Exchange exchange) throws Exception {
        String path = getResourceUri();
        ObjectHelper.notNull(path, "resourceUri");

        if (allowTemplateFromHeader) {
            String newResourceUri = exchange.getIn().getHeader(ThymeleafConstants.THYMELEAF_RESOURCE_URI, String.class);
            if (newResourceUri != null) {
                // remove the header so that it is not propagated in the exchange
                exchange.getIn().removeHeader(ThymeleafConstants.THYMELEAF_RESOURCE_URI);
                log.debug("{} set to {}, creating new endpoint to handle exchange",
                        ThymeleafConstants.THYMELEAF_RESOURCE_URI, newResourceUri);
                // the endpoint is shared in the endpoint registry (also with routes that use the same uri),
                // so it must not be stopped after use
                ThymeleafEndpoint newEndpoint = findOrCreateEndpoint(getEndpointUri(), newResourceUri);
                newEndpoint.onExchange(exchange);
                return;
            }
        }

        String template = null;
        if (allowTemplateFromHeader) {
            template = exchange.getIn().getHeader(ThymeleafConstants.THYMELEAF_TEMPLATE, String.class);
            // remove the header so that it is not propagated in the exchange
            exchange.getIn().removeHeader(ThymeleafConstants.THYMELEAF_TEMPLATE);
        }
        boolean loadedText = false;
        if (template == null) {
            template = path;
            if (!resolver.equals(ThymeleafResolverType.URL) && ResourceHelper.hasScheme(template)) {
                // favour to use Camel to load via resource loader
                template = loadTemplateText();
                loadedText = true;
            }
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> dataModel = exchange.getIn().getHeader(ThymeleafConstants.THYMELEAF_VARIABLE_MAP, Map.class);
        if (dataModel == null) {
            dataModel = ExchangeHelper.createVariableMap(exchange, isAllowContextMapAll());
        } else {
            ExchangeHelper.populateVariableMap(exchange, dataModel, isAllowContextMapAll());
            // remove the header so that it is not propagated in the exchange
            exchange.getIn().removeHeader(ThymeleafConstants.THYMELEAF_VARIABLE_MAP);
        }

        // let thymeleaf parse and generate the result
        TemplateEngine templateEngine = loadedText ? getTextTemplateEngine(template) : getTemplateEngine(template);
        Context context = new Context();
        context.setVariables(dataModel);
        String buffer = templateEngine.process(template, context);

        // store the result in the exchange body
        ExchangeHelper.setInOutBodyPatternAware(exchange, buffer);
    }

    private String loadTemplateText() throws IOException {
        if (ObjectHelper.isEmpty(encoding)) {
            return IOHelper.loadText(getResourceAsInputStream());
        }
        Charset charset = Charset.forName(encoding);
        try (InputStream is = getResourceAsInputStream();
             BufferedReader reader = IOHelper.buffered(new InputStreamReader(is, charset))) {
            // match IOHelper.loadText line-ending behavior so setting encoding does not change whitespace handling
            StringBuilder builder = new StringBuilder(2048);
            String line;
            while ((line = reader.readLine()) != null) {
                if (!builder.isEmpty()) {
                    builder.append("\n");
                }
                builder.append(line);
            }
            if (!builder.isEmpty()) {
                builder.append("\n");
            }
            return builder.toString();
        }
    }

    private ITemplateResolver classLoaderTemplateResolver() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        if (cacheable != null) {
            resolver.setCacheable(cacheable);
        }
        if (cacheTimeToLive != null) {
            resolver.setCacheTTLMs(cacheTimeToLive);
        }
        if (encoding != null) {
            resolver.setCharacterEncoding(encoding);
        }
        if (checkExistence != null) {
            resolver.setCheckExistence(checkExistence);
        }
        if (order != null) {
            resolver.setOrder(order);
        }
        if (prefix != null) {
            resolver.setPrefix(prefix);
        }
        if (suffix != null) {
            resolver.setSuffix(suffix);
        }
        if (templateMode != null) {
            resolver.setTemplateMode(templateMode);
        }
        if (template == null) {
            throw new RuntimeCamelException("template must be provided");
        }

        return resolver;
    }

    private ITemplateResolver defaultTemplateResolver() {
        DefaultTemplateResolver resolver = new DefaultTemplateResolver();
        if (checkExistence != null) {
            resolver.setCheckExistence(checkExistence);
        }
        if (order != null) {
            resolver.setOrder(order);
        }
        if (templateMode != null) {
            resolver.setTemplateMode(templateMode);
        }
        if (template == null) {
            throw new RuntimeCamelException("template must be provided");
        } else {
            resolver.setTemplate(template);
        }

        return resolver;
    }

    private ITemplateResolver fileTemplateResolver() {
        FileTemplateResolver resolver = new FileTemplateResolver();
        if (cacheable != null) {
            resolver.setCacheable(cacheable);
        }
        if (cacheTimeToLive != null) {
            resolver.setCacheTTLMs(cacheTimeToLive);
        }
        if (encoding != null) {
            resolver.setCharacterEncoding(encoding);
        }
        if (checkExistence != null) {
            resolver.setCheckExistence(checkExistence);
        }
        if (order != null) {
            resolver.setOrder(order);
        }
        if (prefix != null) {
            resolver.setPrefix(prefix);
        }
        if (suffix != null) {
            resolver.setSuffix(suffix);
        }
        if (templateMode != null) {
            resolver.setTemplateMode(templateMode);
        }
        if (template == null) {
            throw new RuntimeCamelException("template must be provided");
        }

        return resolver;
    }

    private ITemplateResolver stringTemplateResolver() {
        StringTemplateResolver resolver = new StringTemplateResolver();
        if (cacheable != null) {
            resolver.setCacheable(cacheable);
        }
        if (cacheTimeToLive != null) {
            resolver.setCacheTTLMs(cacheTimeToLive);
        }
        if (checkExistence != null) {
            resolver.setCheckExistence(checkExistence);
        }
        if (order != null) {
            resolver.setOrder(order);
        }
        if (templateMode != null) {
            resolver.setTemplateMode(templateMode);
        }
        if (template == null) {
            throw new RuntimeCamelException("template must be provided");
        }

        return resolver;
    }

    private ITemplateResolver urlTemplateResolver() {
        UrlTemplateResolver resolver = new UrlTemplateResolver();
        if (cacheable != null) {
            resolver.setCacheable(cacheable);
        }
        if (cacheTimeToLive != null) {
            resolver.setCacheTTLMs(cacheTimeToLive);
        }
        if (encoding != null) {
            resolver.setCharacterEncoding(encoding);
        }
        if (checkExistence != null) {
            resolver.setCheckExistence(checkExistence);
        }
        if (order != null) {
            resolver.setOrder(order);
        }
        if (prefix != null) {
            resolver.setPrefix(prefix);
        }
        if (suffix != null) {
            resolver.setSuffix(suffix);
        }
        if (templateMode != null) {
            resolver.setTemplateMode(templateMode);
        }
        if (template == null) {
            throw new RuntimeCamelException("template must be provided");
        }

        return resolver;
    }

    private ITemplateResolver webApplicationTemplateResolver() {
        WebApplicationTemplateResolver resolver = new WebApplicationTemplateResolver(jakartaServletWebApplication);

        if (cacheable != null) {
            resolver.setCacheable(cacheable);
        }
        if (cacheTimeToLive != null) {
            resolver.setCacheTTLMs(cacheTimeToLive);
        }
        if (encoding != null) {
            resolver.setCharacterEncoding(encoding);
        }
        if (checkExistence != null) {
            resolver.setCheckExistence(checkExistence);
        }
        if (order != null) {
            resolver.setOrder(order);
        }
        if (prefix != null) {
            resolver.setPrefix(prefix);
        }
        if (suffix != null) {
            resolver.setSuffix(suffix);
        }
        if (templateMode != null) {
            resolver.setTemplateMode(templateMode);
        }
        if (template == null) {
            throw new RuntimeCamelException("template must be provided");
        }

        return resolver;
    }

}
