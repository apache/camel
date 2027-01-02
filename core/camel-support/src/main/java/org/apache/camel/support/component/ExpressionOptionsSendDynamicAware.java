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
package org.apache.camel.support.component;

import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;

/**
 * Support class for a {@link org.apache.camel.spi.SendDynamicAware} of an endpoint that evaluates some of its options
 * as an expression for each message, such as a meter name with <tt>${header.name}</tt> in it.
 * <p>
 * With a dynamic uri (toD, enrich and wireTap with a dynamic uri), these options keep the text that is written in the
 * uri, so the endpoint evaluates that text once for each message, as with a static uri. Such an option that is not
 * written in the uri, and only comes up in the computed uri, is rejected. See {@link DynamicUriTemplate}.
 */
public abstract class ExpressionOptionsSendDynamicAware extends SendDynamicAwareSupport {

    private volatile CachedTemplate cached;

    /**
     * The names of the options that the endpoint evaluates as an expression for each message; a multi-valued option by
     * its prefix (such as <tt>tags.</tt>), and the path properties as well.
     */
    protected abstract Set<String> expressionPropertyNames();

    /**
     * The syntax of the path of the endpoint uri (what follows the scheme), such as <tt>:metricsType:metricsName</tt>,
     * when one of the path properties is evaluated as an expression for each message, or <tt>null</tt> otherwise.
     */
    protected String expressionPathSyntax() {
        return null;
    }

    @Override
    public boolean isLenientProperties() {
        return false;
    }

    @Override
    public DynamicAwareEntry prepare(Exchange exchange, String uri, String originalUri) throws Exception {
        return new DynamicAwareEntry(restoreExpressionOptions(uri, originalUri), originalUri, null, null);
    }

    @Override
    public String resolveStaticUri(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        return entry.getUri();
    }

    @Override
    public Processor createPreProcessor(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        return null;
    }

    @Override
    public Processor createPostProcessor(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        return null;
    }

    /**
     * Puts the text of the original uri back into the options that the endpoint evaluates as an expression.
     *
     * @param  uri                                             the uri computed from the message
     * @param  originalUri                                     the dynamic uri as written in the route
     * @return                                                 the uri to use
     * @throws org.apache.camel.ResolveEndpointFailedException if the computed uri has such an option that the original
     *                                                         uri does not have
     */
    protected String restoreExpressionOptions(String uri, String originalUri) throws Exception {
        DynamicUriTemplate t = template(originalUri);
        return t != null && uri != null ? t.apply(uri) : uri;
    }

    /**
     * The original uri with its property placeholders resolved, or as it is if there is no template for it.
     */
    protected String resolvePropertyPlaceholders(String originalUri) {
        DynamicUriTemplate t = template(originalUri);
        return t != null ? t.getResolvedUri() : originalUri;
    }

    private DynamicUriTemplate template(String originalUri) {
        if (originalUri == null) {
            return null;
        }
        // the original uri is the same for each message of the same processor
        CachedTemplate answer = cached;
        if (answer == null || !originalUri.equals(answer.uri())) {
            answer = new CachedTemplate(
                    originalUri, DynamicUriTemplate.create(getCamelContext(), originalUri, expressionPropertyNames(),
                            expressionPathSyntax()));
            cached = answer;
        }
        return answer.template();
    }

    private record CachedTemplate(String uri, DynamicUriTemplate template) {
    }
}
