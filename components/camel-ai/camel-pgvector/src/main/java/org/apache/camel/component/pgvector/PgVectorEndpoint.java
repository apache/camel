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

import javax.sql.DataSource;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Store, delete and search vector embeddings in a PostgreSQL table with the pgvector extension.
 */
@UriEndpoint(
             firstVersion = "4.19.0",
             scheme = PgVector.SCHEME,
             title = "PGVector",
             syntax = "pgvector:collection",
             producerOnly = true,
             category = {
                     Category.DATABASE,
                     Category.AI
             },
             headersClass = PgVectorHeaders.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.LIST, Carrier.NULL },
                                  byOption = {
                                          @BodyType.When(option = "action", value = "UPSERT", carriers = Carrier.LIST),
                                          @BodyType.When(option = "action", value = "SIMILARITY_SEARCH",
                                                         carriers = Carrier.LIST),
                                          @BodyType.When(option = "action", value = "CREATE_TABLE", carriers = Carrier.ANY),
                                          @BodyType.When(option = "action", value = "CREATE_INDEX", carriers = Carrier.ANY),
                                          @BodyType.When(option = "action", value = "DROP_TABLE", carriers = Carrier.ANY),
                                          @BodyType.When(option = "action", value = "DELETE", carriers = Carrier.ANY),
                                          @BodyType.When(option = "action", value = "DELETE_BY_FILTER",
                                                         carriers = Carrier.ANY) },
                                  description = "By the action in the action option or the CamelPgVectorAction header: the vector as a"
                                                + " List of numbers, such as the List of Double a JSON array unmarshals to, or a float or"
                                                + " double array for UPSERT and SIMILARITY_SEARCH, with the id, text and metadata of UPSERT"
                                                + " in headers. UPSERT also takes a batch, a List of such vectors, such as a List of List of"
                                                + " Float or a List of float[], with the ids, texts and metadata of its rows in List headers."
                                                + " CREATE_TABLE, CREATE_INDEX, DROP_TABLE, DELETE and DELETE_BY_FILTER do not read the"
                                                + " body, DELETE takes the id from the CamelPgVectorRecordId header and DELETE_BY_FILTER the"
                                                + " SQL predicate from the deleteFilter option. Another body fails: the"
                                                + " pgvector:embeddings and pgvector:batch-embeddings data type transformers build the body"
                                                + " from the output of langchain4j-embeddings"),
           producerOut = @BodyType(value = { Carrier.VALUE, Carrier.TEXT, Carrier.LIST },
                                   byOption = {
                                           @BodyType.When(option = "action", value = "CREATE_TABLE", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "action", value = "CREATE_INDEX", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "action", value = "DROP_TABLE", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "action", value = "DELETE", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "action", value = "DELETE_BY_FILTER",
                                                          carriers = Carrier.VALUE, javaType = "java.lang.Integer"),
                                           @BodyType.When(option = "action", value = "UPSERT",
                                                          carriers = { Carrier.TEXT, Carrier.LIST }),
                                           @BodyType.When(option = "action", value = "SIMILARITY_SEARCH",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.util.Map<java.lang.String, java.lang.Object>>") },
                                   description = "By the action: a Boolean for CREATE_TABLE, CREATE_INDEX, DROP_TABLE and DELETE (false"
                                                 + " when no record had the id), the number of deleted rows as an Integer for"
                                                 + " DELETE_BY_FILTER, the record id as a String for UPSERT of a single vector, or the"
                                                 + " List of String of the ids of a batch, in the order of its vectors, and a List of Map"
                                                 + " with the keys id, text_content, metadata and distance for SIMILARITY_SEARCH"))
public class PgVectorEndpoint extends DefaultEndpoint {

    @Metadata(required = true)
    @UriPath(description = "The name of the table that holds the records. It must be a plain SQL identifier of letters,"
                           + " digits and underscores that does not start with a digit. CREATE_INDEX names the index"
                           + " after the table, followed by _embedding_idx.")
    private final String collection;

    @UriParam
    private PgVectorConfiguration configuration;

    @UriParam(label = "producer",
              description = "The SQL predicate of the rows that DELETE_BY_FILTER deletes, as the WHERE clause of its DELETE,"
                            + " such as metadata::jsonb->>'source' = ?, with the values of its ? placeholders in the"
                            + " CamelPgVectorFilterParams header. It is route configuration, which no header can set:"
                            + " DELETE_BY_FILTER fails when it is missing or blank, and when the CamelPgVectorFilter header"
                            + " is set. In an endpoint uri, write it on one line as RAW(...), which keeps its spaces, quotes"
                            + " and ? as they are. The other actions do not use it. WARNING: the producer appends the predicate to the SQL"
                            + " as it is: never build it from the data of a message, such as with toD, and pass such a value"
                            + " only in the CamelPgVectorFilterParams header, as this could lead to SQL injection and to the"
                            + " deletion of any row of the table.")
    private String deleteFilter;

    public PgVectorEndpoint(
                            String endpointUri,
                            Component component,
                            String collection,
                            PgVectorConfiguration configuration) {

        super(endpointUri, component);

        this.collection = collection;
        this.configuration = configuration;
    }

    public PgVectorConfiguration getConfiguration() {
        return configuration;
    }

    public String getCollection() {
        return collection;
    }

    public String getDeleteFilter() {
        return deleteFilter;
    }

    /**
     * The SQL predicate of the rows that DELETE_BY_FILTER deletes, as the WHERE clause of its DELETE, such as
     * metadata::jsonb-&gt;&gt;'source' = ?, with the values of its ? placeholders in the CamelPgVectorFilterParams
     * header. It is route configuration, which no header can set: DELETE_BY_FILTER fails when it is missing or blank,
     * and when the CamelPgVectorFilter header is set. In an endpoint uri, write it on one line as RAW(...), which keeps
     * its spaces, quotes and ? as they are. The other actions do not use it. WARNING: the producer appends the
     * predicate to the SQL as it is: never build it from the data of a message, such as with toD, and pass such a value
     * only in the CamelPgVectorFilterParams header, as this could lead to SQL injection and to the deletion of any row
     * of the table.
     */
    public void setDeleteFilter(String deleteFilter) {
        this.deleteFilter = deleteFilter;
    }

    public DataSource getDataSource() {
        return this.configuration.getDataSource();
    }

    @Override
    public Producer createProducer() throws Exception {
        return new PgVectorProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer is not implemented for this component");
    }

    @Override
    public void doStart() throws Exception {
        super.doStart();

        if (configuration.getDataSource() == null) {
            throw new IllegalArgumentException("DataSource must be configured on the pgvector component or endpoint");
        }
        // when the action comes from the CamelPgVectorAction header, the producer checks it for each message
        if (configuration.getAction() == PgVectorAction.DELETE_BY_FILTER && (deleteFilter == null || deleteFilter.isBlank())) {
            throw new IllegalArgumentException(
                    "The deleteFilter option of the endpoint is required with the DELETE_BY_FILTER action: it is the SQL"
                                               + " predicate of the rows to delete");
        }
    }
}
