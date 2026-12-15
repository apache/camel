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
package org.apache.camel.component.olingo4.api;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.apache.camel.component.olingo4.api.batch.Olingo4BatchResponse;
import org.apache.olingo.commons.api.edm.Edm;
import org.apache.olingo.commons.api.http.HttpStatusCode;

/**
 * Client API of the Olingo4 component to call an OData service.
 */
@Deprecated(since = "4.18")
public interface Olingo4App {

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
     * Reads an OData resource, such as an entity set, an entity, a property, $count or $metadata, and returns it as an
     * Olingo client object.
     *
     * @param edm                 the Edm (entity data model) of the service. The component sets it: it reads $metadata
     *                            of the service once and uses it for every call, so a value given here is replaced.
     * @param resourcePath        the OData resource path, relative to the serviceUri, for example People or
     *                            People('russellwhyte')/Trips. When keyPredicate is set, it is appended in parentheses.
     * @param queryParams         the OData query options to add to the request URL, such as $filter, $top or $expand.
     *                            Endpoint options and CamelOlingo4.* headers that are not options of the component are
     *                            added to them as well.
     * @param endpointHttpHeaders HTTP headers to add to this request. They replace the headers of the same name from
     *                            the httpHeaders option and those that the component sets, such as Accept.
     * @param responseHandler     the callback that receives the result. The producer and the consumer set it, so a
     *                            value given here is replaced.
     */
    <T> void read(
            Edm edm, String resourcePath, Map<String, String> queryParams, Map<String, String> endpointHttpHeaders,
            Olingo4ResponseHandler<T> responseHandler);

    /**
     * Reads an OData resource and returns the response body unparsed, as an InputStream.
     *
     * @param edm                 the Edm (entity data model) of the service. The component sets it: it reads $metadata
     *                            of the service once and uses it for every call, so a value given here is replaced.
     * @param resourcePath        the OData resource path, relative to the serviceUri, for example People or
     *                            People('russellwhyte')/Trips. When keyPredicate is set, it is appended in parentheses.
     * @param queryParams         the OData query options to add to the request URL, such as $filter, $top or $expand.
     *                            Endpoint options and CamelOlingo4.* headers that are not options of the component are
     *                            added to them as well.
     * @param endpointHttpHeaders HTTP headers to add to this request. They replace the headers of the same name from
     *                            the httpHeaders option and those that the component sets, such as Accept.
     * @param responseHandler     the callback that receives the response body. The producer and the consumer set it, so
     *                            a value given here is replaced.
     */
    void uread(
            Edm edm, String resourcePath, Map<String, String> queryParams, Map<String, String> endpointHttpHeaders,
            Olingo4ResponseHandler<InputStream> responseHandler);

    /**
     * Deletes an OData entity with HTTP DELETE, with the ETag of the entity in an If-Match header when it has one, and
     * returns the HTTP status code of the response.
     *
     * @param resourcePath        the resource path of the entity to delete, with its key, for example
     *                            People('russellwhyte'). When keyPredicate is set, it is appended in parentheses.
     * @param endpointHttpHeaders HTTP headers to add to this request. They replace the headers of the same name from
     *                            the httpHeaders option and those that the component sets, such as Accept.
     * @param responseHandler     the callback that receives the HTTP status code. The producer and the consumer set it,
     *                            so a value given here is replaced.
     */
    void delete(
            String resourcePath, Map<String, String> endpointHttpHeaders,
            Olingo4ResponseHandler<HttpStatusCode> responseHandler);

    /**
     * Creates an OData entity with HTTP POST to its entity set and returns the entity that the service created.
     *
     * @param edm                 the Edm (entity data model) of the service. The component sets it: it reads $metadata
     *                            of the service once and uses it for every call, so a value given here is replaced.
     * @param resourcePath        the resource path of the entity set to create the entity in, for example People
     * @param endpointHttpHeaders HTTP headers to add to this request. They replace the headers of the same name from
     *                            the httpHeaders option and those that the component sets, such as Accept.
     * @param data                the entity to create, as an Olingo ClientEntity or as a JSON String, which is sent as
     *                            application/json.
     * @param responseHandler     the callback that receives the created entity, or the HTTP status code when the
     *                            response has no content. The producer and the consumer set it, so a value given here
     *                            is replaced.
     */
    <T> void create(
            Edm edm, String resourcePath, Map<String, String> endpointHttpHeaders, Object data,
            Olingo4ResponseHandler<T> responseHandler);

    /**
     * Replaces an OData entity with HTTP PUT, with the ETag of the entity in an If-Match header when it has one.
     *
     * @param edm                 the Edm (entity data model) of the service. The component sets it: it reads $metadata
     *                            of the service once and uses it for every call, so a value given here is replaced.
     * @param resourcePath        the resource path of the entity to replace, with its key, for example
     *                            People('russellwhyte'). When keyPredicate is set, it is appended in parentheses.
     * @param endpointHttpHeaders HTTP headers to add to this request. They replace the headers of the same name from
     *                            the httpHeaders option and those that the component sets, such as Accept.
     * @param data                the new content of the entity, as an Olingo ClientEntity or as a JSON String, which is
     *                            sent as application/json.
     * @param responseHandler     the callback that receives the entity of the response, or the HTTP status code when it
     *                            has no content. The producer and the consumer set it, so a value given here is
     *                            replaced.
     */
    <T> void update(
            Edm edm, String resourcePath, Map<String, String> endpointHttpHeaders, Object data,
            Olingo4ResponseHandler<T> responseHandler);

    /**
     * Updates the given properties of an OData entity with HTTP PATCH, with the ETag of the entity in an If-Match
     * header when it has one.
     *
     * @param edm                 the Edm (entity data model) of the service. The component sets it: it reads $metadata
     *                            of the service once and uses it for every call, so a value given here is replaced.
     * @param resourcePath        the resource path of the entity to update, with its key, for example
     *                            People('russellwhyte'). When keyPredicate is set, it is appended in parentheses.
     * @param endpointHttpHeaders HTTP headers to add to this request. They replace the headers of the same name from
     *                            the httpHeaders option and those that the component sets, such as Accept.
     * @param data                the properties to change, as an Olingo ClientEntity or as a JSON String, which is sent
     *                            as application/json.
     * @param responseHandler     the callback that receives the entity of the response, or the HTTP status code when it
     *                            has no content. The producer and the consumer set it, so a value given here is
     *                            replaced.
     */
    <T> void patch(
            Edm edm, String resourcePath, Map<String, String> endpointHttpHeaders, Object data,
            Olingo4ResponseHandler<T> responseHandler);

    /**
     * Updates the given properties of an OData entity with the HTTP MERGE method, with the ETag of the entity in an
     * If-Match header when it has one.
     *
     * @param edm                 the Edm (entity data model) of the service. The component sets it: it reads $metadata
     *                            of the service once and uses it for every call, so a value given here is replaced.
     * @param resourcePath        the resource path of the entity to update, with its key, for example
     *                            People('russellwhyte'). When keyPredicate is set, it is appended in parentheses.
     * @param endpointHttpHeaders HTTP headers to add to this request. They replace the headers of the same name from
     *                            the httpHeaders option and those that the component sets, such as Accept.
     * @param data                the properties to change, as an Olingo ClientEntity or as a JSON String, which is sent
     *                            as application/json.
     * @param responseHandler     the callback that receives the entity of the response, or the HTTP status code when it
     *                            has no content. The producer and the consumer set it, so a value given here is
     *                            replaced.
     */
    <T> void merge(
            Edm edm, String resourcePath, Map<String, String> endpointHttpHeaders, Object data,
            Olingo4ResponseHandler<T> responseHandler);

    /**
     * Sends several requests in one OData batch request and returns one response per request.
     *
     * @param edm                 the Edm (entity data model) of the service. The component sets it: it reads $metadata
     *                            of the service once and uses it for every call, so a value given here is replaced.
     * @param endpointHttpHeaders HTTP headers to add to this request. They replace the headers of the same name from
     *                            the httpHeaders option and those that the component sets, such as Accept.
     * @param data                the requests to send, in this order, as a List of Olingo4BatchRequest:
     *                            Olingo4BatchQueryRequest to read and Olingo4BatchChangeRequest to create, update,
     *                            patch, merge or delete.
     * @param responseHandler     the callback that receives the list of Olingo4BatchResponse. The producer and the
     *                            consumer set it, so a value given here is replaced.
     */
    void batch(
            Edm edm, Map<String, String> endpointHttpHeaders, Object data,
            Olingo4ResponseHandler<List<Olingo4BatchResponse>> responseHandler);

    /**
     * Calls an OData action with HTTP POST and returns the entity of the response.
     *
     * @param edm                 the Edm (entity data model) of the service. The component sets it: it reads $metadata
     *                            of the service once and uses it for every call, so a value given here is replaced.
     * @param resourcePath        the resource path of the action, relative to the serviceUri
     * @param endpointHttpHeaders HTTP headers to add to this request. They replace the headers of the same name from
     *                            the httpHeaders option and those that the component sets, such as Accept.
     * @param data                the parameters of the action, as an Olingo ClientEntity or as a JSON String, which is
     *                            sent as application/json. When it is null, the request has an empty body.
     * @param responseHandler     the callback that receives the entity of the response, or the HTTP status code when it
     *                            has no content. The producer and the consumer set it, so a value given here is
     *                            replaced.
     */
    <T> void action(
            Edm edm, String resourcePath, Map<String, String> endpointHttpHeaders, Object data,
            Olingo4ResponseHandler<T> responseHandler);
}
