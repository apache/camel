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

import ca.uhn.fhir.rest.api.MethodOutcome;
import ca.uhn.fhir.rest.api.PreferReturnEnum;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IUpdateExecutable;
import ca.uhn.fhir.rest.gclient.IUpdateTyped;
import org.apache.camel.util.ObjectHelper;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IIdType;

/**
 * API for the update operation, which updates a resource on the server.
 */
public class FhirUpdate {

    private final IGenericClient client;

    public FhirUpdate(IGenericClient client) {
        this.client = client;
    }

    /**
     * Updates the resource with the given ID, or with the ID of the resource when no ID is given.
     *
     * @param resource        the resource to update
     * @param id              the ID of the resource to update, such as Patient/123, or null to use the ID of the
     *                        resource
     * @param preferReturn    the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                        resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                        OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                        encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                        preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                        from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                        null
     */
    public MethodOutcome resource(
            IBaseResource resource, IIdType id, PreferReturnEnum preferReturn, Map<ExtraParameters, Object> extraParameters) {
        IUpdateTyped updateTyped = client.update().resource(resource);
        IUpdateExecutable updateExecutable = withOptionalId(id, updateTyped);
        ExtraParameters.process(extraParameters, updateExecutable);
        return processOptionalParam(preferReturn, updateExecutable);
    }

    /**
     * Updates the resource with the given ID, or with the ID of the resource when no ID is given.
     *
     * @param resourceAsString the resource to update, as JSON or XML text
     * @param id               the ID of the resource to update, such as Patient/123, or null to use the ID of the
     *                         resource
     * @param preferReturn     the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                         resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                         OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public MethodOutcome resource(
            String resourceAsString, IIdType id, PreferReturnEnum preferReturn, Map<ExtraParameters, Object> extraParameters) {
        IUpdateTyped updateTyped = client.update().resource(resourceAsString);
        IUpdateExecutable updateExecutable = withOptionalId(id, updateTyped);
        ExtraParameters.process(extraParameters, updateExecutable);
        return processOptionalParam(preferReturn, updateExecutable);
    }

    /**
     * Updates the resource with the given ID, or with the ID of the resource when no ID is given.
     *
     * @param resource        the resource to update
     * @param stringId        the ID of the resource to update, such as Patient/123, or null to use the ID of the
     *                        resource
     * @param preferReturn    the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                        resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                        OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                        encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                        preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                        from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                        null
     */
    public MethodOutcome resource(
            IBaseResource resource, String stringId, PreferReturnEnum preferReturn,
            Map<ExtraParameters, Object> extraParameters) {
        IUpdateTyped updateTyped = client.update().resource(resource);
        IUpdateExecutable updateExecutable = withOptionalId(stringId, updateTyped);
        ExtraParameters.process(extraParameters, updateExecutable);
        return processOptionalParam(preferReturn, updateExecutable);
    }

    /**
     * Updates the resource with the given ID, or with the ID of the resource when no ID is given.
     *
     * @param resourceAsString the resource to update, as JSON or XML text
     * @param stringId         the ID of the resource to update, such as Patient/123, or null to use the ID of the
     *                         resource
     * @param preferReturn     the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                         resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                         OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public MethodOutcome resource(
            String resourceAsString, String stringId, PreferReturnEnum preferReturn,
            Map<ExtraParameters, Object> extraParameters) {
        IUpdateTyped updateTyped = client.update().resource(resourceAsString);
        IUpdateExecutable updateExecutable = withOptionalId(stringId, updateTyped);
        ExtraParameters.process(extraParameters, updateExecutable);
        return processOptionalParam(preferReturn, updateExecutable);
    }

    /**
     * Updates the resource that matches the given search URL (a conditional update).
     *
     * @param resource        the resource to update
     * @param url             the search URL of the resource to update, of the form [ResourceType]?[Parameters], such as
     *                        Patient?identifier=123
     * @param preferReturn    the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                        resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                        OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                        encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                        preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                        from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                        null
     */
    public MethodOutcome resourceBySearchUrl(
            IBaseResource resource, String url, PreferReturnEnum preferReturn, Map<ExtraParameters, Object> extraParameters) {
        IUpdateExecutable updateExecutable = client.update().resource(resource).conditionalByUrl(url);
        ExtraParameters.process(extraParameters, updateExecutable);
        return processOptionalParam(preferReturn, updateExecutable);
    }

    /**
     * Updates the resource that matches the given search URL (a conditional update).
     *
     * @param resourceAsString the resource to update, as JSON or XML text
     * @param url              the search URL of the resource to update, of the form [ResourceType]?[Parameters], such
     *                         as Patient?identifier=123
     * @param preferReturn     the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                         resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                         OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param extraParameters  extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     */
    public MethodOutcome resourceBySearchUrl(
            String resourceAsString, String url, PreferReturnEnum preferReturn, Map<ExtraParameters, Object> extraParameters) {
        IUpdateExecutable updateExecutable = client.update().resource(resourceAsString).conditionalByUrl(url);
        ExtraParameters.process(extraParameters, updateExecutable);
        return processOptionalParam(preferReturn, updateExecutable);
    }

    private MethodOutcome processOptionalParam(PreferReturnEnum preferReturn, IUpdateExecutable updateExecutable) {
        if (preferReturn != null) {
            return updateExecutable.prefer(preferReturn).execute();
        }
        return updateExecutable.execute();
    }

    private IUpdateExecutable withOptionalId(IIdType id, IUpdateTyped updateTyped) {
        if (ObjectHelper.isNotEmpty(id)) {
            return updateTyped.withId(id);
        } else {
            return updateTyped;
        }
    }

    private IUpdateExecutable withOptionalId(String stringId, IUpdateTyped updateTyped) {
        if (ObjectHelper.isNotEmpty(stringId)) {
            return updateTyped.withId(stringId);
        } else {
            return updateTyped;
        }
    }
}
