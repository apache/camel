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
package org.apache.camel.component.olingo2.api;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.apache.camel.component.olingo2.api.batch.Olingo2BatchResponse;
import org.apache.olingo.odata2.api.commons.HttpStatusCodes;
import org.apache.olingo.odata2.api.edm.Edm;
import org.apache.olingo.odata2.api.ep.EntityProviderReadProperties;
import org.apache.olingo.odata2.api.ep.EntityProviderWriteProperties;

/**
 * The client API of the Olingo2 component: read, create, update, patch, merge, delete and batch requests to an OData
 * service.
 */
@Deprecated(since = "4.18")
public interface Olingo2App {

    /**
     * Sets Service base URI.
     *
     * @param serviceUri
     */
    void setServiceUri(String serviceUri);

    /**
     * Returns Service base URI.
     *
     * @return service base URI.
     */
    String getServiceUri();

    /**
     * Sets custom Http headers to add to every service request.
     *
     * @param httpHeaders custom Http headers.
     */
    void setHttpHeaders(Map<String, String> httpHeaders);

    /**
     * Specify custom entity provider read properties.
     *
     * @param entityProviderReadProperties the custom properties to set.
     */
    void setEntityProviderReadProperties(EntityProviderReadProperties entityProviderReadProperties);

    /**
     * Obtains the custom entity provider read properties.
     *
     * @return the custom read properties.
     */
    EntityProviderReadProperties getEntityProviderReadProperties();

    /**
     * Specify custom entity provider write properties.
     *
     * @param entityProviderWriteProperties the custom properties to set.
     */
    void setEntityProviderWriteProperties(EntityProviderWriteProperties entityProviderWriteProperties);

    /**
     * Obtains the custom entity provider write properties.
     *
     * @return the custom write properties.
     */
    EntityProviderWriteProperties getEntityProviderWriteProperties();

    /**
     * Returns custom Http headers.
     *
     * @return custom Http headers.
     */
    Map<String, String> getHttpHeaders();

    /**
     * Returns content type for service calls. Defaults to <code>application/json;charset=utf-8</code>.
     *
     * @return content type.
     */
    String getContentType();

    /**
     * Set default service call content type.
     *
     * @param contentType content type.
     */
    void setContentType(String contentType);

    /**
     * Closes resources.
     */
    void close();

    /**
     * Reads an OData resource and invokes the callback with the parsed result.
     *
     * @param edm                 the Edm (entity data model) of the service, as read from its $metadata; the endpoint
     *                            reads it once and sets it itself
     * @param resourcePath        the path of the resource to read, such as $metadata, an entity set, an entry, a
     *                            property, $value, $count or $links, relative to serviceUri; a keyPredicate option or
     *                            header is appended to it in parentheses
     * @param queryParams         the query options of the request, as a Map of names to values, such as $filter,
     *                            $orderby, $top, $skip, $expand and $select, or custom query options; the values are
     *                            URL encoded
     * @param endpointHttpHeaders the HTTP headers to add to this request, as a Map of header names to values; they
     *                            override the headers of the same name in httpHeaders
     * @param responseHandler     the callback that receives the parsed result, or the failure; the consumer and
     *                            producer of the component set their own
     */
    <T> void read(
            Edm edm, String resourcePath, Map<String, String> queryParams, Map<String, String> endpointHttpHeaders,
            Olingo2ResponseHandler<T> responseHandler);

    /**
     * Reads an OData resource and invokes the callback with the unparsed response body as an InputStream.
     *
     * @param edm                 the Edm (entity data model) of the service, as read from its $metadata; the endpoint
     *                            reads it once and sets it itself
     * @param resourcePath        the path of the resource to read, such as $metadata, an entity set, an entry, a
     *                            property, $value, $count or $links, relative to serviceUri; a keyPredicate option or
     *                            header is appended to it in parentheses
     * @param queryParams         the query options of the request, as a Map of names to values, such as $filter,
     *                            $orderby, $top, $skip, $expand and $select, or custom query options; the values are
     *                            URL encoded
     * @param endpointHttpHeaders the HTTP headers to add to this request, as a Map of header names to values; they
     *                            override the headers of the same name in httpHeaders
     * @param responseHandler     the callback that receives the response body as an InputStream, or the failure; the
     *                            consumer and producer of the component set their own
     */
    void uread(
            Edm edm, String resourcePath, Map<String, String> queryParams, Map<String, String> endpointHttpHeaders,
            Olingo2ResponseHandler<InputStream> responseHandler);

    /**
     * Deletes an OData resource and invokes the callback with the HTTP status code of the response.
     *
     * @param resourcePath        the path of the resource to delete, such as an entry or a link, relative to
     *                            serviceUri; a keyPredicate option or header is appended to it in parentheses
     * @param endpointHttpHeaders the HTTP headers to add to this request, as a Map of header names to values; they
     *                            override the headers of the same name in httpHeaders
     * @param responseHandler     the callback that receives the HTTP status code of the response, or the failure; the
     *                            consumer and producer of the component set their own
     */
    void delete(
            String resourcePath, Map<String, String> endpointHttpHeaders,
            Olingo2ResponseHandler<HttpStatusCodes> responseHandler);

    /**
     * Creates an OData resource, such as an entry in an entity set, with HTTP POST.
     *
     * @param edm                 the Edm (entity data model) of the service, as read from its $metadata; the endpoint
     *                            reads it once and sets it itself
     * @param resourcePath        the path of the resource to create, such as an entity set or the $links of an entry,
     *                            relative to serviceUri; a keyPredicate option or header is appended to it in
     *                            parentheses
     * @param endpointHttpHeaders the HTTP headers to add to this request, as a Map of header names to values; they
     *                            override the headers of the same name in httpHeaders
     * @param data                the data to send: a Map of the property names and values for an entry or a complex
     *                            property, the Java value of a simple property, a Map of the key property names and
     *                            values of the target entry for a link, or a List of such Maps for links
     * @param responseHandler     the callback that receives the parsed result, such as the created entry, or the HTTP
     *                            status code when the response has no content, or the failure; the consumer and
     *                            producer of the component set their own
     */
    <T> void create(
            Edm edm, String resourcePath, Map<String, String> endpointHttpHeaders, Object data,
            Olingo2ResponseHandler<T> responseHandler);

    /**
     * Replaces an OData resource with HTTP PUT.
     *
     * @param edm                 the Edm (entity data model) of the service, as read from its $metadata; the endpoint
     *                            reads it once and sets it itself
     * @param resourcePath        the path of the resource to update, such as an entry, a property or a link, relative
     *                            to serviceUri; a keyPredicate option or header is appended to it in parentheses
     * @param endpointHttpHeaders the HTTP headers to add to this request, as a Map of header names to values; they
     *                            override the headers of the same name in httpHeaders
     * @param data                the data to send: a Map of the property names and values for an entry or a complex
     *                            property, the Java value of a simple property, a Map of the key property names and
     *                            values of the target entry for a link, or a List of such Maps for links
     * @param responseHandler     the callback that receives the HTTP status code of the response, or the parsed result
     *                            when the response has content, or the failure; the consumer and producer of the
     *                            component set their own
     */
    <T> void update(
            Edm edm, String resourcePath, Map<String, String> endpointHttpHeaders, Object data,
            Olingo2ResponseHandler<T> responseHandler);

    /**
     * Updates an OData resource with HTTP PATCH.
     *
     * @param edm                 the Edm (entity data model) of the service, as read from its $metadata; the endpoint
     *                            reads it once and sets it itself
     * @param resourcePath        the path of the resource to update, such as an entry, a property or a link, relative
     *                            to serviceUri; a keyPredicate option or header is appended to it in parentheses
     * @param endpointHttpHeaders the HTTP headers to add to this request, as a Map of header names to values; they
     *                            override the headers of the same name in httpHeaders
     * @param data                the data to send: a Map of the property names and values for an entry or a complex
     *                            property, the Java value of a simple property, a Map of the key property names and
     *                            values of the target entry for a link, or a List of such Maps for links
     * @param responseHandler     the callback that receives the HTTP status code of the response, or the parsed result
     *                            when the response has content, or the failure; the consumer and producer of the
     *                            component set their own
     */
    <T> void patch(
            Edm edm, String resourcePath, Map<String, String> endpointHttpHeaders, Object data,
            Olingo2ResponseHandler<T> responseHandler);

    /**
     * Updates an OData resource with HTTP MERGE, sending only the properties that are in the data.
     *
     * @param edm                 the Edm (entity data model) of the service, as read from its $metadata; the endpoint
     *                            reads it once and sets it itself
     * @param resourcePath        the path of the resource to update, such as an entry, a property or a link, relative
     *                            to serviceUri; a keyPredicate option or header is appended to it in parentheses
     * @param endpointHttpHeaders the HTTP headers to add to this request, as a Map of header names to values; they
     *                            override the headers of the same name in httpHeaders
     * @param data                the data to send: a Map of the property names and values for an entry or a complex
     *                            property, the Java value of a simple property, a Map of the key property names and
     *                            values of the target entry for a link, or a List of such Maps for links
     * @param responseHandler     the callback that receives the HTTP status code of the response, or the parsed result
     *                            when the response has content, or the failure; the consumer and producer of the
     *                            component set their own
     */
    <T> void merge(
            Edm edm, String resourcePath, Map<String, String> endpointHttpHeaders, Object data,
            Olingo2ResponseHandler<T> responseHandler);

    /**
     * Sends a batch request, with its query and change set parts, to the $batch resource of the service.
     *
     * @param edm                 the Edm (entity data model) of the service, as read from its $metadata; the endpoint
     *                            reads it once and sets it itself
     * @param endpointHttpHeaders the HTTP headers to add to this request, as a Map of header names to values; they
     *                            override the headers of the same name in httpHeaders
     * @param data                the List of Olingo2BatchRequest parts of the batch, in order: each
     *                            Olingo2BatchQueryRequest is a query part, and consecutive Olingo2BatchChangeRequest
     *                            parts go in one change set
     * @param responseHandler     the callback that receives the List of Olingo2BatchResponse, one for each part, or the
     *                            failure; the consumer and producer of the component set their own
     */
    void batch(
            Edm edm, Map<String, String> endpointHttpHeaders, Object data,
            Olingo2ResponseHandler<List<Olingo2BatchResponse>> responseHandler);
}
