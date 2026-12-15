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
import java.net.URISyntaxException;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.http.base.OAuthHttpSecuritySupport;
import org.apache.camel.http.base.OAuthProfileAwareHttpEndpoint;
import org.apache.camel.http.common.DefaultHttpBinding;
import org.apache.camel.http.common.HttpBinding;
import org.apache.camel.http.common.HttpCommonEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;

/**
 * Receive HTTP requests through a CamelHttpTransportServlet that runs in a Jakarta Servlet container, and reply to
 * them.
 */
@UriEndpoint(firstVersion = "2.0.0", scheme = "servlet", extendsScheme = "http", title = "Servlet",
             syntax = "servlet:contextPath", consumerOnly = true, category = { Category.HTTP },
             headersClass = ServletConstants.class)
@Metadata(excludeProperties = "httpUri", annotations = {
        "protocol=http",
})
@BodyTypes(consumerOut = @BodyType(value = { Carrier.STREAM, Carrier.NULL }, dependsOn = { "transferException", "httpBinding" },
                                   description = "The request body as a stream cache, which can be read again (the raw stream,"
                                                 + " read once, with disableStreamCache); an empty one for a GET, null with"
                                                 + " Content-Length 0 or eagerCheckContentAvailable. The fields of a form are"
                                                 + " also headers; a multipart request is the raw multipart payload, or with"
                                                 + " attachmentMultipartBinding an empty body and its parts as attachments"),
           consumerReply = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                     description = "The response body: text, bytes, a stream or a file. A Map, a List or a POJO"
                                                   + " is sent as an empty body (as its toString with chunked=false): marshal"
                                                   + " it first"))
public class ServletEndpoint extends HttpCommonEndpoint implements OAuthProfileAwareHttpEndpoint {

    private HttpBinding binding;
    private OAuthHttpSecuritySupport oauthHttpSecurity;

    @UriPath(label = "consumer",
             description = "The path that this consumer serves, relative to the URL mapping of the"
                           + " CamelHttpTransportServlet: it is matched against the path info of the request"
                           + " (HttpServletRequest.getPathInfo()), the part of the request path after the web application"
                           + " context path and the servlet path. A missing leading slash is added.")
    @Metadata(required = true)
    private String contextPath;
    @UriParam(label = "consumer", defaultValue = "CamelServlet",
              description = "The name of the CamelHttpTransportServlet that receives the requests of this consumer: its"
                            + " servlet name in the servlet container, such as the servlet-name in web.xml.")
    private String servletName;
    @UriParam(label = "consumer,advanced",
              description = "Whether to bind the parts of a multipart/form-data request as attachments on the Camel message, keyed"
                            + " by the part (form field) name and with the part headers as attachment headers. The parts are read with"
                            + " HttpServletRequest.getParts(), which the Servlet API allows only for a servlet with a multipart"
                            + " configuration (@MultipartConfig, or multipart-config in web.xml), so configure one for the"
                            + " CamelHttpTransportServlet. Enabling it turns on disableStreamCache; an explicit disableStreamCache=false"
                            + " fails the endpoint creation.")
    private boolean attachmentMultipartBinding;
    @UriParam(label = "consumer,advanced",
              description = "The accepted extensions of uploaded file names, without the dot and separated by comma, such as txt,xml."
                            + " A file part of a multipart request with another extension is not bound as an attachment (see"
                            + " attachmentMultipartBinding). The extension is all after the first dot of the submitted file name"
                            + " (tar.gz for report.tar.gz) and is compared ignoring case. When not set, or set to *, every file is"
                            + " accepted.")
    private String fileNameExtWhitelist;
    @UriParam(label = "consumer,security", displayName = "OAuth Profile",
              description = "OAuth profile name for validating incoming Authorization: Bearer tokens. "
                            + "When set, the request is authenticated before the route is processed. "
                            + "This requires an OAuthTokenValidationFactory; camel-oauth provides the default implementation. "
                            + "This is Camel endpoint-level validation and does not replace servlet container or framework security.")
    private String oauthProfile;

    public ServletEndpoint() {
    }

    public ServletEndpoint(String endPointURI, ServletComponent component, URI httpUri) throws URISyntaxException {
        super(endPointURI, component, httpUri);
        this.contextPath = httpUri.getPath();
    }

    @Override
    public ServletComponent getComponent() {
        return (ServletComponent) super.getComponent();
    }

    @Override
    public HttpBinding getHttpBinding() {
        // make sure we include servlet variant of the http binding
        if (this.binding == null) {
            // is attachment binding enabled?
            if (isAttachmentMultipartBinding()) {
                this.binding = new AttachmentHttpBinding();
            } else {
                this.binding = new DefaultHttpBinding();
            }
            this.binding.setFileNameExtWhitelist(getFileNameExtWhitelist());
            this.binding.setTransferException(isTransferException());
            this.binding.setMuteException(isMuteException());
            this.binding.setLogException(isLogException());
            if (getComponent() != null) {
                this.binding.setAllowJavaSerializedObject(getComponent().isAllowJavaSerializedObject());
                this.binding.setDeserializationFilter(getComponent().getDeserializationFilter());
            }
            this.binding.setHeaderFilterStrategy(getHeaderFilterStrategy());
            this.binding.setEagerCheckContentAvailable(isEagerCheckContentAvailable());
            this.binding.setMapHttpMessageBody(isMapHttpMessageBody());
            this.binding.setMapHttpMessageHeaders(isMapHttpMessageHeaders());
            this.binding.setMapHttpMessageFormUrlEncodedBody(isMapHttpMessageFormUrlEncodedBody());
        }
        return this.binding;
    }

    @Override
    public void setHttpBinding(HttpBinding binding) {
        super.setHttpBinding(binding);
        this.binding = binding;
    }

    public String getContextPath() {
        return contextPath;
    }

    /**
     * The path that this consumer serves, relative to the URL mapping of the CamelHttpTransportServlet: it is matched
     * against the path info of the request (HttpServletRequest.getPathInfo()), the part of the request path after the
     * web application context path and the servlet path. A missing leading slash is added.
     */
    public void setContextPath(String contextPath) {
        this.contextPath = contextPath;
    }

    /**
     * The name of the CamelHttpTransportServlet that receives the requests of this consumer: its servlet name in the
     * servlet container, such as the servlet-name in web.xml.
     */
    public void setServletName(String name) {
        servletName = name;
    }

    public String getServletName() {
        return servletName;
    }

    public boolean isAttachmentMultipartBinding() {
        return attachmentMultipartBinding;
    }

    /**
     * Whether to bind the parts of a multipart/form-data request as attachments on the Camel message, keyed by the part
     * (form field) name and with the part headers as attachment headers. The parts are read with
     * HttpServletRequest.getParts(), which the Servlet API allows only for a servlet with a multipart configuration
     * (@MultipartConfig, or multipart-config in web.xml), so configure one for the CamelHttpTransportServlet. Enabling
     * it turns on disableStreamCache; an explicit disableStreamCache=false fails the endpoint creation.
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
     * report.tar.gz) and is compared ignoring case. When not set, or set to *, every file is accepted.
     */
    public void setFileNameExtWhitelist(String fileNameExtWhitelist) {
        this.fileNameExtWhitelist = fileNameExtWhitelist;
    }

    @Override
    public String getOauthProfile() {
        return oauthProfile;
    }

    /**
     * OAuth profile name for validating incoming Authorization: Bearer tokens. When set, the request is authenticated
     * before the route is processed. This requires an OAuthTokenValidationFactory; camel-oauth provides the default
     * implementation. This is Camel endpoint-level validation and does not replace servlet container or framework
     * security.
     */
    public void setOauthProfile(String oauthProfile) {
        this.oauthProfile = oauthProfile;
    }

    @Override
    public OAuthHttpSecuritySupport getOauthHttpSecurity() {
        return oauthHttpSecurity;
    }

    @Override
    public Producer createProducer() throws Exception {
        throw new UnsupportedOperationException(
                "You cannot create producer with servlet endpoint, please consider to use http endpoint.");
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        ServletConsumer answer = new ServletConsumer(this, processor);
        configureConsumer(answer);
        return answer;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        oauthHttpSecurity = OAuthHttpSecuritySupport.create(getCamelContext(), oauthProfile);
    }

    @Override
    public boolean isLenientProperties() {
        // in contrast to the HttpEndpoint, the ServletEndpoint knows about all it's options on the passed URI
        return false;
    }

}
