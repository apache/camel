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

import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.NoSuchHeaderException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28229: DELETE_BY_FILTER deletes the rows that the SQL predicate of the CamelPgVectorFilter header matches, with
 * the values of CamelPgVectorFilterParams bound, and returns how many it deleted. Without a predicate it deletes
 * nothing. The DataSource has no database: it records the statements.
 */
class PgVectorDeleteByFilterTest extends CamelTestSupport {

    @Test
    void deletesTheRowsOfThePredicateWithItsBoundValues() {
        RecordingDataSource db = new RecordingDataSource(true, null, 3);

        Exchange result = send(db, "pgvector:items?action=DELETE_BY_FILTER",
                Map.of(PgVectorHeaders.FILTER, "metadata::jsonb->>'source' = ? AND text_content LIKE ?",
                        PgVectorHeaders.FILTER_PARAMS, List.of("doc-1", "%chunk%")));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(3);
        assertThat(db.sql).containsExactly("DELETE FROM items WHERE metadata::jsonb->>'source' = ? AND text_content LIKE ?");
        assertThat(db.rows).containsExactly(Map.of(1, "doc-1", 2, "%chunk%"));
    }

    @Test
    void theActionHeaderSelectsIt() {
        RecordingDataSource db = new RecordingDataSource(true, null, 0);

        Exchange result = send(db, "pgvector:items",
                Map.of(PgVectorHeaders.ACTION, "DELETE_BY_FILTER", PgVectorHeaders.FILTER, "id LIKE 'doc-1#%'"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(0);
        assertThat(db.sql).containsExactly("DELETE FROM items WHERE id LIKE 'doc-1#%'");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " \t\n" })
    void withoutAPredicateNothingIsDeleted(String filter) {
        RecordingDataSource db = new RecordingDataSource(true, null, 3);

        Exchange result = send(db, "pgvector:items?action=DELETE_BY_FILTER",
                filter == null ? Map.of() : Map.of(PgVectorHeaders.FILTER, filter));

        assertThat(result.getException()).isInstanceOf(NoSuchHeaderException.class)
                .hasMessageContaining("DELETE_BY_FILTER requires the SQL predicate of the rows to delete in the"
                                      + " CamelPgVectorFilter header");
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void theValuesOfThePredicateMustBeAList() {
        // a value that is not a List would otherwise be ignored, and the predicate run without it
        RecordingDataSource db = new RecordingDataSource(true, null, 3);

        Exchange result = send(db, "pgvector:items?action=DELETE_BY_FILTER",
                Map.of(PgVectorHeaders.FILTER, "metadata::jsonb->>'source' = 'doc-1'", PgVectorHeaders.FILTER_PARAMS, 5));

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelPgVectorFilterParams header is a java.lang.Integer, but it must be a List or an array of"
                            + " the values of the ? placeholders of the CamelPgVectorFilter header, in order");
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void theValuesOfThePredicateCanBeAnArray() {
        RecordingDataSource db = new RecordingDataSource(true, null, 2);

        Exchange result = send(db, "pgvector:items?action=DELETE_BY_FILTER",
                Map.of(PgVectorHeaders.FILTER, "metadata::jsonb->>'page' IN (?, ?)", PgVectorHeaders.FILTER_PARAMS,
                        new int[] { 1, 2 }));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(2);
        assertThat(db.rows).containsExactly(Map.of(1, 1, 2, 2));
    }

    @Test
    void thePredicateMustBeText() {
        // the result of a Camel predicate would otherwise become the SQL predicate true, which matches every row
        RecordingDataSource db = new RecordingDataSource(true, null, 3);

        Exchange result = send(db, "pgvector:items?action=DELETE_BY_FILTER", Map.of(PgVectorHeaders.FILTER, true));

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelPgVectorFilter header is a java.lang.Boolean, but it must be the SQL predicate of the"
                            + " rows to delete, as a String");
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void deleteByIdKeepsItsBooleanAndIgnoresTheFilter() {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange result = send(db, "pgvector:items?action=DELETE",
                Map.of(PgVectorHeaders.RECORD_ID, "item-1", PgVectorHeaders.FILTER, "true"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(Boolean.TRUE);
        assertThat(db.sql).containsExactly("DELETE FROM items WHERE id = ?");
    }

    private Exchange send(RecordingDataSource db, String uri, Map<String, Object> headers) {
        context.getRegistry().bind("db", db.dataSource());
        return fluentTemplate.to(uri + (uri.contains("?") ? "&" : "?") + "dataSource=#db")
                .withHeaders(headers)
                .request(Exchange.class);
    }
}
