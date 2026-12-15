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
package org.apache.camel.component.stringtemplate;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;

@Component("string-template")
public class StringTemplateComponent extends DefaultComponent {

    @Metadata(defaultValue = "true",
              description = "Whether the endpoints of the component cache their template, unless the contentCache option of"
                            + " the endpoint says otherwise. The producer then reads the template of resourceUri once and"
                            + " keeps its text, so it does not see changes to the resource until the cache is cleared, for"
                            + " example with the clearContentCache JMX operation of the endpoint. If false, the producer reads"
                            + " the resource on each exchange. The template text is compiled into an ST on each exchange in"
                            + " both cases.")
    private boolean contentCache = true;
    @Metadata(description = "Whether the producer reads the CamelStringTemplateResourceUri, CamelStringTemplateTemplate and"
                            + " CamelStringTemplateVariableMap headers. If false, the producer ignores all three headers."
                            + " Enable it only when the route sets these headers, not a message sender. The default for the"
                            + " endpoints of the component.")
    private boolean allowTemplateFromHeader;
    @Metadata(description = "Whether the attributes that the producer adds to the template from the exchange also include"
                            + " exchange, in, request, out, response, exchangeProperty, exchangeProperties and camelContext. If"
                            + " false, the template gets only the body, header, headers, variable, variables and exception"
                            + " attributes. Enabling it lets the template read the properties (getters and public fields) of"
                            + " the whole Exchange and CamelContext. The default for the endpoints of the component.")
    private boolean allowContextMapAll;

    public StringTemplateComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        StringTemplateEndpoint answer = new StringTemplateEndpoint(uri, this, remaining);
        answer.setContentCache(contentCache);
        answer.setAllowTemplateFromHeader(allowTemplateFromHeader);
        answer.setAllowContextMapAll(allowContextMapAll);
        setProperties(answer, parameters);

        // if its a http resource then append any remaining parameters and update the resource uri
        if (ResourceHelper.isHttpUri(remaining)) {
            remaining = ResourceHelper.appendParameters(remaining, parameters);
            answer.setResourceUri(remaining);
        }

        return answer;
    }

    public boolean isContentCache() {
        return contentCache;
    }

    /**
     * Whether the endpoints of the component cache their template, unless the contentCache option of the endpoint says
     * otherwise. The producer then reads the template of resourceUri once and keeps its text, so it does not see
     * changes to the resource until the cache is cleared, for example with the clearContentCache JMX operation of the
     * endpoint. If false, the producer reads the resource on each exchange. The template text is compiled into an ST on
     * each exchange in both cases.
     */
    public void setContentCache(boolean contentCache) {
        this.contentCache = contentCache;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the producer reads the CamelStringTemplateResourceUri, CamelStringTemplateTemplate and
     * CamelStringTemplateVariableMap headers. If false, the producer ignores all three headers. Enable it only when the
     * route sets these headers, not a message sender. The default for the endpoints of the component.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isAllowContextMapAll() {
        return allowContextMapAll;
    }

    /**
     * Whether the attributes that the producer adds to the template from the exchange also include exchange, in,
     * request, out, response, exchangeProperty, exchangeProperties and camelContext. If false, the template gets only
     * the body, header, headers, variable, variables and exception attributes. Enabling it lets the template read the
     * properties (getters and public fields) of the whole Exchange and CamelContext. The default for the endpoints of
     * the component.
     */
    public void setAllowContextMapAll(boolean allowContextMapAll) {
        this.allowContextMapAll = allowContextMapAll;
    }

}
