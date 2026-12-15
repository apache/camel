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
package org.apache.camel.component.mvel;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;

/**
 * An <a href="http://camel.apache.org/mvel.html">Mvel Component</a> for performing transforming messages
 */
@Component("mvel")
public class MvelComponent extends DefaultComponent {

    @Metadata(defaultValue = "true",
              description = "Whether the endpoints of the component cache their template, unless the contentCache option of"
                            + " the endpoint says otherwise. If true, the producer reads the template of resourceUri once and"
                            + " keeps its content, so a change to the resource is only seen after the content cache is cleared,"
                            + " for example with the clearContentCache JMX operation. If false, the producer reads the resource"
                            + " on each exchange, and compiles it again only when its text changed.")
    private boolean contentCache = true;
    @Metadata(description = "Whether the producer reads the CamelMvelResourceUri and CamelMvelTemplate headers. If false, the"
                            + " producer ignores both headers. A template from a header can do all that MVEL allows, such as"
                            + " calling the methods of any Java class, for example System or Runtime, and the"
                            + " CamelMvelResourceUri header can name any resource, such as a file or an http URL. Enable it"
                            + " only when the route sets these headers, not a message sender. The default for the endpoints of"
                            + " the component.")
    private boolean allowTemplateFromHeader;
    @Metadata(description = "Whether the variables that the producer gives the MVEL template also include exchange, in,"
                            + " request, out, response, exchangeProperty, exchangeProperties and camelContext (out and"
                            + " response only when the exchange pattern is InOut). If false, the template gets only body,"
                            + " header, headers, variable, variables and exception. Enabling it gives the template the whole"
                            + " Exchange and CamelContext API. It does not limit MVEL itself, which can call any Java class in"
                            + " either case. The default for the endpoints of the component.")
    private boolean allowContextMapAll;

    public MvelComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        boolean cache = getAndRemoveParameter(parameters, "contentCache", Boolean.class, contentCache);

        MvelEndpoint answer = new MvelEndpoint(uri, this, remaining);
        answer.setContentCache(cache);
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
     * otherwise. If true, the producer reads the template of resourceUri once and keeps its content, so a change to the
     * resource is only seen after the content cache is cleared, for example with the clearContentCache JMX operation.
     * If false, the producer reads the resource on each exchange, and compiles it again only when its text changed.
     */
    public void setContentCache(boolean contentCache) {
        this.contentCache = contentCache;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the producer reads the CamelMvelResourceUri and CamelMvelTemplate headers. If false, the producer ignores
     * both headers. A template from a header can do all that MVEL allows, such as calling the methods of any Java
     * class, for example System or Runtime, and the CamelMvelResourceUri header can name any resource, such as a file
     * or an http URL. Enable it only when the route sets these headers, not a message sender. The default for the
     * endpoints of the component.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isAllowContextMapAll() {
        return allowContextMapAll;
    }

    /**
     * Whether the variables that the producer gives the MVEL template also include exchange, in, request, out,
     * response, exchangeProperty, exchangeProperties and camelContext (out and response only when the exchange pattern
     * is InOut). If false, the template gets only body, header, headers, variable, variables and exception. Enabling it
     * gives the template the whole Exchange and CamelContext API. It does not limit MVEL itself, which can call any
     * Java class in either case. The default for the endpoints of the component.
     */
    public void setAllowContextMapAll(boolean allowContextMapAll) {
        this.allowContextMapAll = allowContextMapAll;
    }

}
