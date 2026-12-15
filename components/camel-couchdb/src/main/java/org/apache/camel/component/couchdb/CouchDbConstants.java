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
package org.apache.camel.component.couchdb;

import org.apache.camel.spi.Metadata;

/**
 *
 */
public interface CouchDbConstants {

    /**
     * The name of the database the change came from.
     */
    @Metadata(label = "consumer", description = "The name of the database the change came from.", javaType = "String")
    String HEADER_DATABASE = "CamelCouchDbDatabase";
    /**
     * The update sequence (seq) of the change in the _changes feed of the database.
     */
    @Metadata(label = "consumer",
              description = "The update sequence (seq) of the change in the _changes feed of the database.",
              javaType = "String")
    String HEADER_SEQ = "CamelCouchDbSeq";
    /**
     * The document id. The consumer sets the id of the changed document. The producer reads it for the GET method, and
     * sets the id of the document it saved or deleted.
     */
    @Metadata(description = "The document id. The consumer sets the id of the changed document. The producer reads it"
                            + " for the GET method, and sets the id of the document it saved or deleted.",
              javaType = "String")
    String HEADER_DOC_ID = "CamelCouchDbId";
    /**
     * The new revision (_rev) of the document that the producer saved or deleted. The consumer does not set it: the
     * revisions of a change are in the changes field of its body.
     */
    @Metadata(description = "The new revision (_rev) of the document that the producer saved or deleted. The consumer"
                            + " does not set it: the revisions of a change are in the changes field of its body.",
              javaType = "String")
    String HEADER_DOC_REV = "CamelCouchDbRev";
    /**
     * The method. The consumer sets UPDATE for an insert or an update, and DELETE for a delete. The producer saves the
     * document of the body without this header or with UPDATE, deletes it with DELETE, reads the document of the
     * CamelCouchDbId header with GET, and fails with any other method.
     */
    @Metadata(description = "The method. The consumer sets UPDATE for an insert or an update, and DELETE for a delete."
                            + " The producer saves the document of the body without this header or with UPDATE, deletes it"
                            + " with DELETE, reads the document of the CamelCouchDbId header with GET, and fails with any"
                            + " other method.",
              javaType = "String")
    String HEADER_METHOD = "CamelCouchDbMethod";

    /**
     * Not a message header: the name of the ResumeAction bean that the consumer looks up in the registry when it
     * starts, for a resume strategy whose adapter is ResumeActionAware.
     */
    @Metadata(label = "consumer",
              description = "Not a message header: the name of the ResumeAction bean that the consumer looks up in"
                            + " the registry when it starts, for a resume strategy whose adapter is"
                            + " ResumeActionAware.",
              javaType = "String")
    String COUCHDB_RESUME_ACTION = "CamelCouchDbResumeAction";

}
