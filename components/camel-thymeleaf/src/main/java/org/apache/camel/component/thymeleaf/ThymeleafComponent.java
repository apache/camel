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

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

@Component("thymeleaf")
public class ThymeleafComponent extends DefaultComponent {

    @Metadata(description = "Whether the CamelThymeleafResourceUri and CamelThymeleafTemplate headers can replace the"
                            + " template of the endpoint. CamelThymeleafResourceUri gives another resource URI, which Camel"
                            + " renders with an endpoint of the same options; CamelThymeleafTemplate is passed to the"
                            + " template engine as the template, read as template text by the STRING and DEFAULT resolvers"
                            + " and as a template name by the others. Camel removes both headers. Enable it only when the"
                            + " message senders are trusted, as whoever sets these headers chooses the template that runs."
                            + " This is the default for all endpoints of the component.")
    private boolean allowTemplateFromHeader;
    @Metadata(description = "Whether the template gets the whole Exchange in its context. The template always gets"
                            + " body, header, headers, variable, variables and exception; with true it also gets exchange,"
                            + " in and request (the message), out and response (the message, for InOut), exchangeProperty,"
                            + " exchangeProperties and camelContext. Use request rather than in, as in is a keyword of the"
                            + " OGNL expressions of Thymeleaf. This gives the template the full CamelContext API, which is a"
                            + " security risk when the template is not trusted."
                            + " This is the default for all endpoints of the component.")
    private boolean allowContextMapAll;

    public ThymeleafComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        ThymeleafEndpoint endpoint = new ThymeleafEndpoint(uri, this, remaining);
        endpoint.setAllowTemplateFromHeader(allowTemplateFromHeader);
        endpoint.setAllowContextMapAll(allowContextMapAll);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    public boolean isAllowContextMapAll() {
        return allowContextMapAll;
    }

    /**
     * Whether the template gets the whole Exchange in its context. The template always gets body, header, headers,
     * variable, variables and exception; with true it also gets exchange, in and request (the message), out and
     * response (the message, for InOut), exchangeProperty, exchangeProperties and camelContext. Use request rather than
     * in, as in is a keyword of the OGNL expressions of Thymeleaf. This gives the template the full CamelContext API,
     * which is a security risk when the template is not trusted. This is the default for all endpoints of the
     * component.
     */
    public void setAllowContextMapAll(boolean allowContextMapAll) {
        this.allowContextMapAll = allowContextMapAll;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the CamelThymeleafResourceUri and CamelThymeleafTemplate headers can replace the template of the
     * endpoint. CamelThymeleafResourceUri gives another resource URI, which Camel renders with an endpoint of the same
     * options; CamelThymeleafTemplate is passed to the template engine as the template, read as template text by the
     * STRING and DEFAULT resolvers and as a template name by the others. Camel removes both headers. Enable it only
     * when the message senders are trusted, as whoever sets these headers chooses the template that runs. This is the
     * default for all endpoints of the component.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

}
