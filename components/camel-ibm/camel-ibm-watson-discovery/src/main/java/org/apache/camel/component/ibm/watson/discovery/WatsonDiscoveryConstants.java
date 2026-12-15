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

import org.apache.camel.spi.Metadata;

public interface WatsonDiscoveryConstants {

    /**
     * The operation to perform, which overrides the operation option.
     */
    @Metadata(description = "The operation to perform, which overrides the operation option.",
              javaType = "org.apache.camel.component.ibm.watson.discovery.WatsonDiscoveryOperations")
    String OPERATION = "CamelIBMWatsonDiscoveryOperation";

    // Query parameters
    /**
     * The natural language query of the query operation. When not set, the message body is the query; a blank query
     * fails.
     */
    @Metadata(description = "The natural language query of the query operation. When not set, the message body is"
                            + " the query; a blank query fails.",
              javaType = "String")
    String QUERY = "CamelIBMWatsonDiscoveryQuery";

    /**
     * The number of results that the query operation returns. When not set, the default query settings of the project
     * apply.
     */
    @Metadata(description = "The number of results that the query operation returns. When not set, the default"
                            + " query settings of the project apply.",
              javaType = "Integer")
    String COUNT = "CamelIBMWatsonDiscoveryCount";

    /**
     * A filter in the Discovery Query Language for the query operation, such as enriched_text.entities.type:Company. It
     * runs before the natural language query, so only the documents that match it are searched.
     */
    @Metadata(description = "A filter in the Discovery Query Language for the query operation, such as"
                            + " enriched_text.entities.type:Company. It runs before the natural language query, so only"
                            + " the documents that match it are searched.",
              javaType = "String")
    String FILTER = "CamelIBMWatsonDiscoveryFilter";

    // Collection parameters
    /**
     * The ID of the collection to act on, which overrides the collectionId option. The query operation then searches
     * only this collection.
     */
    @Metadata(description = "The ID of the collection to act on, which overrides the collectionId option. The query"
                            + " operation then searches only this collection.",
              javaType = "String")
    String COLLECTION_ID = "CamelIBMWatsonDiscoveryCollectionId";

    /**
     * The name of the collection that the createCollection operation creates. Required by createCollection.
     */
    @Metadata(description = "The name of the collection that the createCollection operation creates. Required by"
                            + " createCollection.",
              javaType = "String")
    String COLLECTION_NAME = "CamelIBMWatsonDiscoveryCollectionName";

    /**
     * The description of the collection that the createCollection operation creates.
     */
    @Metadata(description = "The description of the collection that the createCollection operation creates.",
              javaType = "String")
    String COLLECTION_DESCRIPTION = "CamelIBMWatsonDiscoveryCollectionDescription";

    // Document parameters
    /**
     * The ID of the document that the updateDocument and deleteDocument operations act on; both fail without it. The
     * addDocument operation sets it to the ID of the added document.
     */
    @Metadata(description = "The ID of the document that the updateDocument and deleteDocument operations act on;"
                            + " both fail without it. The addDocument operation sets it to the ID of the added document.",
              javaType = "String")
    String DOCUMENT_ID = "CamelIBMWatsonDiscoveryDocumentId";

    /**
     * The content of the document that the addDocument and updateDocument operations upload, converted to an
     * InputStream. When not set, the message body is uploaded.
     */
    @Metadata(description = "The content of the document that the addDocument and updateDocument operations upload,"
                            + " converted to an InputStream. When not set, the message body is uploaded.",
              javaType = "java.io.InputStream")
    String DOCUMENT_FILE = "CamelIBMWatsonDiscoveryDocumentFile";

    /**
     * The filename of the document that the addDocument and updateDocument operations upload, document when not set.
     */
    @Metadata(description = "The filename of the document that the addDocument and updateDocument operations upload,"
                            + " document when not set.",
              javaType = "String")
    String DOCUMENT_FILENAME = "CamelIBMWatsonDiscoveryDocumentFilename";

    /**
     * The content type of the document that the addDocument and updateDocument operations upload, such as
     * application/pdf or application/json; application/octet-stream when not set.
     */
    @Metadata(description = "The content type of the document that the addDocument and updateDocument operations"
                            + " upload, such as application/pdf or application/json; application/octet-stream when not set.",
              javaType = "String")
    String DOCUMENT_CONTENT_TYPE = "CamelIBMWatsonDiscoveryDocumentContentType";
}
