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
import ca.uhn.fhir.rest.gclient.IClientExecutable;
import org.hl7.fhir.instance.model.api.IBaseMetaType;
import org.hl7.fhir.instance.model.api.IIdType;

/**
 * API for the meta operations, which get, add and remove the tags, profiles and security labels of resources.
 */
public class FhirMeta {

    private final IGenericClient client;

    public FhirMeta(IGenericClient client) {
        this.client = client;
    }

    /**
     * Fetches the tags, profiles and security labels used on the whole server.
     *
     * @param  metaType        the Meta class of the FHIR version, such as org.hl7.fhir.r4.model.Meta
     * @param  <T>             extends {@link IBaseMetaType}
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link IBaseMetaType}
     */
    public <T extends IBaseMetaType> T getFromServer(Class<T> metaType, Map<ExtraParameters, Object> extraParameters) {
        IClientExecutable<IClientExecutable<?, T>, T> clientExecutable = client.meta().get(metaType).fromServer();
        ExtraParameters.process(extraParameters, clientExecutable);
        return clientExecutable.execute();
    }

    /**
     * Fetches the tags, profiles and security labels of the given resource.
     *
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @param  metaType        the Meta class of the FHIR version, such as org.hl7.fhir.r4.model.Meta
     * @param  id              the ID of the resource, with its resource type, such as Patient/123
     * @param  <T>             extends {@link IBaseMetaType}
     * @return                 the {@link IBaseMetaType}
     */
    public <T extends IBaseMetaType> T getFromResource(
            Class<T> metaType, IIdType id, Map<ExtraParameters, Object> extraParameters) {
        IClientExecutable<IClientExecutable<?, T>, T> clientExecutable = client.meta().get(metaType).fromResource(id);
        ExtraParameters.process(extraParameters, clientExecutable);
        return clientExecutable.execute();
    }

    /**
     * Fetches the tags, profiles and security labels used by the resources of the given type.
     *
     * @param  <T>             extends {@link IBaseMetaType}
     * @param  metaType        the Meta class of the FHIR version, such as org.hl7.fhir.r4.model.Meta
     * @param  resourceType    the resource type, such as Patient
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link IBaseMetaType}
     */
    public <T extends IBaseMetaType> T getFromType(
            Class<T> metaType, String resourceType, Map<ExtraParameters, Object> extraParameters) {
        IClientExecutable<IClientExecutable<?, T>, T> clientExecutable = client.meta().get(metaType).fromType(resourceType);
        ExtraParameters.process(extraParameters, clientExecutable);
        return clientExecutable.execute();
    }

    /**
     * Adds the tags, profiles and security labels of the given meta to the resource, without removing any.
     *
     * @param  <T>             extends {@link IBaseMetaType}
     * @param  id              the ID of the resource, with its resource type, such as Patient/123
     * @param  meta            the meta with the tags, profiles and security labels to add
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link IBaseMetaType}
     */
    public <T extends IBaseMetaType> T add(T meta, IIdType id, Map<ExtraParameters, Object> extraParameters) {
        IClientExecutable<IClientExecutable<?, T>, T> clientExecutable = client.meta().add().onResource(id).meta(meta);
        ExtraParameters.process(extraParameters, clientExecutable);
        return clientExecutable.execute();
    }

    /**
     * Removes the tags, profiles and security labels of the given meta from the resource.
     *
     * @param  <T>             extends {@link IBaseMetaType}
     * @param  id              the ID of the resource, with its resource type, such as Patient/123
     * @param  meta            the meta with the tags, profiles and security labels to remove
     * @param  extraParameters extra settings of the request, as a map from ExtraParameters to their values: encodeJson,
     *                         encodeXml, cacheControlDirective, subsetElements, encodingEnum, preferredResponseType,
     *                         preferredResponseTypes, prettyPrint and summaryEnum. A producer also takes each of them
     *                         from a header named CamelFhir. followed by its name, such as CamelFhir.encodeJson. May be
     *                         null
     * @return                 the {@link IBaseMetaType}
     */
    public <T extends IBaseMetaType> T delete(T meta, IIdType id, Map<ExtraParameters, Object> extraParameters) {
        IClientExecutable<IClientExecutable<?, T>, T> clientExecutable = client.meta().delete().onResource(id).meta(meta);
        ExtraParameters.process(extraParameters, clientExecutable);
        return clientExecutable.execute();
    }
}
