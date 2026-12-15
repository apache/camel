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
package org.apache.camel.component.xslt.saxon;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.sf.saxon.Configuration;
import org.apache.camel.Endpoint;
import org.apache.camel.component.xslt.XsltComponent;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.EndpointHelper;

/**
 * The XSLT Component is for performing XSLT transformations of messages using Saxon.
 */
@Component("xslt-saxon")
public class XsltSaxonComponent extends XsltComponent {

    @Metadata(label = "advanced",
              description = "A custom Saxon configuration (net.sf.saxon.Configuration) for the endpoints of this "
                            + "component that do not set their own. The secureProcessing option is applied to this "
                            + "configuration, which Saxon uses by reference, so endpoints that share the same "
                            + "configuration must use the same secureProcessing value.")
    private Configuration saxonConfiguration;
    @Metadata(label = "advanced",
              description = "Saxon configuration properties to set on the Saxon configuration of each endpoint, as "
                            + "feature names (the URIs of net.sf.saxon.lib.Feature, such as "
                            + "http://saxon.sf.net/feature/allow-external-functions) mapped to their values. They are "
                            + "applied after secureProcessing and can override it.")
    private Map<String, Object> saxonConfigurationProperties = new HashMap<>();
    @Metadata(label = "advanced", javaType = "java.lang.String",
              description = "Saxon integrated extension functions (net.sf.saxon.lib.ExtensionFunctionDefinition) to "
                            + "register on the Saxon configuration of each endpoint, so that the stylesheets can call "
                            + "them. Refer to the beans in the registry by name, separated by commas.")
    private List<Object> saxonExtensionFunctions;
    @Metadata(label = "advanced,security", defaultValue = "true", security = "insecure:dev", insecureValue = "false",
              description = "Whether to enable XML secure processing (javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING) "
                            + "on the Saxon TransformerFactory of each endpoint, and to parse an input that is still to "
                            + "be parsed without access to external resources. With secure processing, Saxon does not "
                            + "allow xsl:result-document and calls of Java methods from the stylesheet (the reflexive "
                            + "extension functions of Saxon-PE and Saxon-EE); the integrated extension functions of "
                            + "saxonExtensionFunctions remain available. With a saxonConfiguration, the feature is set on "
                            + "that configuration, so endpoints that share the same configuration must use the same "
                            + "secureProcessing value.")
    private boolean secureProcessing = true;

    public List<Object> getSaxonExtensionFunctions() {
        return saxonExtensionFunctions;
    }

    /**
     * Saxon integrated extension functions (net.sf.saxon.lib.ExtensionFunctionDefinition) to register on the Saxon
     * configuration of each endpoint, so that the stylesheets can call them. Refer to the beans in the registry by
     * name, separated by commas.
     */
    public void setSaxonExtensionFunctions(List<Object> extensionFunctions) {
        this.saxonExtensionFunctions = extensionFunctions;
    }

    /**
     * Saxon integrated extension functions (net.sf.saxon.lib.ExtensionFunctionDefinition) to register on the Saxon
     * configuration of each endpoint, so that the stylesheets can call them. Refer to the beans in the registry by
     * name, separated by commas.
     */
    public void setSaxonExtensionFunctions(String extensionFunctions) {
        this.saxonExtensionFunctions = EndpointHelper.resolveReferenceListParameter(
                getCamelContext(),
                extensionFunctions,
                Object.class);
    }

    public boolean isSecureProcessing() {
        return secureProcessing;
    }

    /**
     * Whether to enable XML secure processing (javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING) on the Saxon
     * TransformerFactory of each endpoint, and to parse an input that is still to be parsed without access to external
     * resources. With secure processing, Saxon does not allow xsl:result-document and calls of Java methods from the
     * stylesheet (the reflexive extension functions of Saxon-PE and Saxon-EE); the integrated extension functions of
     * saxonExtensionFunctions remain available. With a saxonConfiguration, the feature is set on that configuration, so
     * endpoints that share the same configuration must use the same secureProcessing value.
     */
    public void setSecureProcessing(boolean secureProcessing) {
        this.secureProcessing = secureProcessing;
    }

    public Configuration getSaxonConfiguration() {
        return saxonConfiguration;
    }

    /**
     * A custom Saxon configuration (net.sf.saxon.Configuration) for the endpoints of this component that do not set
     * their own. The secureProcessing option is applied to this configuration, which Saxon uses by reference, so
     * endpoints that share the same configuration must use the same secureProcessing value.
     */
    public void setSaxonConfiguration(Configuration saxonConfiguration) {
        this.saxonConfiguration = saxonConfiguration;
    }

    public Map<String, Object> getSaxonConfigurationProperties() {
        return saxonConfigurationProperties;
    }

    /**
     * Saxon configuration properties to set on the Saxon configuration of each endpoint, as feature names (the URIs of
     * net.sf.saxon.lib.Feature, such as http://saxon.sf.net/feature/allow-external-functions) mapped to their values.
     * They are applied after secureProcessing and can override it.
     */
    public void setSaxonConfigurationProperties(Map<String, Object> configurationProperties) {
        this.saxonConfigurationProperties = configurationProperties;
    }

    @Override
    protected XsltSaxonEndpoint createXsltEndpoint(String uri) {
        return new XsltSaxonEndpoint(uri, this);
    }

    @Override
    protected void configureEndpoint(Endpoint endpoint, final String remaining, Map<String, Object> parameters)
            throws Exception {
        XsltSaxonEndpoint saxon = (XsltSaxonEndpoint) endpoint;
        saxon.setContentCache(isContentCache());
        saxon.setSaxonConfiguration(saxonConfiguration);
        saxon.setSaxonConfigurationProperties(saxonConfigurationProperties);
        saxon.setSaxonExtensionFunctions(saxonExtensionFunctions);
        saxon.setSecureProcessing(secureProcessing);

        super.configureEndpoint(endpoint, remaining, parameters);
    }
}
