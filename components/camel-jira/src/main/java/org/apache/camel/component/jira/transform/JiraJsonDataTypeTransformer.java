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

import java.util.ArrayList;
import java.util.List;

import com.atlassian.jira.rest.client.api.domain.BasicComponent;
import com.atlassian.jira.rest.client.api.domain.Comment;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.User;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.joda.time.DateTime;

/**
 * Transforms Jira payloads to JSON strings. An {@link Issue} body becomes a JSON object with the key, summary,
 * description, status, priority, issue type, assignee, reporter, creation and update dates (ISO-8601), labels and
 * components. A {@link Comment} body becomes a JSON object with the id, body, author display name, creation and update
 * dates (ISO-8601). A {@code List} or {@code Iterable} of {@link Issue} or of {@link Comment} becomes a JSON array; an
 * empty list or iterable becomes {@code []}. A {@code null}, {@link String} or {@code byte[]} body, a list with mixed
 * elements, or any other body (such as the field values that {@code watchUpdates} sends when
 * {@code sendOnlyUpdatedField=true}) passes through unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "jira:application-json",
                     description = "Transforms Jira Issue and Comment payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.LIST, Carrier.POJO },
                                     description = "An Issue, a Comment, a List or Iterable of Issue or Comment,"
                                                   + " a String or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class JiraJsonDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        if (body instanceof Issue issue) {
            message.setBody(toJson(issue).toJson());
        } else if (body instanceof Comment comment) {
            message.setBody(toJson(comment).toJson());
        } else if (body instanceof Iterable<?> iterable) {
            // copy once: the Iterable may only be iterated a single time
            List<Object> elements = new ArrayList<>();
            iterable.forEach(elements::add);
            if (elements.stream().allMatch(Issue.class::isInstance)) {
                JsonArray array = new JsonArray();
                for (Object element : elements) {
                    array.add(toJson((Issue) element));
                }
                message.setBody(array.toJson());
            } else if (elements.stream().allMatch(Comment.class::isInstance)) {
                JsonArray array = new JsonArray();
                for (Object element : elements) {
                    array.add(toJson((Comment) element));
                }
                message.setBody(array.toJson());
            } else {
                return;
            }
        } else {
            return;
        }

        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    private static JsonObject toJson(Issue issue) {
        JsonObject json = new JsonObject();
        json.put("key", issue.getKey());
        json.put("summary", issue.getSummary());
        json.put("description", issue.getDescription());
        json.put("status", issue.getStatus() == null ? null : issue.getStatus().getName());
        json.put("priority", issue.getPriority() == null ? null : issue.getPriority().getName());
        json.put("issuetype", issue.getIssueType() == null ? null : issue.getIssueType().getName());
        json.put("assignee", toJson(issue.getAssignee()));
        json.put("reporter", toJson(issue.getReporter()));
        json.put("created", toIso(issue.getCreationDate()));
        json.put("updated", toIso(issue.getUpdateDate()));
        json.put("labels", toStringArray(issue.getLabels()));
        json.put("components", componentNames(issue.getComponents()));
        return json;
    }

    private static JsonObject toJson(User user) {
        if (user == null) {
            return null;
        }
        JsonObject json = new JsonObject();
        json.put("displayName", user.getDisplayName());
        json.put("emailAddress", user.getEmailAddress());
        return json;
    }

    private static JsonObject toJson(Comment comment) {
        JsonObject json = new JsonObject();
        json.put("id", comment.getId());
        json.put("body", comment.getBody());
        json.put("author", comment.getAuthor() == null ? null : comment.getAuthor().getDisplayName());
        json.put("created", toIso(comment.getCreationDate()));
        json.put("updated", toIso(comment.getUpdateDate()));
        return json;
    }

    private static String toIso(DateTime dateTime) {
        return dateTime == null ? null : dateTime.toString();
    }

    private static JsonArray toStringArray(Iterable<String> values) {
        JsonArray array = new JsonArray();
        if (values != null) {
            values.forEach(array::add);
        }
        return array;
    }

    private static JsonArray componentNames(Iterable<BasicComponent> components) {
        JsonArray array = new JsonArray();
        if (components != null) {
            for (BasicComponent component : components) {
                if (component != null) {
                    array.add(component.getName());
                }
            }
        }
        return array;
    }
}
