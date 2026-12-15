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
package org.apache.camel.component.servlet;

import java.net.URI;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Processor;
import org.apache.camel.http.common.DefaultHttpRegistry;
import org.apache.camel.http.common.HttpBinding;
import org.apache.camel.http.common.HttpCommonComponent;
import org.apache.camel.http.common.HttpConsumer;
import org.apache.camel.http.common.HttpRegistry;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RestApiConsumerFactory;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.RestConsumerFactory;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.RestComponentHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.UnsafeUriCharactersEncoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component("servlet")
public class ServletComponent extends HttpCommonComponent implements RestConsumerFactory, RestApiConsumerFactory {

    private static final Logger LOG = LoggerFactory.getLogger(ServletComponent.class);

    @Metadata(label = "consumer", defaultValue = "CamelServlet",
              description = "The default servletName of the endpoints: the name of the CamelHttpTransportServlet that"
                            + " receives the requests of the consumers, as its servlet name in the servlet container, such"
                            + " as the servlet-name in web.xml.")
    private String servletName = "CamelServlet";
    @Metadata(label = "consumer,advanced",
              description = "A custom org.apache.camel.http.common.HttpRegistry that connects the consumers to the"
                            + " CamelHttpTransportServlet instances. When not set, each consumer registers in the shared"
                            + " registry of its servletName, where the CamelHttpTransportServlet of that name registers"
                            + " itself.")
    private HttpRegistry httpRegistry;
    @Metadata(label = "consumer,advanced",
              description = "Whether to bind the parts of a multipart/form-data request as attachments on the Camel message, keyed"
                            + " by the part (form field) name and with the part headers as attachment headers. The parts are read with"
                            + " HttpServletRequest.getParts(), which the Servlet API allows only for a servlet with a multipart"
                            + " configuration (@MultipartConfig, or multipart-config in web.xml), so configure one for the"
                            + " CamelHttpTransportServlet. Enabling it turns on disableStreamCache; an explicit disableStreamCache=false"
                            + " fails the endpoint creation."
                            + " This is the default of the endpoints, also of the Rest DSL consumers.")
    private boolean attachmentMultipartBinding;
    @Metadata(label = "consumer,advanced",
              description = "The accepted extensions of uploaded file names, without the dot and separated by comma, such as txt,xml."
                            + " A file part of a multipart request with another extension is not bound as an attachment (see"
                            + " attachmentMultipartBinding). The extension is all after the first dot of the submitted file name"
                            + " (tar.gz for report.tar.gz) and is compared ignoring case. When not set, or set to *, every file is"
                            + " accepted."
                            + " This is the default of the endpoints, also of the Rest DSL consumers.")
    private String fileNameExtWhitelist;

    public ServletComponent() {
    }

    public ServletComponent(Class<? extends ServletEndpoint> endpointClass) {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        // must extract well known parameters before we create the endpoint
        Boolean throwExceptionOnFailure = getAndRemoveParameter(parameters, "throwExceptionOnFailure", Boolean.class);
        Boolean transferException = getAndRemoveParameter(parameters, "transferException", Boolean.class);
        boolean muteException = getAndRemoveParameter(parameters, "muteException", boolean.class, isMuteException());
        Boolean bridgeEndpoint = getAndRemoveParameter(parameters, "bridgeEndpoint", Boolean.class);
        HttpBinding binding = resolveAndRemoveReferenceParameter(parameters, "httpBinding", HttpBinding.class);
        Boolean matchOnUriPrefix = getAndRemoveParameter(parameters, "matchOnUriPrefix", Boolean.class);
        String filteredServletName = getAndRemoveParameter(parameters, "servletName", String.class, getServletName());
        String httpMethodRestrict = getAndRemoveParameter(parameters, "httpMethodRestrict", String.class);
        HeaderFilterStrategy headerFilterStrategy
                = resolveAndRemoveReferenceParameter(parameters, "headerFilterStrategy", HeaderFilterStrategy.class);
        Boolean async = getAndRemoveParameter(parameters, "async", Boolean.class);
        Boolean filteredAttachmentMultipartBinding
                = getAndRemoveParameter(parameters, "attachmentMultipartBinding", Boolean.class);
        Boolean disableStreamCache = getAndRemoveParameter(parameters, "disableStreamCache", Boolean.class);

        if (lenientContextPath()) {
            // the uri must have a leading slash for the context-path matching to work with servlet, and it can be something people
            // forget to add and then the servlet consumer cannot match the context-path as would have been expected
            String scheme = StringHelper.before(uri, ":");
            String after = StringHelper.after(uri, ":");
            // rebuild uri to have exactly one leading slash
            while (after.startsWith("/")) {
                after = after.substring(1);
            }
            after = "/" + after;
            uri = scheme + ":" + after;
        }

        // restructure uri to be based on the parameters left as we dont want to include the Camel internal options
        URI httpUri = URISupport.createRemainingURI(new URI(UnsafeUriCharactersEncoder.encodeHttpURI(uri)), parameters);

        ServletEndpoint endpoint = createServletEndpoint(uri, this, httpUri);
        endpoint.setServletName(filteredServletName);
        endpoint.setFileNameExtWhitelist(fileNameExtWhitelist);
        if (async != null) {
            endpoint.setAsync(async);
        }
        if (headerFilterStrategy != null) {
            endpoint.setHeaderFilterStrategy(headerFilterStrategy);
        } else {
            setEndpointHeaderFilterStrategy(endpoint);
        }

        // prefer to use endpoint configured over component configured
        if (binding == null) {
            // fallback to component configured
            binding = getHttpBinding();
        }
        if (binding != null) {
            endpoint.setHttpBinding(binding);
        }
        // should we use an exception for failed error codes?
        if (throwExceptionOnFailure != null) {
            endpoint.setThrowExceptionOnFailure(throwExceptionOnFailure);
        }
        // should we transfer exception as serialized object
        if (transferException != null) {
            endpoint.setTransferException(transferException);
        }
        endpoint.setMuteException(muteException);
        if (bridgeEndpoint != null) {
            endpoint.setBridgeEndpoint(bridgeEndpoint);
        }
        if (matchOnUriPrefix != null) {
            endpoint.setMatchOnUriPrefix(matchOnUriPrefix);
        }
        if (httpMethodRestrict != null) {
            endpoint.setHttpMethodRestrict(httpMethodRestrict);
        }
        if (filteredAttachmentMultipartBinding != null) {
            endpoint.setAttachmentMultipartBinding(filteredAttachmentMultipartBinding);
        } else {
            endpoint.setAttachmentMultipartBinding(isAttachmentMultipartBinding());
        }
        if (disableStreamCache != null) {
            endpoint.setDisableStreamCache(disableStreamCache);
        }

        // turn off stream caching if in attachment mode
        if (endpoint.isAttachmentMultipartBinding()) {
            if (disableStreamCache == null) {
                // disableStreamCache not explicit configured so we can automatic change it
                LOG.info("Disabling stream caching as attachmentMultipartBinding is enabled");
                endpoint.setDisableStreamCache(true);
            } else if (!disableStreamCache) {
                throw new IllegalArgumentException(
                        "The options attachmentMultipartBinding=true and disableStreamCache=false cannot work together."
                                                   + " Remove disableStreamCache to use AttachmentMultipartBinding");
            }
        }

        setProperties(endpoint, parameters);
        return endpoint;
    }

    /**
     * Whether defining the context-path is lenient and do not require an exact leading slash.
     */
    protected boolean lenientContextPath() {
        return true;
    }

    /**
     * Strategy to create the servlet endpoint.
     */
    protected ServletEndpoint createServletEndpoint(String endpointUri, ServletComponent component, URI httpUri)
            throws Exception {
        return new ServletEndpoint(endpointUri, component, httpUri);
    }

    @Override
    public void connect(HttpConsumer consumer) throws Exception {
        ServletConsumer sc = (ServletConsumer) consumer;
        String name = sc.getEndpoint().getServletName();
        HttpRegistry registry = httpRegistry;
        if (registry == null) {
            registry = DefaultHttpRegistry.getHttpRegistry(name);
        }
        registry.register(consumer);
    }

    @Override
    public void disconnect(HttpConsumer consumer) throws Exception {
        ServletConsumer sc = (ServletConsumer) consumer;
        String name = sc.getEndpoint().getServletName();
        HttpRegistry registry = httpRegistry;
        if (registry == null) {
            registry = DefaultHttpRegistry.getHttpRegistry(name);
        }
        registry.unregister(consumer);
    }

    public String getServletName() {
        return servletName;
    }

    /**
     * The default servletName of the endpoints: the name of the CamelHttpTransportServlet that receives the requests of
     * the consumers, as its servlet name in the servlet container, such as the servlet-name in web.xml.
     */
    public void setServletName(String servletName) {
        this.servletName = servletName;
    }

    public HttpRegistry getHttpRegistry() {
        return httpRegistry;
    }

    /**
     * A custom org.apache.camel.http.common.HttpRegistry that connects the consumers to the CamelHttpTransportServlet
     * instances. When not set, each consumer registers in the shared registry of its servletName, where the
     * CamelHttpTransportServlet of that name registers itself.
     */
    public void setHttpRegistry(HttpRegistry httpRegistry) {
        this.httpRegistry = httpRegistry;
    }

    public boolean isAttachmentMultipartBinding() {
        return attachmentMultipartBinding;
    }

    /**
     * Whether to bind the parts of a multipart/form-data request as attachments on the Camel message, keyed by the part
     * (form field) name and with the part headers as attachment headers. The parts are read with
     * HttpServletRequest.getParts(), which the Servlet API allows only for a servlet with a multipart configuration
     * (@MultipartConfig, or multipart-config in web.xml), so configure one for the CamelHttpTransportServlet. Enabling
     * it turns on disableStreamCache; an explicit disableStreamCache=false fails the endpoint creation. This is the
     * default of the endpoints, also of the Rest DSL consumers.
     */
    public void setAttachmentMultipartBinding(boolean attachmentMultipartBinding) {
        this.attachmentMultipartBinding = attachmentMultipartBinding;
    }

    public String getFileNameExtWhitelist() {
        return fileNameExtWhitelist;
    }

    /**
     * The accepted extensions of uploaded file names, without the dot and separated by comma, such as txt,xml. A file
     * part of a multipart request with another extension is not bound as an attachment (see
     * attachmentMultipartBinding). The extension is all after the first dot of the submitted file name (tar.gz for
     * report.tar.gz) and is compared ignoring case. When not set, or set to *, every file is accepted. This is the
     * default of the endpoints, also of the Rest DSL consumers.
     */
    public void setFileNameExtWhitelist(String fileNameExtWhitelist) {
        this.fileNameExtWhitelist = fileNameExtWhitelist;
    }

    @Override
    public Consumer createConsumer(
            CamelContext camelContext, Processor processor, String verb, String basePath, String uriTemplate,
            String consumes, String produces, RestConfiguration configuration, Map<String, Object> parameters)
            throws Exception {
        return doCreateConsumer(camelContext, processor, verb, basePath, uriTemplate, configuration,
                parameters, false);
    }

    @Override
    public Consumer createApiConsumer(
            CamelContext camelContext, Processor processor, String contextPath,
            RestConfiguration configuration, Map<String, Object> parameters)
            throws Exception {
        // reuse the createConsumer method we already have. The api need to use GET and match on uri prefix
        return doCreateConsumer(camelContext, processor, "GET", contextPath, null, configuration, parameters, true);
    }

    Consumer doCreateConsumer(
            CamelContext camelContext, Processor processor, String verb, String basePath, String uriTemplate,
            RestConfiguration configuration, Map<String, Object> parameters, boolean api)
            throws Exception {

        String path = basePath;
        if (uriTemplate != null) {
            // make sure to avoid double slashes
            if (uriTemplate.startsWith("/")) {
                path = path + uriTemplate;
            } else {
                path = path + "/" + uriTemplate;
            }
        }
        path = FileUtil.stripLeadingSeparator(path);

        // if no explicit port/host configured, then use port from rest configuration
        RestConfiguration config = configuration;
        if (config == null) {
            config = CamelContextHelper.getRestConfiguration(getCamelContext(), "servlet");
        }

        Map<String, Object> map = RestComponentHelper.initRestEndpointProperties("servlet", config);
        boolean cors = config.isEnableCORS();
        if (cors) {
            // allow HTTP Options as we want to handle CORS in rest-dsl
            map.put("optionsEnabled", "true");
        }

        if (api) {
            map.put("matchOnUriPrefix", "true");
        }

        RestComponentHelper.addHttpRestrictParam(map, verb, cors);

        String url = RestComponentHelper.createRestConsumerUrl("servlet", path, map);

        ServletEndpoint endpoint = (ServletEndpoint) camelContext.getEndpoint(url, parameters);

        // use the rest binding, if not using a custom http binding on the endpoint, or a rest binding on the component
        // (a binding that is not a rest binding does not map the path placeholders to headers)
        if (!map.containsKey("httpBinding") && !(getHttpBinding() instanceof ServletRestHttpBinding)) {
            ServletRestHttpBinding binding = new ServletRestHttpBinding();
            binding.setAttachmentMultipartBinding(endpoint.isAttachmentMultipartBinding());
            binding.setFileNameExtWhitelist(endpoint.getFileNameExtWhitelist());
            binding.setHeaderFilterStrategy(endpoint.getHeaderFilterStrategy());
            binding.setTransferException(endpoint.isTransferException());
            binding.setMuteException(endpoint.isMuteException());
            binding.setLogException(endpoint.isLogException());
            // allowJavaSerializedObject is not copied on purpose: Rest DSL consumers deserialize an
            // application/x-java-serialized-object request only with transferException=true, where this filter applies
            binding.setDeserializationFilter(getDeserializationFilter());
            binding.setEagerCheckContentAvailable(endpoint.isEagerCheckContentAvailable());
            binding.setMapHttpMessageBody(endpoint.isMapHttpMessageBody());
            binding.setMapHttpMessageHeaders(endpoint.isMapHttpMessageHeaders());
            binding.setMapHttpMessageFormUrlEncodedBody(endpoint.isMapHttpMessageFormUrlEncodedBody());
            endpoint.setHttpBinding(binding);
        }

        // configure consumer properties
        Consumer consumer = endpoint.createConsumer(processor);
        if (config.getConsumerProperties() != null && !config.getConsumerProperties().isEmpty()) {
            setProperties(camelContext, consumer, config.getConsumerProperties());
        }

        return consumer;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        try {
            RestConfiguration config = CamelContextHelper.getRestConfiguration(getCamelContext(), "servlet");

            // configure additional options on servlet configuration
            if (config.getComponentProperties() != null && !config.getComponentProperties().isEmpty()) {
                setProperties(this, config.getComponentProperties());
            }
        } catch (IllegalArgumentException e) {
            // if there's a mismatch between the component and the rest-configuration,
            // then getRestConfiguration throws IllegalArgumentException which can be
            // safely ignored as it means there's no special conf for this component.
        }
    }
}
