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
package org.apache.camel.component.rest;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.*;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.HeaderFilterStrategyComponent;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;

/**
 * Rest component.
 */
@Component("rest")
@Metadata(label = "verifiers", enums = "parameters,connectivity")
public class RestComponent extends HeaderFilterStrategyComponent {

    public static final String DEFAULT_REST_CONFIGURATION_ID = "rest-configuration";

    @Metadata(label = "consumer",
              description = "The name of the Camel component that runs the REST services, such as platform-http, servlet"
                            + " or jetty. The consumerComponentName option of an endpoint replaces it. If neither is set,"
                            + " the component of the rest configuration is used.")
    private String consumerComponentName;
    @Metadata(label = "producer",
              description = "The name of the Camel component that sends the HTTP requests, such as http or vertx-http. The"
                            + " producerComponentName option of an endpoint replaces it. If neither is set, the"
                            + " producerComponent of the rest configuration is used.")
    private String producerComponentName;
    @Metadata(label = "producer",
              description = "The location of the OpenAPI document (JSON or YAML) of the REST service to call: a file, an"
                            + " http or https URL, or a classpath resource. The apiDoc option of an endpoint replaces it. If"
                            + " neither is set, the producerApiDoc of the rest configuration is used.")
    private String apiDoc;
    @Metadata(label = "producer",
              description = "The scheme, host and port of the REST service to call, with an optional base path, such as"
                            + " http://myserver:8080/foo. The host option of an endpoint replaces it. If neither is set, the"
                            + " host and port of the rest configuration are used.")
    private String host;

    public RestComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        String cname = getAndRemoveParameter(parameters, "consumerComponentName", String.class, consumerComponentName);
        String pname = getAndRemoveParameter(parameters, "producerComponentName", String.class, producerComponentName);

        RestEndpoint answer = new RestEndpoint(uri, this);
        answer.setConsumerComponentName(cname);
        answer.setProducerComponentName(pname);
        answer.setApiDoc(apiDoc);

        RestConfiguration config = CamelContextHelper.getRestConfiguration(getCamelContext(), cname, pname);

        // if no explicit host was given, then fallback and use default configured host
        String h = getAndRemoveOrResolveReferenceParameter(parameters, "host", String.class, host);
        if (h == null) {
            h = config.getHost();
            int port = config.getPort();
            // is there a custom port number (only when a host is configured, as a port alone is no host)
            if (ObjectHelper.isNotEmpty(h) && port > 0 && port != 80 && port != 443) {
                h += ":" + port;
            }
        }
        // host must start with http:// or https://
        if (ObjectHelper.isNotEmpty(h) && !(h.startsWith("http://") || h.startsWith("https://"))) {
            h = "http://" + h;
        }
        answer.setHost(h);

        // custom header filter strategy
        if (getHeaderFilterStrategy() != null) {
            parameters.put("headerFilterStrategy", getHeaderFilterStrategy());
        }

        setProperties(answer, parameters);
        if (!parameters.isEmpty()) {
            // use only what remains and at this point parameters that have been used have been removed
            // without overwriting any query parameters set via queryParameters endpoint option.
            // the options of the producer component are not query parameters: they are left out here when the
            // producer component is configured (endpoint, component or rest configuration), and else when the
            // producer is created, as then the producer component is known
            String producer = pname != null ? pname : config.getProducerComponent();
            answer.initUriQueryParameters(new LinkedHashMap<>(parameters), producer);
        }

        answer.setParameters(parameters);

        if (!remaining.contains(":")) {
            throw new IllegalArgumentException(
                    "Invalid syntax. Must be rest:method:path[:uriTemplate] where uriTemplate is optional");
        }

        String method = StringHelper.before(remaining, ":");
        String s = StringHelper.after(remaining, ":");

        String path;
        String uriTemplate;
        if (s != null && s.contains(":")) {
            path = StringHelper.before(s, ":");
            uriTemplate = StringHelper.after(s, ":");
        } else {
            path = s;
            uriTemplate = null;
        }

        // remove trailing slashes
        path = FileUtil.stripTrailingSeparator(path);
        uriTemplate = FileUtil.stripTrailingSeparator(uriTemplate);

        answer.setMethod(method);
        answer.setPath(path);
        answer.setUriTemplate(uriTemplate);

        // if no explicit component name was given, then fallback and use default configured component name
        if (answer.getProducerComponentName() == null) {
            String name = config.getProducerComponent();
            answer.setProducerComponentName(name);
        }
        if (answer.getConsumerComponentName() == null) {
            String name = config.getComponent();
            answer.setConsumerComponentName(name);
        }
        // if no explicit producer api was given, then fallback and use default configured
        if (answer.getApiDoc() == null) {
            answer.setApiDoc(config.getProducerApiDoc());
        }

        return answer;
    }

    public String getConsumerComponentName() {
        return consumerComponentName;
    }

    /**
     * The name of the Camel component that runs the REST services, such as platform-http, servlet or jetty. The
     * consumerComponentName option of an endpoint replaces it. If neither is set, the component of the rest
     * configuration is used.
     */
    public void setConsumerComponentName(String consumerComponentName) {
        this.consumerComponentName = consumerComponentName;
    }

    public String getProducerComponentName() {
        return producerComponentName;
    }

    /**
     * The name of the Camel component that sends the HTTP requests, such as http or vertx-http. The
     * producerComponentName option of an endpoint replaces it. If neither is set, the producerComponent of the rest
     * configuration is used.
     */
    public void setProducerComponentName(String producerComponentName) {
        this.producerComponentName = producerComponentName;
    }

    public String getApiDoc() {
        return apiDoc;
    }

    /**
     * The location of the OpenAPI document (JSON or YAML) of the REST service to call: a file, an http or https URL, or
     * a classpath resource. The apiDoc option of an endpoint replaces it. If neither is set, the producerApiDoc of the
     * rest configuration is used.
     */
    public void setApiDoc(String apiDoc) {
        this.apiDoc = apiDoc;
    }

    public String getHost() {
        return host;
    }

    /**
     * The scheme, host and port of the REST service to call, with an optional base path, such as
     * http://myserver:8080/foo. The host option of an endpoint replaces it. If neither is set, the host and port of the
     * rest configuration are used.
     */
    public void setHost(String host) {
        this.host = host;
    }

}
