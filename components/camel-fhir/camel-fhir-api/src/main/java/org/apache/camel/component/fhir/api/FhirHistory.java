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

import java.util.Date;
import java.util.Map;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IHistoryTyped;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.instance.model.api.IPrimitiveType;

/**
 * API for the history operation, which fetches the versions of resources.
 */
public class FhirHistory {

    private final IGenericClient client;

    public FhirHistory(IGenericClient client) {
        this.client = client;
    }

    /**
     * Fetches the history of all the resources on the server.
     *
     * @param  returnType      the Bundle class of the FHIR version to return the history in, such as
     *                         org.hl7.fhir.r4.model.Bundle
     * @param  count           the maximum number of resource versions to return (the _count parameter), or null to let
     *                         the server decide
     * @param  cutoff          the time from which to return the resource versions: only those created at or after it
     *                         (the _since parameter), or null for all versions
     * @param  iCutoff         the same as cutoff, as a FHIR instant or dateTime type, or null
     * @param  <T>             extends {@link IBaseBundle}
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link IBaseBundle}
     */
    public <T extends IBaseBundle> T onServer(
            Class<T> returnType, Integer count, Date cutoff, IPrimitiveType<Date> iCutoff,
            Map<ExtraParameters, Object> extraParameters) {
        IHistoryTyped<T> tiHistoryTyped = client.history().onServer().returnBundle(returnType);
        processOptionalParams(count, cutoff, iCutoff, tiHistoryTyped);
        ExtraParameters.process(extraParameters, tiHistoryTyped);
        return tiHistoryTyped.execute();
    }

    /**
     * Fetches the history of all the resources of the given type.
     *
     * @param  resourceType    the resource type, as a class such as org.hl7.fhir.r4.model.Patient
     * @param  returnType      the Bundle class of the FHIR version to return the history in, such as
     *                         org.hl7.fhir.r4.model.Bundle
     * @param  count           the maximum number of resource versions to return (the _count parameter), or null to let
     *                         the server decide
     * @param  cutoff          the time from which to return the resource versions: only those created at or after it
     *                         (the _since parameter), or null for all versions
     * @param  iCutoff         the same as cutoff, as a FHIR instant or dateTime type, or null
     * @param  <T>             extends {@link IBaseBundle}
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link IBaseBundle}
     */
    public <T extends IBaseBundle> T onType(
            Class<IBaseResource> resourceType, Class<T> returnType, Integer count, Date cutoff,
            IPrimitiveType<Date> iCutoff, Map<ExtraParameters, Object> extraParameters) {
        IHistoryTyped<T> tiHistoryTyped = client.history().onType(resourceType).andReturnBundle(returnType);
        processOptionalParams(count, cutoff, iCutoff, tiHistoryTyped);
        ExtraParameters.process(extraParameters, tiHistoryTyped);
        return tiHistoryTyped.execute();
    }

    /**
     * Fetches the history of the given resource.
     *
     * @param  id                       the ID of the resource, with its resource type, such as Patient/123
     * @param  returnType               the Bundle class of the FHIR version to return the history in, such as
     *                                  org.hl7.fhir.r4.model.Bundle
     * @param  count                    the maximum number of resource versions to return (the _count parameter), or
     *                                  null to let the server decide
     * @param  cutoff                   the time from which to return the resource versions: only those created at or
     *                                  after it (the _since parameter), or null for all versions
     * @param  iCutoff                  the same as cutoff, as a FHIR instant or dateTime type, or null
     * @param  <T>                      extends {@link IBaseBundle}
     * @param  extraParameters          extra settings of the request, as a map from ExtraParameters to their values:
     *                                  encodeJson, encodeXml, cacheControlDirective, subsetElements, encodingEnum,
     *                                  preferredResponseType, preferredResponseTypes, prettyPrint and summaryEnum. A
     *                                  producer also takes each of them from a header named CamelFhir. followed by its
     *                                  name, such as CamelFhir.encodeJson. May be null
     * @throws IllegalArgumentException If <code>id</code> does not contain at least a resource type and ID
     * @return                          the {@link IBaseBundle}
     */
    public <T extends IBaseBundle> T onInstance(
            IIdType id, Class<T> returnType, Integer count, Date cutoff, IPrimitiveType<Date> iCutoff,
            Map<ExtraParameters, Object> extraParameters) {
        IHistoryTyped<T> tiHistoryTyped = client.history().onInstance(id).andReturnBundle(returnType);
        processOptionalParams(count, cutoff, iCutoff, tiHistoryTyped);
        ExtraParameters.process(extraParameters, tiHistoryTyped);
        return tiHistoryTyped.execute();
    }

    private <T extends IBaseBundle> void processOptionalParams(
            Integer count, Date theCutoff, IPrimitiveType<Date> cutoff, IHistoryTyped<T> tiHistoryTyped) {
        if (count != null) {
            tiHistoryTyped.count(count);
        }
        if (theCutoff != null) {
            tiHistoryTyped.since(theCutoff);
        }
        if (cutoff != null) {
            tiHistoryTyped.since(cutoff);
        }
    }

}
