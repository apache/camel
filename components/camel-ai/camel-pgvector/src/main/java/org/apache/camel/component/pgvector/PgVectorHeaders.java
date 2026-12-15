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
package org.apache.camel.component.pgvector;

import org.apache.camel.spi.Metadata;

public final class PgVectorHeaders {

    private PgVectorHeaders() {
    }

    /**
     * The action that the producer performs. It replaces the action option.
     */
    @Metadata(description = "The action that the producer performs. It replaces the action option.",
              javaType = "String",
              enums = "CREATE_TABLE,CREATE_INDEX,DROP_TABLE,UPSERT,DELETE,DELETE_BY_FILTER,SIMILARITY_SEARCH")
    public static final String ACTION = "CamelPgVectorAction";

    /**
     * The id of the record, of at most 36 characters. UPSERT of a single vector inserts the record with this id or
     * replaces it, and uses a random UUID when the header is not set. DELETE requires it. UPSERT of a batch with this
     * header fails: a batch takes its ids from CamelPgVectorRecordIds, also a batch of one.
     */
    @Metadata(description = "The id of the record, of at most 36 characters. UPSERT of a single vector inserts the record"
                            + " with this id or replaces it, and uses a random UUID when the header is not set. DELETE"
                            + " requires it. UPSERT of a batch with this header fails: a batch takes its ids from"
                            + " CamelPgVectorRecordIds, also a batch of one.",
              javaType = "String")
    public static final String RECORD_ID = "CamelPgVectorRecordId";

    /**
     * The maximum number of results to return for similarity search.
     */
    @Metadata(description = "The maximum number of results to return for similarity search.",
              javaType = "Integer", defaultValue = "3")
    public static final String QUERY_TOP_K = "CamelPgVectorQueryTopK";

    /**
     * The text that UPSERT of a single vector stores in the text_content column of the record. UPSERT of a batch with
     * this header fails: a batch takes its texts from CamelPgVectorTextContents, also a batch of one.
     */
    @Metadata(description = "The text that UPSERT of a single vector stores in the text_content column of the record."
                            + " UPSERT of a batch with this header fails: a batch takes its texts from"
                            + " CamelPgVectorTextContents, also a batch of one.",
              javaType = "String")
    public static final String TEXT_CONTENT = "CamelPgVectorTextContent";

    /**
     * The metadata that UPSERT stores in the metadata column of the record, a TEXT column. For a batch, it is the
     * metadata of every row that has none in the CamelPgVectorMetadatas header, such as the source of the chunks of a
     * document. The producer does not check the value; the pgvector:embeddings transformer sets it as a JSON object.
     */
    @Metadata(description = "The metadata that UPSERT stores in the metadata column of the record, a TEXT column. For a"
                            + " batch, it is the metadata of every row that has none in the CamelPgVectorMetadatas header,"
                            + " such as the source of the chunks of a document. The producer does not check the value; the"
                            + " pgvector:embeddings transformer sets it as a JSON object.",
              javaType = "String")
    public static final String METADATA = "CamelPgVectorMetadata";

    /**
     * The ids of the rows of a batch UPSERT, a List with one id of at most 36 characters per vector of the body, in the
     * same order. A missing header, or a null element, gets a random UUID. The ids must be distinct. A single vector
     * with this header fails.
     */
    @Metadata(description = "The ids of the rows of a batch UPSERT, a List with one id of at most 36 characters per vector of"
                            + " the body, in the same order. A missing header, or a null element, gets a random UUID. The"
                            + " ids must be distinct. A single vector with this header fails.",
              javaType = "java.util.List<String>")
    public static final String RECORD_IDS = "CamelPgVectorRecordIds";

    /**
     * The texts of the rows of a batch UPSERT, a List with one text per vector of the body, in the same order, such as
     * the chunks that were embedded. A null element stores no text. A single vector with this header fails.
     */
    @Metadata(description = "The texts of the rows of a batch UPSERT, a List with one text per vector of the body, in the"
                            + " same order, such as the chunks that were embedded. A null element stores no text. A single"
                            + " vector with this header fails.",
              javaType = "java.util.List<String>")
    public static final String TEXT_CONTENTS = "CamelPgVectorTextContents";

    /**
     * The metadata of the rows of a batch UPSERT, a List with one value per vector of the body, in the same order. A
     * row whose element is null takes the CamelPgVectorMetadata header, if set. The pgvector:batch-embeddings
     * transformer sets the metadata of the text segments of langchain4j-embeddings, as JSON objects, and removes the
     * header for openai embeddings, which give no metadata per text. A single vector with this header fails.
     */
    @Metadata(description = "The metadata of the rows of a batch UPSERT, a List with one value per vector of the body, in"
                            + " the same order. A row whose element is null takes the CamelPgVectorMetadata header, if set."
                            + " The pgvector:batch-embeddings transformer sets the metadata of the text segments of"
                            + " langchain4j-embeddings, as JSON objects, and removes the header for openai embeddings, which"
                            + " give no metadata per text. A single vector with this header fails.",
              javaType = "java.util.List<String>")
    public static final String METADATAS = "CamelPgVectorMetadatas";

    /**
     * The SQL predicate of SIMILARITY_SEARCH, as its WHERE clause. It reads the id, text_content and metadata columns,
     * such as metadata::jsonb-&gt;&gt;'category' = ?, with the values of its ? placeholders in the
     * CamelPgVectorFilterParams header. DELETE_BY_FILTER fails when it is set: its predicate is the deleteFilter
     * endpoint option. WARNING: the producer appends the predicate to the SQL as it is: set it in the route, and pass a
     * value from a message only as a parameter, never in the predicate, as this could lead to SQL injection.
     */
    @Metadata(description = "The SQL predicate of SIMILARITY_SEARCH, as its WHERE clause. It reads the id, text_content"
                            + " and metadata columns, such as metadata::jsonb->>'category' = ?, with the values of its ?"
                            + " placeholders in the CamelPgVectorFilterParams header. DELETE_BY_FILTER fails when it is"
                            + " set: its predicate is the deleteFilter endpoint option."
                            + " WARNING: the producer appends the predicate to the SQL as it is: set it in the route, and"
                            + " pass a value from a message only as a parameter, never in the predicate, as this could"
                            + " lead to SQL injection.",
              javaType = "String")
    public static final String FILTER = "CamelPgVectorFilter";

    /**
     * The values of the ? placeholders of the CamelPgVectorFilter header of SIMILARITY_SEARCH, or of the deleteFilter
     * option of DELETE_BY_FILTER, in order. For example the filter text_content LIKE ? AND
     * metadata::jsonb-&gt;&gt;'category' = ? with the List ["%hello%", "science"]. SIMILARITY_SEARCH binds it only when
     * the CamelPgVectorFilter header is set. DELETE_BY_FILTER fails when it is not a List or an array.
     */
    @Metadata(description = "The values of the ? placeholders of the CamelPgVectorFilter header of SIMILARITY_SEARCH, or of"
                            + " the deleteFilter option of DELETE_BY_FILTER, in order. For example the filter text_content"
                            + " LIKE ? AND metadata::jsonb->>'category' = ? with the List [\"%hello%\", \"science\"]."
                            + " SIMILARITY_SEARCH binds it only when the CamelPgVectorFilter header is set."
                            + " DELETE_BY_FILTER fails when it is not a List or an array.",
              javaType = "java.util.List")
    public static final String FILTER_PARAMS = "CamelPgVectorFilterParams";

}
