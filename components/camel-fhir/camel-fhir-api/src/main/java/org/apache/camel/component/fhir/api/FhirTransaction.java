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

import java.util.List;
import java.util.Map;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.ITransactionTyped;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.instance.model.api.IBaseResource;

/**
 * API for sending a transaction (collection of resources) to the server to be executed as a single unit.
 */
public class FhirTransaction {

    private final IGenericClient client;

    public FhirTransaction(IGenericClient client) {
        this.client = client;
    }

    /**
     * Sends the given resources as a transaction.
     *
     * @param  resources       the resources of the transaction
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link IBaseResource}s
     */
    public List<IBaseResource> withResources(List<IBaseResource> resources, Map<ExtraParameters, Object> extraParameters) {
        ITransactionTyped<List<IBaseResource>> transactionTyped = client.transaction().withResources(resources);
        ExtraParameters.process(extraParameters, transactionTyped);
        return transactionTyped.execute();
    }

    /**
     * Sends the given transaction Bundle.
     *
     * @param  bundle          the transaction Bundle to send
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link IBaseBundle}
     */
    public IBaseBundle withBundle(IBaseBundle bundle, Map<ExtraParameters, Object> extraParameters) {
        ITransactionTyped<IBaseBundle> transactionTyped = client.transaction().withBundle(bundle);
        ExtraParameters.process(extraParameters, transactionTyped);
        return transactionTyped.execute();
    }

    /**
     * Sends the given transaction Bundle.
     *
     * @param  stringBundle    the transaction Bundle to send, as JSON or XML text. The response is then returned as
     *                         text
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link IBaseBundle} as string
     */
    public String withBundle(String stringBundle, Map<ExtraParameters, Object> extraParameters) {
        ITransactionTyped<String> transactionTyped = client.transaction().withBundle(stringBundle);
        ExtraParameters.process(extraParameters, transactionTyped);
        return transactionTyped.execute();
    }
}
