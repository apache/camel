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

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Configuration for the {@link AiResourceComponent}: the resource uri, its description, MIME type and tags.
 *
 * @since 4.23
 */
@Configurer
@UriParams
public class AiResourceConfiguration implements Cloneable {

    @Metadata(label = "consumer")
    @UriParam(description = "The fixed URI that clients read the resource by, for example camel:///config/app.json. It"
                            + " must not contain { or }: use uriTemplate for a URI with variables. Set either resourceUri"
                            + " or uriTemplate, not both. The route fails to start when another resource has the same URI"
                            + " under one of its tags, or in the default pool when it has no tags. The MCP server refuses"
                            + " to expose a second resource with a URI it already exposes.")
    private String resourceUri;

    @Metadata(label = "consumer")
    @UriParam(description = "A URI template (RFC 6570 level 1) for a family of resources, for example"
                            + " crm://customers/{id}. It needs a scheme, a path and at least one variable, and each variable"
                            + " must be a whole path segment; a query or fragment is not allowed. The route receives the"
                            + " URI that the client read in the CamelAiResourceUri header, and each variable in a"
                            + " CamelAiResourceTemplateVariable.NAME header. Set either uriTemplate or resourceUri, not"
                            + " both. The route fails to start when its template can match the same URI as the template of"
                            + " another route with tags. A URI that is also the resourceUri of a resource is read from"
                            + " that resource.")
    private String uriTemplate;

    @Metadata(label = "consumer")
    @UriParam(description = "A comma-separated list of tags to register the resource under. The MCP server exposes the"
                            + " resources whose tags match its tag patterns. Without tags, the resource goes into a"
                            + " default pool that the MCP server never exposes.")
    private String tags;

    @Metadata(label = "consumer")
    @UriParam(description = "The description of what the resource contains, which MCP clients see in resources/list,"
                            + " or in resources/templates/list for a uriTemplate. If not set or blank, the resource name"
                            + " is used.")
    private String description;

    @Metadata(label = "consumer", defaultValue = AiResource.DEFAULT_MIME_TYPE)
    @UriParam(defaultValue = AiResource.DEFAULT_MIME_TYPE,
              description = "The MIME type of the content, which MCP clients see in the resource listing and in the"
                            + " read result. It also decides how the message body is converted: a text type (text/*, a"
                            + " +json, +xml or +yaml suffix, or application/json, xml, yaml, x-yaml, javascript,"
                            + " ecmascript, sql, graphql or x-www-form-urlencoded; parameters such as charset are ignored)"
                            + " is converted to a String and returned as text, and any other type is converted to a byte[]"
                            + " and returned as a Base64 blob. A blank value means text/plain.")
    private String mimeType = AiResource.DEFAULT_MIME_TYPE;

    @Metadata(label = "consumer")
    @UriParam(description = "The human-readable title of the resource, which MCP clients can show in the resource"
                            + " listing instead of the name. If not set or blank, the resource has no title.")
    private String title;

    public AiResourceConfiguration() {
    }

    public String getResourceUri() {
        return resourceUri;
    }

    /**
     * The fixed URI that clients read the resource by, for example camel:///config/app.json. It must not contain { or
     * }: use uriTemplate for a URI with variables. Set either resourceUri or uriTemplate, not both. The route fails to
     * start when another resource has the same URI under one of its tags, or in the default pool when it has no tags.
     * The MCP server refuses to expose a second resource with a URI it already exposes.
     */
    public void setResourceUri(String resourceUri) {
        this.resourceUri = resourceUri;
    }

    public String getUriTemplate() {
        return uriTemplate;
    }

    /**
     * A URI template (RFC 6570 level 1) for a family of resources, for example crm://customers/{id}. It needs a scheme,
     * a path and at least one variable, and each variable must be a whole path segment; a query or fragment is not
     * allowed. The route receives the URI that the client read in the CamelAiResourceUri header, and each variable in a
     * CamelAiResourceTemplateVariable.NAME header. Set either uriTemplate or resourceUri, not both. The route fails to
     * start when its template can match the same URI as the template of another route with tags. A URI that is also the
     * resourceUri of a resource is read from that resource.
     */
    public void setUriTemplate(String uriTemplate) {
        this.uriTemplate = uriTemplate;
    }

    public String getTags() {
        return tags;
    }

    /**
     * A comma-separated list of tags to register the resource under. The MCP server exposes the resources whose tags
     * match its tag patterns. Without tags, the resource goes into a default pool that the MCP server never exposes.
     */
    public void setTags(String tags) {
        this.tags = tags;
    }

    public String getDescription() {
        return description;
    }

    /**
     * The description of what the resource contains, which MCP clients see in resources/list, or in
     * resources/templates/list for a uriTemplate. If not set or blank, the resource name is used.
     */
    public void setDescription(String description) {
        this.description = description;
    }

    public String getMimeType() {
        return mimeType;
    }

    /**
     * The MIME type of the content, which MCP clients see in the resource listing and in the read result. It also
     * decides how the message body is converted: a text type (text/*, a +json, +xml or +yaml suffix, or
     * application/json, xml, yaml, x-yaml, javascript, ecmascript, sql, graphql or x-www-form-urlencoded; parameters
     * such as charset are ignored) is converted to a String and returned as text, and any other type is converted to a
     * byte[] and returned as a Base64 blob. A blank value means text/plain.
     */
    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public String getTitle() {
        return title;
    }

    /**
     * The human-readable title of the resource, which MCP clients can show in the resource listing instead of the name.
     * If not set or blank, the resource has no title.
     */
    public void setTitle(String title) {
        this.title = title;
    }

    public AiResourceConfiguration copy() {
        try {
            return (AiResourceConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
