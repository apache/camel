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
package org.apache.camel.component.couchbase;

import org.apache.camel.spi.Metadata;

/**
 * Couchbase Constants and default connection parameters
 */

public interface CouchbaseConstants {

    String COUCHBASE_URI_ERROR
            = "Invalid URI. Format must be of the form couchbase:http[s]://hostname[:port]?bucket=[bucket][&options...]";
    String COUCHBASE_PUT = "CCB_PUT";
    String COUCHBASE_GET = "CCB_GET";
    String COUCHBASE_DELETE = "CCB_DEL";
    String DEFAULT_DESIGN_DOCUMENT_NAME = "beer";
    String DEFAULT_VIEWNAME = "brewery_beers";
    /**
     * The key of the view row, as text: a key that is not a string, such as the compound key [2024, "orders"], as its
     * JSON text. Only with useView=true
     */
    @Metadata(label = "consumer", description = "The key of the view row, as text: a key that is not a string, such as the"
                                                + " compound key [2024, \"orders\"], as its JSON text. Only with useView=true",
              javaType = "String")
    String HEADER_KEY = "CamelCouchbaseKey";
    /**
     * The id of the document. The consumer sets it on each message, except for a row of a reduce view. The producer
     * works on the document with this id, else on the one of the key option, and leaves the header on the message
     */
    @Metadata(description = "The id of the document. The consumer sets it on each message, except for a row of a reduce view."
                            + " The producer works on the document with this id, else on the one of the key option, and"
                            + " leaves the header on the message",
              javaType = "String")
    String HEADER_ID = "CamelCouchbaseId";
    /**
     * The expiry of the document that CCB_PUT stores, in seconds. 0, the default, means the document does not expire
     */
    @Metadata(label = "producer",
              description = "The expiry of the document that CCB_PUT stores, in seconds. 0, the default, means"
                            + " the document does not expire",
              javaType = "Integer")
    String HEADER_TTL = "CamelCouchbaseTtl";
    /**
     * The name of the design document of the view query. Only with useView=true
     */
    @Metadata(label = "consumer", description = "The name of the design document of the view query. Only with useView=true",
              javaType = "String")
    String HEADER_DESIGN_DOCUMENT_NAME = "CamelCouchbaseDesignDocumentName";
    /**
     * The name of the view of the view query. Only with useView=true
     */
    @Metadata(label = "consumer", description = "The name of the view of the view query. Only with useView=true",
              javaType = "String")
    String HEADER_VIEWNAME = "CamelCouchbaseViewName";

    /**
     * Not a message header: the name of the ResumeAction bean that the consumer looks up in the registry when it starts
     * with a resume strategy
     */
    @Metadata(label = "consumer",
              description = "Not a message header: the name of the ResumeAction bean that the consumer looks up in the registry"
                            + " when it starts with a resume strategy",
              javaType = "String")
    String COUCHBASE_RESUME_ACTION = "CamelCqlResumeQuery";

    int DEFAULT_PRODUCER_RETRIES = 2;
    int DEFAULT_PAUSE_BETWEEN_RETRIES = 5000;
    int DEFAULT_COUCHBASE_PORT = 8091;
    int DEFAULT_TTL = 0;
    long DEFAULT_QUERY_TIMEOUT = 2500;
    long DEFAULT_CONNECT_TIMEOUT = 30000;

    String DEFAULT_CONSUME_PROCESSED_STRATEGY = "none";

}
