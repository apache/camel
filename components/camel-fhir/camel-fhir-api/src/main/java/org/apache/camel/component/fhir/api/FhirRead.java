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
package org.apache.camel.component.fhir.api;

import java.util.Map;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IReadExecutable;
import ca.uhn.fhir.rest.gclient.IReadIfNoneMatch;
import ca.uhn.fhir.rest.gclient.IReadTyped;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IIdType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * API to read a resource from the server, by its ID or by its URL.
 */
public class FhirRead {

    private static final Logger LOG = LoggerFactory.getLogger(FhirRead.class);
    private final IGenericClient client;

    public FhirRead(IGenericClient client) {
        this.client = client;
    }

    /**
     * Reads the resource with the given ID.
     *
     * @param resource         the resource type to read, as a class such as org.hl7.fhir.r4.model.Patient
     * @param id               the ID of the resource, such as Patient/123
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceById(
            Class<IBaseResource> resource, IIdType id, String ifVersionMatches,
            Boolean returnNull, IBaseResource returnResource, Boolean throwError,
            Map<ExtraParameters, Object> extraParameters) {
        IReadExecutable<IBaseResource> readExecutable = client.read().resource(resource).withId(id);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    /**
     * Reads the resource with the given ID.
     *
     * @param resourceClass    the name of the resource type to read, such as Patient
     * @param id               the ID of the resource, such as Patient/123
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceById(
            String resourceClass, IIdType id, String ifVersionMatches, Boolean returnNull,
            IBaseResource returnResource, Boolean throwError, Map<ExtraParameters, Object> extraParameters) {
        IReadExecutable<IBaseResource> readExecutable = client.read().resource(resourceClass).withId(id);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    /**
     * Reads the resource with the given ID.
     *
     * @param resource         the resource type to read, as a class such as org.hl7.fhir.r4.model.Patient
     * @param stringId         the ID of the resource, such as 123
     * @param version          the version of the resource to read, or null to read the newest version
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceById(
            Class<IBaseResource> resource, String stringId, String version, String ifVersionMatches,
            Boolean returnNull, IBaseResource returnResource, Boolean throwError,
            Map<ExtraParameters, Object> extraParameters) {
        IReadTyped<IBaseResource> readTyped = client.read().resource(resource);
        IReadExecutable<IBaseResource> readExecutable = readWithOptionalVersion(stringId, readTyped, version);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    /**
     * Reads the resource with the given ID.
     *
     * @param resourceClass    the name of the resource type to read, such as Patient
     * @param stringId         the ID of the resource, such as 123
     * @param version          the version of the resource to read, or null to read the newest version
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceById(
            String resourceClass, String stringId, String ifVersionMatches, String version,
            Boolean returnNull, IBaseResource returnResource, Boolean throwError,
            Map<ExtraParameters, Object> extraParameters) {
        IReadTyped<IBaseResource> resource = client.read().resource(resourceClass);
        IReadExecutable<IBaseResource> readExecutable = readWithOptionalVersion(stringId, resource, version);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    /**
     * Reads the resource with the given ID.
     *
     * @param resource         the resource type to read, as a class such as org.hl7.fhir.r4.model.Patient
     * @param longId           the ID of the resource, as a number
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceById(
            Class<IBaseResource> resource, Long longId, String ifVersionMatches,
            Boolean returnNull, IBaseResource returnResource, Boolean throwError,
            Map<ExtraParameters, Object> extraParameters) {
        IReadExecutable<IBaseResource> readExecutable = client.read().resource(resource).withId(longId);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    /**
     * Reads the resource with the given ID.
     *
     * @param resourceClass    the name of the resource type to read, such as Patient
     * @param longId           the ID of the resource, as a number
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceById(
            String resourceClass, Long longId, String ifVersionMatches, Boolean returnNull,
            IBaseResource returnResource, Boolean throwError, Map<ExtraParameters, Object> extraParameters) {
        IReadExecutable<IBaseResource> readExecutable = client.read().resource(resourceClass).withId(longId);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    /**
     * Reads the resource at the given absolute URL.
     *
     * @param resource         the resource type to read, as a class such as org.hl7.fhir.r4.model.Patient
     * @param iUrl             the absolute URL of the resource, such as http://example.com/fhir/Patient/123, as an
     *                         IIdType
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceByUrl(
            Class<IBaseResource> resource, IIdType iUrl, String ifVersionMatches,
            Boolean returnNull, IBaseResource returnResource, Boolean throwError,
            Map<ExtraParameters, Object> extraParameters) {
        IReadExecutable<IBaseResource> readExecutable = client.read().resource(resource).withUrl(iUrl);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    /**
     * Reads the resource at the given absolute URL.
     *
     * @param resourceClass    the name of the resource type to read, such as Patient
     * @param iUrl             the absolute URL of the resource, such as http://example.com/fhir/Patient/123, as an
     *                         IIdType
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceByUrl(
            String resourceClass, IIdType iUrl, String ifVersionMatches, Boolean returnNull,
            IBaseResource returnResource, Boolean throwError, Map<ExtraParameters, Object> extraParameters) {
        IReadExecutable<IBaseResource> readExecutable = client.read().resource(resourceClass).withUrl(iUrl);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    /**
     * Reads the resource at the given absolute URL.
     *
     * @param resource         the resource type to read, as a class such as org.hl7.fhir.r4.model.Patient
     * @param url              the absolute URL of the resource, such as http://example.com/fhir/Patient/123
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceByUrl(
            Class<IBaseResource> resource, String url, String ifVersionMatches,
            Boolean returnNull, IBaseResource returnResource, Boolean throwError,
            Map<ExtraParameters, Object> extraParameters) {
        IReadExecutable<IBaseResource> readExecutable = client.read().resource(resource).withUrl(url);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    /**
     * Reads the resource at the given absolute URL.
     *
     * @param resourceClass    the name of the resource type to read, such as Patient
     * @param url              the absolute URL of the resource, such as http://example.com/fhir/Patient/123
     * @param ifVersionMatches the version to send in an If-None-Match header. When it is the newest version on the
     *                         server, the server answers 304 Not Modified and the result depends on returnNull,
     *                         returnResource and throwError; when none of them is set, ifVersionMatches is ignored. May
     *                         be null
     * @param returnNull       true to return null when ifVersionMatches matches
     * @param returnResource   the resource to return when ifVersionMatches matches
     * @param throwError       true to throw a NotModifiedException when ifVersionMatches matches
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public IBaseResource resourceByUrl(
            String resourceClass, String url, String ifVersionMatches, Boolean returnNull,
            IBaseResource returnResource, Boolean throwError, Map<ExtraParameters, Object> extraParameters) {
        IReadExecutable<IBaseResource> readExecutable = client.read().resource(resourceClass).withUrl(url);
        ExtraParameters.process(extraParameters, readExecutable);
        return processOptionalParams(ifVersionMatches, returnNull, returnResource, throwError, readExecutable);
    }

    private IBaseResource processOptionalParams(
            String ifVersionMatches, Boolean returnNull, IBaseResource returnResource,
            Boolean throwError, IReadExecutable<IBaseResource> readExecutable) {
        if (ifVersionMatches != null) {
            // Only call ifVersionMatches() when at least one follow-up action is set,
            // because the call mutates the underlying request (adds If-None-Match header)
            // and would cause a NotModifiedException on execute() even when no action was intended.
            boolean hasAction = (returnNull != null && returnNull)
                    || returnResource != null
                    || Boolean.TRUE.equals(throwError);
            if (hasAction) {
                IReadIfNoneMatch<IBaseResource> tiReadIfNoneMatch = readExecutable.ifVersionMatches(ifVersionMatches);
                if (returnNull != null && returnNull) {
                    return tiReadIfNoneMatch.returnNull().execute();
                } else if (returnResource != null) {
                    return tiReadIfNoneMatch.returnResource(returnResource).execute();
                } else {
                    return tiReadIfNoneMatch.throwNotModifiedException().execute();
                }
            }
            LOG.warn("ifVersionMatches was set but no action (returnNull, returnResource, throwError) was specified, ignoring");
        }
        return readExecutable.execute();
    }

    private IReadExecutable<IBaseResource> readWithOptionalVersion(
            String stringId, IReadTyped<IBaseResource> resource, String version) {
        if (version != null) {
            return resource.withIdAndVersion(stringId, version);
        }
        return resource.withId(stringId);
    }
}
