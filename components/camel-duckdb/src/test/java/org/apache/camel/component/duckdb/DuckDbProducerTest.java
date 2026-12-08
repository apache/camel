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
package org.apache.camel.component.duckdb;

import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DuckDbProducerTest extends CamelTestSupport {

    private static String jdbcEndpoint(Path dbFile) {
        String jdbcUrl = "jdbc:duckdb:" + dbFile.toAbsolutePath();
        return "duckdb::memory:?jdbcUrl=" + URLEncoder.encode(jdbcUrl, StandardCharsets.UTF_8);
    }

    @Test
    void insertAndQueryRows(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");
        template.sendBody(uri + "&operation=insert&table=events", List.of(Map.of("id", 1, "name", "ada")));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = template.requestBody(uri + "&operation=query", "SELECT name FROM events", List.class);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("name")).isEqualTo("ada");
    }

    @Test
    void copyFromCsvFile(@TempDir Path tempDir) throws Exception {
        Path dbFile = tempDir.resolve("test.db");
        String uri = jdbcEndpoint(dbFile);
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");

        Path csv = tempDir.resolve("data.csv");
        Files.writeString(csv, "id,name\n2,bob\n");

        template.sendBody(uri + "&operation=copy&table=events&format=csv", csv.toFile());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = template.requestBody(uri + "&operation=query", "SELECT name FROM events WHERE id = 2",
                List.class);
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("bob");
    }

    @Test
    void copyFromPathBody(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");

        Path csv = tempDir.resolve("data.csv");
        Files.writeString(csv, "id,name\n3,carl\n");

        Long written = template.requestBody(uri + "&operation=copy&table=events", csv, Long.class);
        assertThat(written).isEqualTo(1L);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = template.requestBody(uri + "&operation=query", "SELECT name FROM events", List.class);
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("carl");
    }

    @Test
    void copyFromBytesBody(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");

        Path csv = tempDir.resolve("data.csv");
        Files.writeString(csv, "id,name\n4,dora\n");

        byte[] body = csv.toAbsolutePath().toString().getBytes(StandardCharsets.UTF_8);
        Long written = template.requestBody(uri + "&operation=copy&table=events", body, Long.class);
        assertThat(written).isEqualTo(1L);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = template.requestBody(uri + "&operation=query", "SELECT name FROM events", List.class);
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("dora");
    }

    @Test
    void copyWithoutPathFails(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));

        assertThatThrownBy(() -> template.sendBody(uri + "&operation=copy&table=events", null))
                .isInstanceOf(CamelExecutionException.class)
                .cause()
                .isInstanceOf(DuckDbException.class)
                .hasMessageContaining("File, Path, String or bytes");
    }

    @Test
    void queryOptionTakesPrecedenceOverBody(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");
        template.sendBody(uri + "&operation=execute", "INSERT INTO events VALUES (1, 'ada'), (2, 'bob')");

        String queryUri = uri + "&operation=query&query=" + URLEncoder.encode("SELECT name FROM events WHERE id = 1",
                StandardCharsets.UTF_8);

        // the query option is used, and the body is not read as SQL
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = template.requestBody(queryUri, "SELECT name FROM events WHERE id = 2", List.class);
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("ada");

        // the header takes precedence over the query option
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> headerRows = template.requestBodyAndHeader(queryUri, null, DuckDbConstants.QUERY,
                "SELECT name FROM events WHERE id = 2", List.class);
        assertThat(headerRows).extracting(row -> row.get("name")).containsExactly("bob");
    }

    @Test
    void executeReturnsUpdateCount(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");

        Long updated = template.requestBody(uri + "&operation=execute",
                "INSERT INTO events VALUES (1, 'ada'), (2, 'bob')", Long.class);
        assertThat(updated).isEqualTo(2L);
    }

    @Test
    void executeWithSelectHintsAtQueryOperation(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));

        assertThatThrownBy(() -> template.sendBody(uri + "&operation=execute", "SELECT 1"))
                .isInstanceOf(CamelExecutionException.class)
                .cause()
                .isInstanceOf(DuckDbException.class)
                .hasMessageContaining("operation=query");
    }

    @Test
    void queryWithDdlHintsAtExecuteOperation(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));

        assertThatThrownBy(() -> template.sendBody(uri + "&operation=query", "CREATE TABLE events (id INTEGER)"))
                .isInstanceOf(CamelExecutionException.class)
                .cause()
                .isInstanceOf(DuckDbException.class)
                .hasMessageContaining("operation=execute");
    }

    @Test
    void insertQuotesReservedIdentifiers(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE \"order\" (\"select\" INTEGER, \"group\" VARCHAR)");
        template.sendBody(uri + "&operation=insert&table=order", List.of(Map.of("select", 7, "group", "cli")));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows
                = template.requestBody(uri + "&operation=query", "SELECT \"group\" FROM \"order\"", List.class);
        assertThat(rows).extracting(row -> row.get("group")).containsExactly("cli");
    }

    @Test
    void insertKeepsQuotedMixedCaseColumnName(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, \"Name\" VARCHAR)");
        template.sendBody(uri + "&operation=insert&table=events", List.of(Map.of("id", 1, "\"Name\"", "ada")));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows
                = template.requestBody(uri + "&operation=query", "SELECT \"Name\" FROM events", List.class);
        assertThat(rows).extracting(row -> row.get("Name")).containsExactly("ada");
    }

    @Test
    void insertFailsWhenColumnNameIsNotOneQuotedIdentifier(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");

        assertThatThrownBy(() -> template.sendBody(uri + "&operation=insert&table=events",
                List.of(Map.of("id", 1, "\"name\"x", "ada"))))
                .isInstanceOf(CamelExecutionException.class)
                .hasRootCauseInstanceOf(DuckDbException.class)
                .rootCause().hasMessageContaining("\"name\"x")
                .hasMessageContaining("one quoted identifier");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows
                = template.requestBody(uri + "&operation=query", "SELECT count(*) AS total FROM events", List.class);
        assertThat(rows).extracting(row -> row.get("total")).containsExactly(0L);
    }

    @Test
    void copyFailsWhenTableHeaderIsNotOneQuotedIdentifier(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");

        Path csv = tempDir.resolve("data.csv");
        Files.writeString(csv, "id,name\n2,bob\n");

        assertThatThrownBy(() -> template.sendBodyAndHeader(uri + "&operation=copy&table=events&format=csv", csv.toFile(),
                DuckDbConstants.TABLE, "\"events\"x"))
                .isInstanceOf(CamelExecutionException.class)
                .hasRootCauseInstanceOf(DuckDbException.class)
                .rootCause().hasMessageContaining("one quoted identifier");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows
                = template.requestBody(uri + "&operation=query", "SELECT count(*) AS total FROM events", List.class);
        assertThat(rows).extracting(row -> row.get("total")).containsExactly(0L);
    }

    @Test
    void readOnlyPreventsWrites(@TempDir Path tempDir) throws Exception {
        Path dbFile = tempDir.resolve("readonly.db");
        try (Connection connection = DriverManager.getConnection("jdbc:duckdb:" + dbFile.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE events (id INTEGER, name VARCHAR)");
        }

        String uri = jdbcEndpoint(dbFile) + "&readOnly=true";

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows
                = template.requestBody(uri + "&operation=query", "SELECT count(*) AS total FROM events", List.class);
        assertThat(rows).hasSize(1);

        assertThatThrownBy(() -> template.sendBody(uri + "&operation=insert&table=events",
                List.of(Map.of("id", 1, "name", "ada"))))
                .rootCause()
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("read-only");
    }

    @Test
    void databasePathHeaderOverridesEndpointDatabaseWhenAllowed(@TempDir Path tempDir) throws Exception {
        Path otherDb = tempDir.resolve("other.db");
        createEventsDatabase(otherDb, "header-db");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:query-override")
                        .to("duckdb::memory:?operation=query&allowDatabasePathFromHeader=true");
            }
        });

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = template.requestBodyAndHeader(
                "direct:query-override",
                "SELECT name FROM events",
                DuckDbConstants.DATABASE_PATH,
                otherDb.toAbsolutePath().toString(),
                List.class);
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("header-db");
    }

    @Test
    void databasePathHeaderIsIgnoredByDefault(@TempDir Path tempDir) throws Exception {
        Path otherDb = tempDir.resolve("other.db");
        createEventsDatabase(otherDb, "header-db");
        Path endpointDb = tempDir.resolve("endpoint.db");
        createEventsDatabase(endpointDb, "endpoint-db");
        String uri = jdbcEndpoint(endpointDb);

        // the query runs on the database of the endpoint, not on the file that the header names
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = template.requestBodyAndHeader(uri + "&operation=query", "SELECT name FROM events",
                DuckDbConstants.DATABASE_PATH, otherDb.toAbsolutePath().toString(), List.class);
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("endpoint-db");
    }

    @Test
    void databasePathHeaderDoesNotCreateFileByDefault(@TempDir Path tempDir) throws Exception {
        Path headerDb = tempDir.resolve("created-by-header.db");
        String uri = jdbcEndpoint(tempDir.resolve("endpoint.db"));

        template.sendBodyAndHeader(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)",
                DuckDbConstants.DATABASE_PATH, headerDb.toAbsolutePath().toString());

        assertThat(headerDb).doesNotExist();
        // the statement ran on the database of the endpoint
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows
                = template.requestBody(uri + "&operation=query", "SELECT count(*) AS total FROM events", List.class);
        assertThat(rows).extracting(row -> row.get("total")).containsExactly(0L);
    }

    @Test
    void operationHeaderOverridesEndpointOperation(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));

        // the endpoint is configured for execute, the header switches it to ping
        Object result = template.requestBodyAndHeader(uri + "&operation=execute", "not sql",
                DuckDbConstants.OPERATION, "ping");

        assertThat(result).isEqualTo(true);
    }

    @Test
    void tableHeaderOverridesEndpointTable(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");
        template.sendBody(uri + "&operation=execute", "CREATE TABLE audit (id INTEGER, name VARCHAR)");

        template.sendBodyAndHeader(uri + "&operation=insert&table=events", List.of(Map.of("id", 1, "name", "ada")),
                DuckDbConstants.TABLE, "audit");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> audit = template.requestBody(uri + "&operation=query", "SELECT name FROM audit", List.class);
        assertThat(audit).extracting(row -> row.get("name")).containsExactly("ada");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> events
                = template.requestBody(uri + "&operation=query", "SELECT name FROM events", List.class);
        assertThat(events).isEmpty();
    }

    @Test
    void queryAsJsonSupportsDateTimestampAndUuidColumns(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));

        String json = template.requestBody(uri + "&operation=query&resultFormat=JSON",
                "SELECT DATE '2024-03-05' AS d, TIMESTAMP '2024-03-05 10:11:12' AS ts,"
                                                                                       + " UUID '123e4567-e89b-12d3-a456-426614174000' AS id,"
                                                                                       + " [1, 2] AS l, {'a': 1} AS s",
                String.class);

        assertThat(json).contains("\"d\":\"2024-03-05\"")
                .contains("\"ts\":\"2024-03-05T10:11:12\"")
                .contains("\"id\":\"123e4567-e89b-12d3-a456-426614174000\"")
                .contains("\"l\":[1,2]")
                .contains("\"s\":{\"a\":1}");
    }

    @Test
    void queryAsJsonEncodesBlobAsBase64(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));

        String json = template.requestBody(uri + "&operation=query&resultFormat=JSON",
                "SELECT 'abc'::BLOB AS b", String.class);

        assertThat(json).contains("\"b\":\"YWJj\"");
    }

    @Test
    void queryAsJsonKeepsSecondsAndOffsets(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));

        String json = template.requestBody(uri + "&operation=query&resultFormat=JSON",
                "SELECT TIMESTAMP '2024-03-05 10:11:00' AS ts, TIME '10:11:00' AS t,"
                                                                                       + " TIMESTAMPTZ '2024-03-05 10:11:00+00' AS tstz,"
                                                                                       + " TIMETZ '10:11:00+00' AS ttz",
                String.class);

        assertThat(json).contains("\"ts\":\"2024-03-05T10:11:00\"")
                .contains("\"t\":\"10:11:00\"")
                .containsPattern("\"tstz\":\"2024-03-05T\\d\\d:11:00[Z+-]")
                .contains("\"ttz\":\"10:11:00Z\"");
    }

    @Test
    void insertFailsWhenLaterRowHasDifferentKeys(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");

        assertThatThrownBy(() -> template.sendBody(uri + "&operation=insert&table=events",
                List.of(Map.of("id", 1), Map.of("id", 2, "name", "bob"))))
                .isInstanceOf(CamelExecutionException.class)
                .hasRootCauseInstanceOf(DuckDbException.class)
                .rootCause().hasMessageStartingWith("Insert row 1 has different columns than row 0")
                .hasMessageContaining("instead of [id]");
    }

    @Test
    void insertFailsWhenLaterElementIsNotAMap(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");

        assertThatThrownBy(() -> template.sendBody(uri + "&operation=insert&table=events",
                List.of(Map.of("id", 1), "not a map")))
                .isInstanceOf(CamelExecutionException.class)
                .hasRootCauseInstanceOf(DuckDbException.class)
                .hasRootCauseMessage("Insert body must be a List of Map entries when using operation=insert");
    }

    @Test
    void unknownOperationHeaderListsValidValues(@TempDir Path tempDir) {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));

        assertThatThrownBy(() -> template.sendBodyAndHeader(uri, "SELECT 1", "CamelDuckDbOperation", "bogus"))
                .isInstanceOf(CamelExecutionException.class)
                .hasRootCauseInstanceOf(DuckDbException.class)
                .hasRootCauseMessage("Unknown operation 'bogus', expected one of: EXECUTE, QUERY, INSERT, COPY, PING");
    }

    @Test
    void copyInfersFormatFromGzipAndJsonLinesExtensions(@TempDir Path tempDir) throws Exception {
        String uri = jdbcEndpoint(tempDir.resolve("test.db"));
        template.sendBody(uri + "&operation=execute", "CREATE TABLE events (id INTEGER, name VARCHAR)");

        Path gz = tempDir.resolve("data.csv.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(gz))) {
            out.write("id,name\n1,ada\n".getBytes(StandardCharsets.UTF_8));
        }
        Path jsonGz = tempDir.resolve("data.json.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(jsonGz))) {
            out.write("[{\"id\":4,\"name\":\"di\"}]".getBytes(StandardCharsets.UTF_8));
        }
        Path jsonl = tempDir.resolve("data.jsonl");
        Files.writeString(jsonl, "{\"id\":2,\"name\":\"bob\"}\n");
        Path jsonlGz = tempDir.resolve("data.jsonl.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(jsonlGz))) {
            out.write("{\"id\":5,\"name\":\"ed\"}\n".getBytes(StandardCharsets.UTF_8));
        }
        Path ndjsonGz = tempDir.resolve("data.ndjson.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(ndjsonGz))) {
            out.write("{\"id\":6,\"name\":\"flo\"}\n".getBytes(StandardCharsets.UTF_8));
        }
        Path ndjson = tempDir.resolve("data.ndjson");
        Files.writeString(ndjson, "{\"id\":3,\"name\":\"cy\"}\n");

        template.sendBody(uri + "&operation=copy&table=events", gz.toFile());
        template.sendBody(uri + "&operation=copy&table=events", jsonGz.toFile());
        template.sendBody(uri + "&operation=copy&table=events", jsonl.toFile());
        template.sendBody(uri + "&operation=copy&table=events", ndjson.toFile());
        template.sendBody(uri + "&operation=copy&table=events", jsonlGz.toFile());
        template.sendBody(uri + "&operation=copy&table=events", ndjsonGz.toFile());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows
                = template.requestBody(uri + "&operation=query", "SELECT name FROM events ORDER BY id", List.class);
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("ada", "bob", "cy", "di", "ed", "flo");
    }

    private static void createEventsDatabase(Path dbFile, String name) throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:duckdb:" + dbFile.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE events (id INTEGER, name VARCHAR)");
            statement.execute("INSERT INTO events VALUES (1, '" + name + "')");
        }
    }
}
