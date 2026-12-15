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
import ca.uhn.fhir.rest.gclient.IPatchExecutable;
import org.hl7.fhir.instance.model.api.IIdType;

/**
 * API for the patch operation, which applies a patch to a resource on the server.
 */
public class FhirPatch {

    private final IGenericClient client;

    public FhirPatch(IGenericClient client) {
        this.client = client;
    }

    /**
     * Applies the patch to the resource that matches the given search URL (a conditional patch).
     *
     * @param  url             the search URL of the resource to patch, of the form [ResourceType]?[Parameters], such as
     *                         Patient?identifier=123
     * @param  patchBody       the patch document: a JSON Patch (RFC 6902) array or an XML Patch (RFC 5261) document;
     *                         the type is detected from the text
     * @param  preferReturn    the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                         resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                         OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link MethodOutcome}
     */
    public MethodOutcome patchByUrl(
            String patchBody, String url, PreferReturnEnum preferReturn, Map<ExtraParameters, Object> extraParameters) {
        IPatchExecutable patchExecutable = client.patch().withBody(patchBody).conditionalByUrl(url);
        if (preferReturn != null) {
            patchExecutable.prefer(preferReturn);
        }
        ExtraParameters.process(extraParameters, patchExecutable);
        return patchExecutable.execute();
    }

    /**
     * Applies the patch to the resource with the given ID.
     *
     * @param  patchBody       the patch document: a JSON Patch (RFC 6902) array or an XML Patch (RFC 5261) document;
     *                         the type is detected from the text
     * @param  id              the ID of the resource, with its resource type, such as Patient/123
     * @param  preferReturn    the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                         resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                         OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link MethodOutcome}
     */
    public MethodOutcome patchById(
            String patchBody, IIdType id, PreferReturnEnum preferReturn, Map<ExtraParameters, Object> extraParameters) {
        IPatchExecutable patchExecutable = client.patch().withBody(patchBody).withId(id);
        if (preferReturn != null) {
            patchExecutable.prefer(preferReturn);
        }
        ExtraParameters.process(extraParameters, patchExecutable);
        return patchExecutable.execute();
    }

    /**
     * Applies the patch to the resource with the given ID.
     *
     * @param  patchBody       the patch document: a JSON Patch (RFC 6902) array or an XML Patch (RFC 5261) document;
     *                         the type is detected from the text
     * @param  stringId        the ID of the resource, with its resource type, such as Patient/123
     * @param  preferReturn    the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                         resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                         OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link MethodOutcome}
     */
    public MethodOutcome patchById(
            String patchBody, String stringId, PreferReturnEnum preferReturn, Map<ExtraParameters, Object> extraParameters) {
        IPatchExecutable patchExecutable = client.patch().withBody(patchBody).withId(stringId);
        if (preferReturn != null) {
            patchExecutable.prefer(preferReturn);
        }
        ExtraParameters.process(extraParameters, patchExecutable);
        return patchExecutable.execute();
    }

}
