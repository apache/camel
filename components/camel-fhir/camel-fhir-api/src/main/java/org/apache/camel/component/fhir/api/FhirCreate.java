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
import ca.uhn.fhir.rest.gclient.ICreateTyped;
import org.hl7.fhir.instance.model.api.IBaseResource;

/**
 * API for the create operation, which creates a new resource on the server.
 */
public class FhirCreate {

    private final IGenericClient client;

    public FhirCreate(IGenericClient client) {
        this.client = client;
    }

    /**
     * Creates a resource on the server.
     *
     * @param  resource        the resource to create
     * @param  url             a search URL of the form [ResourceType]?[Parameters], such as Patient?identifier=123,
     *                         which makes it a conditional create: the server creates the resource only if no resource
     *                         matches the URL. May be null
     * @param  preferReturn    the value of the Prefer header, which asks the server what to return: REPRESENTATION (the
     *                         resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                         OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 The {@link MethodOutcome}
     */
    public MethodOutcome resource(
            IBaseResource resource, String url, PreferReturnEnum preferReturn, Map<ExtraParameters, Object> extraParameters) {
        ICreateTyped createTyped = client.create().resource(resource);
        processOptionalParams(url, preferReturn, createTyped);
        ExtraParameters.process(extraParameters, createTyped);
        return createTyped.execute();
    }

    /**
     * Creates a resource on the server.
     *
     * @param  resourceAsString the resource to create, as JSON or XML text
     * @param  url              a search URL of the form [ResourceType]?[Parameters], such as Patient?identifier=123,
     *                          which makes it a conditional create: the server creates the resource only if no resource
     *                          matches the URL. May be null
     * @param  preferReturn     the value of the Prefer header, which asks the server what to return: REPRESENTATION
     *                          (the resource, then available from MethodOutcome.getResource()), MINIMAL (nothing) or
     *                          OPERATION_OUTCOME (an OperationOutcome), or null to send no Prefer header
     * @param  extraParameters  extra settings of the request, as a map from ExtraParameters to their values:
     *                          encodeJson, encodeXml, cacheControlDirective, subsetElements, encodingEnum,
     *                          preferredResponseType, preferredResponseTypes, prettyPrint and summaryEnum. A producer
     *                          also takes each of them from a header named CamelFhir. followed by its name, such as
     *                          CamelFhir.encodeJson. May be null
     * @return                  The {@link MethodOutcome}
     */
    public MethodOutcome resource(
            String resourceAsString, String url, PreferReturnEnum preferReturn, Map<ExtraParameters, Object> extraParameters) {
        ICreateTyped createTyped = client.create().resource(resourceAsString);
        processOptionalParams(url, preferReturn, createTyped);
        ExtraParameters.process(extraParameters, createTyped);
        return createTyped.execute();
    }

    private void processOptionalParams(String theSearchUrl, PreferReturnEnum theReturn, ICreateTyped createTyped) {
        if (theSearchUrl != null) {
            createTyped.conditionalByUrl(theSearchUrl);
        }
        if (theReturn != null) {
            createTyped.prefer(theReturn);
        }
    }
}
