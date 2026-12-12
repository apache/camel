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
package org.apache.camel.component.mongodb;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class MongoDbConstants {

    @Metadata(label = "producer", description = "The operation to run, instead of the operation option.",
              javaType = "org.apache.camel.component.mongodb.MongoDbOperation or String")
    public static final String OPERATION_HEADER = "CamelMongoDbOperation";
    @Metadata(label = "producer findById findOneByQuery",
              description = "Set by the findById and findOneByQuery operations: 1 when they found a document, 0 otherwise.",
              javaType = "Integer")
    public static final String RESULT_TOTAL_SIZE = "CamelMongoDbResultTotalSize";
    @Metadata(label = "producer findAll findDistinct aggregate",
              description = "The number of documents that findAll or aggregate returned in a List (not with"
                            + " outputType=MongoIterable), or the number of values that findDistinct returned.",
              javaType = "Integer")
    public static final String RESULT_PAGE_SIZE = "CamelMongoDbResultPageSize";
    @Metadata(label = "producer",
              description = "The query filter of the findAll, findOneByQuery, count, update, findOneAndUpdate and"
                            + " findOneAndReplace operations, instead of the body (update and findOneAndUpdate then take"
                            + " the update from the body). For save, it is combined with the filter on the _id, for"
                            + " example to give the shard key.",
              javaType = "org.bson.conversions.Bson")
    public static final String CRITERIA = "CamelMongoDbCriteria";
    @Metadata(label = "producer", description = "The projection: the fields of the documents that the find operations return.",
              javaType = "org.bson.conversions.Bson")
    public static final String FIELDS_PROJECTION = "CamelMongoDbFieldsProjection";
    @Metadata(label = "producer findAll aggregate", description = "The number of documents per batch that the server returns.",
              javaType = "Integer")
    public static final String BATCH_SIZE = "CamelMongoDbBatchSize";
    @Metadata(label = "producer findAll", description = "The number of documents that findAll skips.",
              javaType = "Integer")
    public static final String NUM_TO_SKIP = "CamelMongoDbNumToSkip";
    public static final String INSERT_RECORDS_AFFECTED = "CamelMongoDbInsertRecordsAffected";
    @Metadata(label = "producer update",
              description = "Whether the update operation updates all the documents that match the filter, instead of"
                            + " the first one.",
              javaType = "Boolean")
    public static final String MULTIUPDATE = "CamelMongoDbMultiUpdate";
    @Metadata(label = "producer update",
              description = "Whether the update, findOneAndUpdate and findOneAndReplace operations insert a"
                            + " document when none matches the filter.",
              javaType = "Boolean")
    public static final String UPSERT = "CamelMongoDbUpsert";
    @Metadata(label = "producer", description = "The number of documents that update modified or remove deleted.",
              javaType = "long")
    public static final String RECORDS_AFFECTED = "CamelMongoDbRecordsAffected";
    @Metadata(label = "producer", description = "The number of documents that matched the filter of update.",
              javaType = "long")
    public static final String RECORDS_MATCHED = "CamelMongoDbRecordsMatched";
    @Metadata(label = "producer",
              description = "The sort order of the findAll, findOneByQuery, findOneAndDelete, findOneAndReplace and"
                            + " findOneAndUpdate operations.",
              javaType = "org.bson.conversions.Bson or org.bson.Document")
    public static final String SORT_BY = "CamelMongoDbSortBy";
    @Metadata(description = "The name of the database. The producer uses it instead of the database option when dynamicity"
                            + " is enabled. The consumer sets it to the database of the endpoint.",
              javaType = "String")
    public static final String DATABASE = "CamelMongoDbDatabase";
    @Metadata(description = "The name of the collection. The producer uses it instead of the collection option when"
                            + " dynamicity is enabled. The consumer sets it to the collection of the endpoint.",
              javaType = "String")
    public static final String COLLECTION = "CamelMongoDbCollection";
    @Metadata(label = "producer",
              description = "The indexes to create on the collection of the CamelMongoDbCollection header, instead of"
                            + " those of collectionIndex. The producer creates each index once per collection, and again"
                            + " after it is restarted. Used only when dynamicity is enabled.",
              javaType = "List<org.bson.conversions.Bson>")
    public static final String COLLECTION_INDEX = "CamelMongoDbCollectionIndex";
    @Metadata(label = "producer findAll", description = "The maximum number of documents that findAll returns.",
              javaType = "Integer")
    public static final String LIMIT = "CamelMongoDbLimit";
    @Metadata(label = "consumer", description = "Set to true by the consumer on the messages it creates.",
              javaType = "Boolean")
    public static final String FROM_TAILABLE = "CamelMongoDbTailable";
    @Metadata(label = "producer",
              description = "The result of the insert, save, update or remove operation, when writeResultAsHeader is enabled.",
              javaType = "Object")
    public static final String WRITERESULT = "CamelMongoWriteResult";
    @Metadata(label = "producer",
              description = "The _id of the document that insert or save wrote, or a List of the _id values when"
                            + " insert wrote a List of documents.",
              javaType = "Object or List<Object>")
    public static final String OID = "CamelMongoOid";
    @Metadata(label = "producer", description = "The name of the field whose distinct values findDistinct returns.",
              javaType = "String")
    public static final String DISTINCT_QUERY_FIELD = "CamelMongoDbDistinctQueryField";
    @Metadata(label = "producer findAll findById findOneByQuery aggregate",
              description = "Whether the server may write temporary files to disk for the findAll, findById,"
                            + " findOneByQuery and aggregate operations (allowDiskUse). The find operations need MongoDB"
                            + " 4.4 or later for it.",
              javaType = "Boolean")
    public static final String ALLOW_DISK_USE = "CamelMongoDbAllowDiskUse";
    @Metadata(label = "producer bulkWrite",
              description = "Whether bulkWrite runs the writes in order and stops at the first error (true), or in any"
                            + " order and goes on after an error (false).",
              javaType = "Boolean", defaultValue = "TRUE")
    public static final String BULK_ORDERED = "CamelMongoDbBulkOrdered";
    @Metadata(label = "consumer changeStreams",
              description = """
                      The _id of the document created or modified by the insert, replace, delete or update operation
                      (i.e. CRUD operations). It is an org.bson.types.ObjectId when MongoDB generated the id, and
                      otherwise the id in its natural Java type: a String, a number, or a Document for a compound key.
                      The header is absent on the events that do not belong to a single document, such as invalidate,
                      drop, rename and dropDatabase.""",
              javaType = "Object")
    public static final String MONGO_ID = "_id"; // default id field
    @Metadata(label = "consumer changeStreams", description = """
            The type of operation that occurred. Can
            be any of the following values: insert, delete, replace, update, drop, rename, dropDatabase, invalidate.""",
              javaType = "String")
    public static final String STREAM_OPERATION_TYPE = "CamelMongoDbStreamOperationType";
    @Metadata(label = "consumer changeStreams",
              description = "The position of the event in the change stream, as an org.apache.camel.resume.Resumable"
                            + " whose key is the route ID and the collection, and whose offset is the resume token of"
                            + " the event in JSON. Set on each event that has a resume token, for the resumable EIP"
                            + " to store the position.",
              javaType = "org.apache.camel.resume.Resumable")
    public static final String OFFSET = Exchange.OFFSET;

    @Metadata(label = "producer update one and return",
              description = "Whether findOneAndUpdate and findOneAndReplace return the document as it was before the"
                            + " change (BEFORE, the default) or after it (AFTER).",
              javaType = "com.mongodb.client.model.ReturnDocument")
    public static final String RETURN_DOCUMENT = "CamelMongoDbReturnDocumentType";

    @Metadata(label = "producer update one and options",
              description = "The options of the driver for findOneAndUpdate, findOneAndReplace or findOneAndDelete"
                            + " (FindOneAndUpdateOptions, FindOneAndReplaceOptions or FindOneAndDeleteOptions). When"
                            + " set, the CamelMongoDbUpsert, CamelMongoDbSortBy, CamelMongoDbFieldsProjection and"
                            + " CamelMongoDbReturnDocumentType headers are ignored.",
              javaType = "Object")
    public static final String OPTIONS = "CamelMongoDbOperationOption";

    private MongoDbConstants() {
    }

}
