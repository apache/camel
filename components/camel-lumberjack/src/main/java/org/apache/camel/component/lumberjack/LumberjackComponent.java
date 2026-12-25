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
package org.apache.camel.component.lumberjack;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.jsse.SSLContextParameters;

/**
 * The class is the Camel component for the Lumberjack server
 */
@Component("lumberjack")
public class LumberjackComponent extends DefaultComponent implements SSLContextParametersAware {
    static final int DEFAULT_PORT = 5044;

    @Metadata(label = "security",
              description = "The SSL configuration to accept the connections of the Lumberjack clients over TLS: the"
                            + " key store with the server certificate and, to require client certificates, the trust store"
                            + " and the clientAuthentication of the server parameters. It applies"
                            + " to the endpoints that do not set their own sslContextParameters, unless"
                            + " useGlobalSslContextParameters is enabled and the CamelContext has a global SSL"
                            + " configuration, which then takes precedence.")
    private SSLContextParameters sslContextParameters;
    @Metadata(label = "security", defaultValue = "false",
              description = "Whether to use the global SSL configuration of the CamelContext for the endpoints that do"
                            + " not set their own sslContextParameters. When the CamelContext has a global SSL"
                            + " configuration, it takes precedence over the sslContextParameters of this component.")
    private boolean useGlobalSslContextParameters;

    public LumberjackComponent() {
        this(LumberjackEndpoint.class);
    }

    protected LumberjackComponent(Class<? extends LumberjackEndpoint> endpointClass) {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        // Extract host and port; an IPv6 address literal is enclosed in brackets, such as [::1]:5044
        String host;
        String portText = null;
        if (remaining.startsWith("[")) {
            int end = remaining.indexOf(']');
            if (end < 0) {
                throw new IllegalArgumentException(
                        "Invalid Lumberjack endpoint " + uri + ": the IPv6 address has no closing bracket");
            }
            host = remaining.substring(1, end);
            String rest = remaining.substring(end + 1);
            if (rest.startsWith(":")) {
                portText = rest.substring(1);
            } else if (!rest.isEmpty()) {
                throw new IllegalArgumentException(
                        "Invalid Lumberjack endpoint " + uri + ": expected a colon and the port after the IPv6 address");
            }
        } else {
            int separatorIndex = remaining.indexOf(':');
            if (separatorIndex >= 0) {
                host = remaining.substring(0, separatorIndex);
                portText = remaining.substring(separatorIndex + 1);
            } else {
                host = remaining;
            }
        }
        int port = DEFAULT_PORT;
        if (portText != null) {
            try {
                port = Integer.parseInt(portText);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid Lumberjack endpoint " + uri + ": the port " + portText + " is not a number"
                                                   + " (enclose an IPv6 address in brackets, such as [::1]:5044)",
                        e);
            }
        }

        // Create the endpoint
        LumberjackEndpoint answer = new LumberjackEndpoint(uri, this, host, port);
        setProperties(answer, parameters);

        if (answer.getSslContextParameters() == null) {
            answer.setSslContextParameters(retrieveGlobalSslContextParameters());
        }

        return answer;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL configuration to accept the connections of the Lumberjack clients over TLS: the key store with the server
     * certificate and, to require client certificates, the trust store and the clientAuthentication of the server
     * parameters. It applies to the endpoints that do not set their own sslContextParameters, unless
     * useGlobalSslContextParameters is enabled and the CamelContext has a global SSL configuration, which then takes
     * precedence.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Whether to use the global SSL configuration of the CamelContext for the endpoints that do not set their own
     * sslContextParameters. When the CamelContext has a global SSL configuration, it takes precedence over the
     * sslContextParameters of this component.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

}
