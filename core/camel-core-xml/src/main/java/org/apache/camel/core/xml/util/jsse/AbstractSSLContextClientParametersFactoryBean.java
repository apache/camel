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
package org.apache.camel.core.xml.util.jsse;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.CamelContextAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.jsse.SSLContextClientParameters;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlTransient
public abstract class AbstractSSLContextClientParametersFactoryBean
        extends AbstractBaseSSLContextParametersFactoryBean<SSLContextClientParameters> {

    @XmlElement(name = "sniHostNames")
    private SNIHostNamesDefinition sniHostNamesDefinition;

    @XmlAttribute
    @Metadata(description = "The endpoint identification algorithm, such as HTTPS or LDAPS, that client sockets use to"
                            + " check that the certificate of the server matches the host they connect to (host name"
                            + " verification). Unset by default, in which case the TLS layer does not check the host"
                            + " name; components such as camel-http may still verify it on their own. Connecting to an"
                            + " IP address fails the handshake unless the certificate lists that address.")
    private String endpointIdentificationAlgorithm;

    @Override
    protected SSLContextClientParameters createInstance() {
        SSLContextClientParameters newInstance = new SSLContextClientParameters();
        CamelContextAware.trySetCamelContext(newInstance, getCamelContext());
        if (sniHostNamesDefinition != null) {
            newInstance.addAllSniHostNames(sniHostNamesDefinition.getSniHostName());
        }
        newInstance.setEndpointIdentificationAlgorithm(endpointIdentificationAlgorithm);
        return newInstance;
    }

    @Override
    public Class<SSLContextClientParameters> getObjectType() {
        return SSLContextClientParameters.class;
    }

    public SNIHostNamesDefinition getSniHostNamesDefinition() {
        return sniHostNamesDefinition;
    }

    public String getEndpointIdentificationAlgorithm() {
        return endpointIdentificationAlgorithm;
    }

    public void setEndpointIdentificationAlgorithm(String endpointIdentificationAlgorithm) {
        this.endpointIdentificationAlgorithm = endpointIdentificationAlgorithm;
    }
}
