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
package org.apache.camel.component.ai.resource;

import org.apache.camel.spi.Metadata;

/**
 * Constants for the AI Resource component.
 *
 * @since 4.23
 */
public final class AiResource {

    public static final String SCHEME = "ai-resource";

    public static final String DEFAULT_MIME_TYPE = "text/plain";

    /**
     * The URI that the client read. Set only for a resource with a uriTemplate. It is untrusted client input.
     */
    @Metadata(label = "consumer", javaType = "String",
              description = "The URI that the client read. Set only for a resource with a uriTemplate. It is untrusted"
                            + " client input.")
    public static final String RESOURCE_URI_HEADER = "CamelAiResourceUri";

    /**
     * The value of a variable of the uriTemplate, in a header named CamelAiResourceTemplateVariable. followed by the
     * variable name, for example CamelAiResourceTemplateVariable.id. The value is the path segment as the client sent
     * it, with its percent-encoding. It is untrusted client input: validate it before use.
     */
    @Metadata(label = "consumer", javaType = "String",
              description = "The value of a variable of the uriTemplate, in a header named"
                            + " CamelAiResourceTemplateVariable. followed by the variable name, for example"
                            + " CamelAiResourceTemplateVariable.id. The value is the path segment as the client sent it,"
                            + " with its percent-encoding. It is untrusted client input: validate it before use.")
    public static final String TEMPLATE_VARIABLE_HEADER_PREFIX = "CamelAiResourceTemplateVariable.";

    private AiResource() {
    }
}
