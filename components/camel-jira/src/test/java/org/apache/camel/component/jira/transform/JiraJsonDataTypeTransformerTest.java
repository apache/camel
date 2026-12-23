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
package org.apache.camel.component.jira.transform;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.atlassian.jira.rest.client.api.domain.BasicComponent;
import com.atlassian.jira.rest.client.api.domain.BasicPriority;
import com.atlassian.jira.rest.client.api.domain.BasicUser;
import com.atlassian.jira.rest.client.api.domain.Comment;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.IssueType;
import com.atlassian.jira.rest.client.api.domain.Status;
import com.atlassian.jira.rest.client.api.domain.User;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JiraJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "jira:application-json";

    private static final DateTime CREATED = new DateTime(2026, 1, 15, 10, 30, 0, DateTimeZone.UTC);
    private static final DateTime UPDATED = new DateTime(2026, 2, 20, 14, 45, 30, 123, DateTimeZone.UTC);

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final JiraJsonDataTypeTransformer transformer = new JiraJsonDataTypeTransformer();

    @Test
    void shouldTransformIssue() throws Exception {
        Issue issue = issue("CAMEL-28371", "Add jira application-json transformer", "Transform Jira payloads to JSON",
                new Status(null, 1L, "Open", "Open", null, null), new BasicPriority(null, 2L, "Major"),
                new IssueType(null, 1L, "New Feature", false, "New Feature", null),
                user("jdoe", "Jane Doe", "jane@example.com"),
                user("asmith", "Alice Smith", "alice@example.com"), CREATED, UPDATED, Set.of("json", "transformer"),
                List.of(component("camel-jira"), component("camel-core")));
        Exchange exchange = transform(issue);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("CAMEL-28371", json.get("key"));
        assertEquals("Add jira application-json transformer", json.get("summary"));
        assertEquals("Transform Jira payloads to JSON", json.get("description"));
        assertEquals("Open", json.get("status"));
        assertEquals("Major", json.get("priority"));
        assertEquals("New Feature", json.get("issuetype"));
        assertEquals(Map.of("displayName", "Jane Doe", "emailAddress", "jane@example.com"), json.get("assignee"));
        assertEquals(Map.of("displayName", "Alice Smith", "emailAddress", "alice@example.com"), json.get("reporter"));
        assertEquals("2026-01-15T10:30:00.000Z", json.get("created"));
        assertEquals("2026-02-20T14:45:30.123Z", json.get("updated"));
        // labels is a Set: its iteration order is not guaranteed
        assertEquals(Set.of("json", "transformer"), new HashSet<>((List<?>) json.get("labels")));
        assertEquals(List.of("camel-jira", "camel-core"), json.get("components"));
        assertEquals(12, json.size());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformIssueWithMissingFields() throws Exception {
        Issue issue = issue("CAMEL-1", "Minimal issue", null, null, null, null, null, null, null, null, null, null);
        Exchange exchange = transform(issue);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("CAMEL-1", json.get("key"));
        assertEquals("Minimal issue", json.get("summary"));
        assertTrue(json.containsKey("description"));
        assertNull(json.get("description"));
        assertTrue(json.containsKey("status"));
        assertNull(json.get("status"));
        assertTrue(json.containsKey("priority"));
        assertNull(json.get("priority"));
        assertTrue(json.containsKey("issuetype"));
        assertNull(json.get("issuetype"));
        assertTrue(json.containsKey("assignee"));
        assertNull(json.get("assignee"));
        assertTrue(json.containsKey("reporter"));
        assertNull(json.get("reporter"));
        assertTrue(json.containsKey("created"));
        assertNull(json.get("created"));
        assertTrue(json.containsKey("updated"));
        assertNull(json.get("updated"));
        assertEquals(List.of(), json.get("labels"));
        assertEquals(List.of(), json.get("components"));
        assertEquals(12, json.size());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformComment() throws Exception {
        Comment comment = comment(10001L, "Looks good to me", new BasicUser(null, "jdoe", "Jane Doe"), CREATED, UPDATED);
        Exchange exchange = transform(comment);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(10001L, ((Number) json.get("id")).longValue());
        assertEquals("Looks good to me", json.get("body"));
        assertEquals("Jane Doe", json.get("author"));
        assertEquals("2026-01-15T10:30:00.000Z", json.get("created"));
        assertEquals("2026-02-20T14:45:30.123Z", json.get("updated"));
        assertEquals(5, json.size());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformCommentWithNullAuthorAndDates() throws Exception {
        Comment comment = comment(10002L, "Automated comment", null, null, null);
        Exchange exchange = transform(comment);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(10002L, ((Number) json.get("id")).longValue());
        assertEquals("Automated comment", json.get("body"));
        assertTrue(json.containsKey("author"));
        assertNull(json.get("author"));
        assertTrue(json.containsKey("created"));
        assertNull(json.get("created"));
        assertTrue(json.containsKey("updated"));
        assertNull(json.get("updated"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformListOfIssuesToArrayInOrder() throws Exception {
        Issue first = issue("CAMEL-1", "First", null, null, null, null, null, null, null, null, null, null);
        Issue second = issue("CAMEL-2", "Second", null, null, null, null, null, null, null, null, null, null);
        Exchange exchange = transform(List.of(first, second));

        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("CAMEL-1", ((JsonObject) json.get(0)).get("key"));
        assertEquals("First", ((JsonObject) json.get(0)).get("summary"));
        assertEquals("CAMEL-2", ((JsonObject) json.get(1)).get("key"));
        assertEquals("Second", ((JsonObject) json.get(1)).get("summary"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformIterableOfCommentsToArray() throws Exception {
        Iterable<Comment> comments = List.of(
                comment(1L, "First comment", new BasicUser(null, "jdoe", "Jane Doe"), CREATED, null),
                comment(2L, "Second comment", new BasicUser(null, "asmith", "Alice Smith"), UPDATED, null));
        Exchange exchange = transform(comments);

        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("First comment", ((JsonObject) json.get(0)).get("body"));
        assertEquals("Jane Doe", ((JsonObject) json.get(0)).get("author"));
        assertEquals("2026-01-15T10:30:00.000Z", ((JsonObject) json.get(0)).get("created"));
        assertNull(((JsonObject) json.get(0)).get("updated"));
        assertEquals("Second comment", ((JsonObject) json.get(1)).get("body"));
        assertEquals("Alice Smith", ((JsonObject) json.get(1)).get("author"));
        assertEquals("2026-02-20T14:45:30.123Z", ((JsonObject) json.get(1)).get("created"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformSetOfCommentsToArray() throws Exception {
        Iterable<Comment> comments = new LinkedHashSet<>(
                List.of(
                        comment(1L, "First comment", new BasicUser(null, "jdoe", "Jane Doe"), CREATED, null),
                        comment(2L, "Second comment", new BasicUser(null, "asmith", "Alice Smith"), UPDATED, null)));
        Exchange exchange = transform(comments);

        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("First comment", ((JsonObject) json.get(0)).get("body"));
        assertEquals("Second comment", ((JsonObject) json.get(1)).get("body"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformSingleUseIterableWithoutLosingEntries() throws Exception {
        // an Iterable backed by one Iterator can only be walked once: checking the element types must not use up the
        // entries, or the result would be an empty array that looks like a search without matches
        Iterator<Issue> iterator = List.of(
                issue("CAMEL-1", "First", null, null, null, null, null, null, null, null, null, null),
                issue("CAMEL-2", "Second", null, null, null, null, null, null, null, null, null, null)).iterator();
        Iterable<Issue> singleUse = () -> iterator;
        Exchange exchange = transform(singleUse);

        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("CAMEL-1", ((JsonObject) json.get(0)).get("key"));
        assertEquals("CAMEL-2", ((JsonObject) json.get(1)).get("key"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformEmptyListToEmptyArray() {
        Exchange exchange = transform(List.of());

        // a search without matches is still a JSON result: downstream steps expect JSON, not an empty Java list
        assertEquals("[]", exchange.getMessage().getBody());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldEscapeSpecialCharacters() throws Exception {
        String summary = "Says \"hi\" \\ back\nand Grüße 日本";
        Issue issue = issue("CAMEL-1", summary, "Line 1\nLine 2\t\"quoted\"", null, null, null, null, null, null, null,
                null, null);
        Exchange exchange = transform(issue);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(summary, json.get("summary"));
        assertEquals("Line 1\nLine 2\t\"quoted\"", json.get("description"));
    }

    @Test
    void shouldPassThroughString() {
        String body = "{\"key\":\"CAMEL-1\"}";
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() {
        byte[] body = "{\"key\":\"CAMEL-1\"}".getBytes(StandardCharsets.UTF_8);
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNullBody() {
        Exchange exchange = transform(null);

        assertNull(exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveListOfStringsUnchanged() {
        List<String> body = List.of("CAMEL-1", "CAMEL-2");
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveListWithMixedElementsUnchanged() {
        List<Object> body = List.of(
                issue("CAMEL-1", "First", null, null, null, null, null, null, null, null, null, null),
                comment(1L, "A comment", null, null, null));
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveOtherBodyUnchanged() {
        Map<String, Object> body = Map.of("status", "Done");
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveWatchUpdatesFieldValuesUnchanged() {
        // watchUpdates with sendOnlyUpdatedField=true sends the changed field value, not an Issue
        List<Object> bodies = List.of(
                new Status(null, 1L, "Open", "Open", null, null),
                new BasicPriority(null, 2L, "Major"),
                user("jdoe", "Jane Doe", "jane@example.com"),
                List.of(component("camel-jira")));
        for (Object body : bodies) {
            Exchange exchange = transform(body);

            assertSame(body, exchange.getMessage().getBody());
            assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
        }
    }

    @Test
    void shouldLookupDataType() {
        Transformer resolved = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        assertNotNull(resolved);
        assertInstanceOf(JiraJsonDataTypeTransformer.class, resolved);
    }

    private Exchange transform(Object body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(body);
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));
        return exchange;
    }

    private static Issue issue(
            String key, String summary, String description, Status status, BasicPriority priority,
            IssueType issueType, User assignee, User reporter, DateTime created, DateTime updated, Set<String> labels,
            Collection<BasicComponent> components) {
        URI self = URI.create("https://issues.apache.org/jira/rest/api/2/issue/" + key);
        return new Issue(
                summary, self, key, 1L, null, issueType, status, description, priority, null, null, reporter,
                assignee, created, updated, null, null, null, components, null, null, null, null, null, null, null, null,
                null, null, null, null, null, labels);
    }

    private static Comment comment(Long id, String body, BasicUser author, DateTime created, DateTime updated) {
        URI self = URI.create("https://issues.apache.org/jira/rest/api/2/issue/CAMEL-1/comment/" + id);
        return new Comment(self, body, author, null, created, updated, null, id);
    }

    private static User user(String name, String displayName, String emailAddress) {
        Map<String, URI> avatars = Map.of(User.S48_48,
                URI.create("https://issues.apache.org/jira/secure/useravatar?avatarId=1"));
        return new User(null, name, displayName, emailAddress, true, null, avatars, null);
    }

    private static BasicComponent component(String name) {
        return new BasicComponent(
                URI.create("https://issues.apache.org/jira/rest/api/2/component/1"), 1L, name,
                name + " component");
    }
}
