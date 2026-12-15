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
package org.apache.camel.component.ibm.watson.discovery;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
public class WatsonDiscoveryConfiguration implements Cloneable {

    @UriParam(label = "security", security = "secret",
              description = "The IBM Cloud API key to authenticate with. The IamAuthenticator of the IBM Cloud SDK exchanges"
                            + " it for an IAM access token. Starting the endpoint fails without it.")
    @Metadata(required = true)
    private String apiKey;

    @UriParam(label = "common",
              description = "The URL of the IBM Watson Discovery service instance, as shown in its service credentials, such"
                            + " as https://api.us-south.discovery.watson.cloud.ibm.com/instances/{instance-id}. When not set,"
                            + " the IBM Watson SDK takes it from its external configuration (such as the DISCOVERY_URL"
                            + " environment variable), or else uses https://api.us-south.discovery.watson.cloud.ibm.com.")
    private String serviceUrl;

    @UriParam(label = "common",
              description = "The ID of the IBM Watson Discovery project that every operation acts on, as shown on the"
                            + " Integrate and deploy page of the project. Starting the endpoint fails without it.")
    @Metadata(required = true)
    private String projectId;

    @UriParam(label = "common", defaultValue = "2023-03-31",
              description = "The version of the IBM Watson Discovery v2 API to use: a release date in YYYY-MM-DD format,"
                            + " sent as the version query parameter of every request.")
    private String version = "2023-03-31";

    @UriParam(label = "producer",
              description = "The operation to perform. query runs a natural language query on the project, listCollections"
                            + " lists the collections of the project, createCollection creates the collection named by the"
                            + " CamelIBMWatsonDiscoveryCollectionName header, and deleteCollection deletes a collection."
                            + " addDocument uploads the message body as a new document of a collection, updateDocument"
                            + " replaces the document of the CamelIBMWatsonDiscoveryDocumentId header (or adds one with"
                            + " that ID), and deleteDocument deletes that document. The CamelIBMWatsonDiscoveryOperation"
                            + " header overrides it, and processing a message fails when neither is set.")
    private WatsonDiscoveryOperations operation;

    @UriParam(label = "producer",
              description = "The ID of the collection to act on, used when the CamelIBMWatsonDiscoveryCollectionId header"
                            + " is not set. deleteCollection, addDocument, updateDocument and deleteDocument fail without"
                            + " one. query searches only this collection, or all the collections of the project when none"
                            + " is set. listCollections and createCollection do not use it.")
    private String collectionId;

    public String getApiKey() {
        return apiKey;
    }

    /**
     * The IBM Cloud API key to authenticate with. The IamAuthenticator of the IBM Cloud SDK exchanges it for an IAM
     * access token. Starting the endpoint fails without it.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getServiceUrl() {
        return serviceUrl;
    }

    /**
     * The URL of the IBM Watson Discovery service instance, as shown in its service credentials, such as
     * https://api.us-south.discovery.watson.cloud.ibm.com/instances/{instance-id}. When not set, the IBM Watson SDK
     * takes it from its external configuration (such as the DISCOVERY_URL environment variable), or else uses
     * https://api.us-south.discovery.watson.cloud.ibm.com.
     */
    public void setServiceUrl(String serviceUrl) {
        this.serviceUrl = serviceUrl;
    }

    public String getProjectId() {
        return projectId;
    }

    /**
     * The ID of the IBM Watson Discovery project that every operation acts on, as shown on the Integrate and deploy
     * page of the project. Starting the endpoint fails without it.
     */
    public void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    public String getVersion() {
        return version;
    }

    /**
     * The version of the IBM Watson Discovery v2 API to use: a release date in YYYY-MM-DD format, sent as the version
     * query parameter of every request.
     */
    public void setVersion(String version) {
        this.version = version;
    }

    public WatsonDiscoveryOperations getOperation() {
        return operation;
    }

    /**
     * The operation to perform. query runs a natural language query on the project, listCollections lists the
     * collections of the project, createCollection creates the collection named by the
     * CamelIBMWatsonDiscoveryCollectionName header, and deleteCollection deletes a collection. addDocument uploads the
     * message body as a new document of a collection, updateDocument replaces the document of the
     * CamelIBMWatsonDiscoveryDocumentId header (or adds one with that ID), and deleteDocument deletes that document.
     * The CamelIBMWatsonDiscoveryOperation header overrides it, and processing a message fails when neither is set.
     */
    public void setOperation(WatsonDiscoveryOperations operation) {
        this.operation = operation;
    }

    public String getCollectionId() {
        return collectionId;
    }

    /**
     * The ID of the collection to act on, used when the CamelIBMWatsonDiscoveryCollectionId header is not set.
     * deleteCollection, addDocument, updateDocument and deleteDocument fail without one. query searches only this
     * collection, or all the collections of the project when none is set. listCollections and createCollection do not
     * use it.
     */
    public void setCollectionId(String collectionId) {
        this.collectionId = collectionId;
    }

    public WatsonDiscoveryConfiguration copy() {
        try {
            return (WatsonDiscoveryConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
