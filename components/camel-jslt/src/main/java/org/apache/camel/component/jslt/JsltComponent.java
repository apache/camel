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
package org.apache.camel.component.jslt;

import java.util.Collection;
import java.util.Map;

import com.schibsted.spt.data.jslt.Function;
import com.schibsted.spt.data.jslt.filters.JsonFilter;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;

@Component("jslt")
public class JsltComponent extends DefaultComponent {

    @Metadata(defaultValue = "true", description = "Sets whether to use resource content cache or not")
    private boolean contentCache = true;
    @Metadata(description = "Whether the producer reads the CamelJsltString and CamelJsltResourceUri headers. If false, the"
                            + " producer ignores both headers. A JSLT expression from a header can do all that JSLT allows,"
                            + " such as calling the configured functions and importing modules from the classpath, and the"
                            + " CamelJsltResourceUri header can name any resource, such as a file or an http URL. Enable it"
                            + " only when the route sets these headers, not a message sender.")
    private boolean allowTemplateFromHeader;
    @Metadata(label = "advanced",
              description = "Custom JSLT functions, implementations of the JSLT Function interface, that the JSLT"
                            + " expressions of all endpoints of this component can call.")
    private Collection<Function> functions;
    @Metadata(label = "advanced",
              description = "The JSLT JsonFilter that decides which key/value pairs the object constructors of the JSLT"
                            + " expression keep in the output. If not set, the DefaultJsonFilter of JSLT is used, which"
                            + " leaves out the pairs whose value is null, an empty object or an empty array.")
    private JsonFilter objectFilter;

    public JsltComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        boolean cache = getAndRemoveParameter(parameters, "contentCache", Boolean.class, contentCache);

        JsltEndpoint answer = new JsltEndpoint(uri, this, remaining);
        answer.setContentCache(cache);
        answer.setAllowTemplateFromHeader(allowTemplateFromHeader);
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
     * Sets whether to use resource content cache or not
     */
    public void setContentCache(boolean contentCache) {
        this.contentCache = contentCache;
    }

    public Collection<Function> getFunctions() {
        return functions;
    }

    /**
     * Custom JSLT functions, implementations of the JSLT Function interface, that the JSLT expressions of all endpoints
     * of this component can call.
     */
    public void setFunctions(Collection<Function> functions) {
        this.functions = functions;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the producer reads the CamelJsltString and CamelJsltResourceUri headers. If false, the producer ignores
     * both headers. A JSLT expression from a header can do all that JSLT allows, such as calling the configured
     * functions and importing modules from the classpath, and the CamelJsltResourceUri header can name any resource,
     * such as a file or an http URL. Enable it only when the route sets these headers, not a message sender.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public JsonFilter getObjectFilter() {
        return objectFilter;
    }

    /**
     * The JSLT JsonFilter that decides which key/value pairs the object constructors of the JSLT expression keep in the
     * output. If not set, the DefaultJsonFilter of JSLT is used, which leaves out the pairs whose value is null, an
     * empty object or an empty array.
     */
    public void setObjectFilter(JsonFilter objectFilter) {
        this.objectFilter = objectFilter;
    }
}
