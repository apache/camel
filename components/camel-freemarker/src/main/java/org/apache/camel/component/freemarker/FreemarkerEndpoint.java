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

import freemarker.template.Configuration;
import freemarker.template.Template;
import org.apache.camel.Category;
import org.apache.camel.Component;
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
import org.apache.camel.util.ObjectHelper;

/**
 * Render a FreeMarker template with the data of the message and use the text it writes as the new message body.
 */
@UriEndpoint(firstVersion = "2.10.0", scheme = "freemarker", title = "Freemarker", syntax = "freemarker:resourceUri",
             remote = false, producerOnly = true, category = { Category.TRANSFORMATION },
             headersClass = FreemarkerConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The template gets the body as body, as it is: text, or a Map, a List or a"
                                                + " POJO to read from; convert bytes or a stream to a String first, and no"
                                                + " body fails ${body} unless it is written ${body!}. The template is the"
                                                + " resource, or the CamelFreemarkerTemplate or CamelFreemarkerResourceUri"
                                                + " header with allowTemplateFromHeader=true, and never the body"),
           producerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String",
                                   description = "The text the template writes, also when it is JSON or XML: unmarshal it to"
                                                 + " read its fields. The headers are kept"))
public class FreemarkerEndpoint extends ResourceEndpoint {

    @UriParam(defaultValue = "false",
              description = "Whether the producer reads the CamelFreemarkerResourceUri, CamelFreemarkerTemplate and"
                            + " CamelFreemarkerDataModel headers. If false, the producer ignores all three headers. A template"
                            + " from a header can do all that FreeMarker allows, such as calling the methods of the objects in"
                            + " the data model and, with the default settings of FreeMarker, running commands with the ?new"
                            + " built-in, and the CamelFreemarkerResourceUri header can name any resource, such as a file or an"
                            + " http URL. Enable it only when the route sets these headers, not a message sender.")
    private boolean allowTemplateFromHeader;
    @UriParam(description = "The name of the character encoding (charset) that FreeMarker uses to read the template of"
                            + " resourceUri, for example UTF-8. If not set, FreeMarker uses the default encoding of the"
                            + " Configuration, which is the default charset of the JVM unless set otherwise. Only used for a"
                            + " resourceUri without a scheme: the producer reads a resourceUri with a scheme, such as classpath:"
                            + " or file:, with the default charset of the JVM. Not used for the CamelFreemarkerTemplate header,"
                            + " which is already text.")
    private String encoding;
    @UriParam(description = "The number of seconds after which FreeMarker checks again whether a cached template changed, and"
                            + " reloads it if so (the template update delay of the Configuration). 0 or less keeps the delay of"
                            + " the Configuration, which is 5 seconds unless set otherwise. Only used when contentCache is true,"
                            + " and only for a resourceUri without a scheme: the producer reads a resourceUri with a scheme,"
                            + " such as classpath: or file:, once and does not check it for changes. Not applied to a"
                            + " Configuration that the configuration option of the endpoint sets.")
    private int templateUpdateDelay;
    @UriParam(description = "The freemarker.template.Configuration that the endpoint uses, in place of the copy of the"
                            + " Configuration of the component. FreeMarker uses it as it is: the templateUpdateDelay and"
                            + " localizedLookup options, and the template cache that contentCache=false turns off, are not"
                            + " applied to it.")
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

    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public String getEncoding() {
        return encoding;
    }

    public int getTemplateUpdateDelay() {
        return templateUpdateDelay;
    }

    public void setTemplateUpdateDelay(int templateUpdateDelay) {
        this.templateUpdateDelay = templateUpdateDelay;
    }

    public Configuration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(Configuration configuration) {
        this.configuration = configuration;
    }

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

        if (allowTemplateFromHeader) {
            String newResourceUri = exchange.getIn().getHeader(FreemarkerConstants.FREEMARKER_RESOURCE_URI, String.class);
            if (newResourceUri != null) {
                exchange.getIn().removeHeader(FreemarkerConstants.FREEMARKER_RESOURCE_URI);

                log.debug("{} set to {} creating new endpoint to handle exchange", FreemarkerConstants.FREEMARKER_RESOURCE_URI,
                        newResourceUri);
                FreemarkerEndpoint newEndpoint = findOrCreateEndpoint(getEndpointUri(), newResourceUri);
                newEndpoint.onExchange(exchange);
                return;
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
            reader = new InputStreamReader(getResourceAsInputStream());
        }

        if (reader != null) {
            log.debug("Freemarker is evaluating template read from header {} using context: {}",
                    FreemarkerConstants.FREEMARKER_TEMPLATE, dataModel);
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
        template.process(dataModel, buffer);
        buffer.flush();

        // now lets store the result
        ExchangeHelper.setInOutBodyPatternAware(exchange, buffer.toString());
    }
}
