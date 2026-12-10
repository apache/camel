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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-28229: DELETE_BY_FILTER deletes the rows that the SQL predicate of the deleteFilter endpoint option matches,
 * with the values of CamelPgVectorFilterParams bound, and returns how many it deleted. The predicate is route
 * configuration, which no header can set: without it, or with the CamelPgVectorFilter header, it deletes nothing. The
 * DataSource has no database: it records the statements.
 */
class PgVectorDeleteByFilterTest extends CamelTestSupport {

    // as in an endpoint uri of a route: RAW keeps the spaces, quotes, > and ? of the predicate as they are
    private static final String BY_SOURCE = "deleteFilter=RAW(metadata::jsonb->>'source' = ? AND text_content LIKE ?)";

    @Test
    void deletesTheRowsOfThePredicateOfTheEndpointWithItsBoundValues() {
        RecordingDataSource db = new RecordingDataSource(true, null, 3);

        Exchange result = send(db, "pgvector:items?action=DELETE_BY_FILTER&" + BY_SOURCE,
                Map.of(PgVectorHeaders.FILTER_PARAMS, List.of("doc-1", "%chunk%")));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(3);
        assertThat(db.sql).containsExactly("DELETE FROM items WHERE metadata::jsonb->>'source' = ? AND text_content LIKE ?");
        assertThat(db.rows).containsExactly(Map.of(1, "doc-1", 2, "%chunk%"));
    }

    @Test
    void theActionHeaderSelectsIt() {
        RecordingDataSource db = new RecordingDataSource(true, null, 0);

        Exchange result = send(db, "pgvector:items?deleteFilter=RAW(id LIKE 'doc-1#%')",
                Map.of(PgVectorHeaders.ACTION, "DELETE_BY_FILTER"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(0);
        assertThat(db.sql).containsExactly("DELETE FROM items WHERE id LIKE 'doc-1#%'");
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "&deleteFilter=", "&deleteFilter=RAW( )" })
    void withoutAPredicateOnTheEndpointNothingIsDeleted(String option) {
        // the action comes from the header, so the endpoint cannot check the option when it starts
        RecordingDataSource db = new RecordingDataSource(true, null, 3);

        Exchange result = send(db, "pgvector:items?action=UPSERT" + option,
                Map.of(PgVectorHeaders.ACTION, PgVectorAction.DELETE_BY_FILTER));

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("DELETE_BY_FILTER requires the SQL predicate of the rows to delete in the deleteFilter option of"
                            + " the endpoint: without one, it would delete every row of the table");
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void anEndpointOfTheActionWithoutAPredicateDoesNotStart() {
        RecordingDataSource db = new RecordingDataSource(true, null, 3);
        context.getRegistry().bind("db", db.dataSource());

        assertThatThrownBy(() -> context.getEndpoint("pgvector:items?action=DELETE_BY_FILTER&dataSource=#db"))
                .rootCause()
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The deleteFilter option of the endpoint is required with the DELETE_BY_FILTER action: it is"
                            + " the SQL predicate of the rows to delete");
        assertThat(db.connections).hasValue(0);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "true", "id = 'x'", "" })
    void theFilterHeaderFailsRatherThanBeingIgnored(String filter) {
        // a predicate from the message could delete any row: the header is never the predicate of a DELETE
        RecordingDataSource db = new RecordingDataSource(true, null, 3);
        Map<String, Object> headers = new HashMap<>();
        headers.put("camelPgVectorFilter", filter);
        headers.put(PgVectorHeaders.FILTER_PARAMS, List.of("doc-1", "%chunk%"));

        Exchange result = send(db, "pgvector:items?action=DELETE_BY_FILTER&" + BY_SOURCE, headers);

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("DELETE_BY_FILTER does not read the CamelPgVectorFilter header: its SQL predicate is the"
                            + " deleteFilter option of the endpoint, which no header can set. Remove the header, and pass"
                            + " the values of the predicate in the CamelPgVectorFilterParams header");
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void theValuesOfThePredicateMustBeAList() {
        // a value that is not a List would otherwise be ignored, and the predicate run without it
        RecordingDataSource db = new RecordingDataSource(true, null, 3);

        Exchange result = send(db, "pgvector:items?action=DELETE_BY_FILTER&" + BY_SOURCE,
                Map.of(PgVectorHeaders.FILTER_PARAMS, 5));

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelPgVectorFilterParams header is a java.lang.Integer, but it must be a List or an array of"
                            + " the values of the ? placeholders of the deleteFilter option, in order");
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void theValuesOfThePredicateCanBeAnArray() {
        RecordingDataSource db = new RecordingDataSource(true, null, 2);

        Exchange result
                = send(db, "pgvector:items?action=DELETE_BY_FILTER&deleteFilter=RAW(metadata::jsonb->>'page' IN (?, ?))",
                        Map.of(PgVectorHeaders.FILTER_PARAMS, new int[] { 1, 2 }));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(2);
        assertThat(db.sql).containsExactly("DELETE FROM items WHERE metadata::jsonb->>'page' IN (?, ?)");
        assertThat(db.rows).containsExactly(Map.of(1, 1, 2, 2));
    }

    @Test
    void deleteByIdKeepsItsBooleanAndIgnoresTheFilter() {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange result = send(db, "pgvector:items?action=DELETE&deleteFilter=true",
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
