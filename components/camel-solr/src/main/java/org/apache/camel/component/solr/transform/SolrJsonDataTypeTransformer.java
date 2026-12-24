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
package org.apache.camel.component.solr.transform;

import java.lang.reflect.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.TemporalAccessor;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;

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
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.apache.solr.common.SolrInputDocument;
import org.apache.solr.common.util.NamedList;

/**
 * Transforms Solr search results to JSON strings. A {@link SolrDocument} body becomes a JSON object of its fields. A
 * {@link SolrDocumentList} body becomes a JSON object with the {@code numFound}, {@code start}, {@code maxScore} (when
 * set) and {@code numFoundExact} (when set) metadata and the documents under {@code docs}, the shape that SolrJ writes.
 * A {@link QueryResponse} body becomes the JSON object of its {@link SolrDocumentList} results, without the response
 * header, facets, highlighting, grouped results, the next cursor mark or other parts of the response. The body that the
 * Solr producer returns is a {@link NamedList} (a {@code SimpleOrderedMap}) with the {@code responseHeader} and, for a
 * search, the documents under {@code response}: when that entry is a {@link SolrDocumentList}, the transformer
 * serializes it as a {@link QueryResponse} does; any other {@link NamedList} (a PING or an INSERT/DELETE response)
 * passes through unchanged. A {@code Collection} (such as a {@code List}) of {@link SolrDocument} becomes a JSON array;
 * an empty collection becomes {@code []}. Anonymous child documents of a {@link SolrDocument} (from
 * {@code fl=*,[child]} on a schema without {@code _nest_path_}) are written under {@code _childDocuments_}, the key
 * that Solr's JSON response writer uses.
 * <p>
 * Field values are converted recursively: {@code null}, strings, numbers and booleans as they are, {@link Date} and
 * {@code java.time} values (such as {@link Instant}) as ISO-8601 strings, {@code byte[]} values as Base64 strings,
 * nested {@link SolrDocument}, {@link NamedList} and {@link Map} values as JSON objects, and collections and arrays as
 * JSON arrays. Any other value is written as its string representation.
 * <p>
 * A {@code null}, {@link String} or {@code byte[]} body, a {@link SolrInputDocument} (the body of an INSERT), a
 * collection with an element that is not a {@link SolrDocument}, or any other body passes through unchanged. The
 * transformer sets the {@code Content-Type} header to {@code application/json} only when it converts a body.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "solr:application-json",
                     description = "Transforms Solr search results to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.MAP, Carrier.LIST, Carrier.POJO },
                                     description = "A SolrDocument, a SolrDocumentList, a QueryResponse, the NamedList"
                                                   + " response of Solr, a Collection of SolrDocument, a String"
                                                   + " or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class SolrJsonDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        if (body instanceof SolrDocument document) {
            message.setBody(toJson(document).toJson());
        } else if (body instanceof SolrDocumentList documentList) {
            message.setBody(toJson(documentList).toJson());
        } else if (body instanceof QueryResponse queryResponse) {
            SolrDocumentList results = queryResponse.getResults();
            if (results == null) {
                return;
            }
            message.setBody(toJson(results).toJson());
        } else if (body instanceof NamedList<?> namedList) {
            // the producer body: a SimpleOrderedMap with responseHeader and, for a search, response
            if (!(namedList.get("response") instanceof SolrDocumentList results)) {
                return;
            }
            message.setBody(toJson(results).toJson());
        } else if (body instanceof SolrInputDocument) {
            // the body of an INSERT, not a search result
            return;
        } else if (body instanceof Collection<?> collection) {
            // a Collection, not any Iterable: a Path is an Iterable too, and a single-use Iterable must not be consumed
            if (!collection.stream().allMatch(SolrDocument.class::isInstance)) {
                return;
            }
            JsonArray array = new JsonArray();
            for (Object element : collection) {
                array.add(toJson((SolrDocument) element));
            }
            message.setBody(array.toJson());
        } else {
            return;
        }

        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    private static JsonObject toJson(SolrDocument document) {
        JsonObject json = new JsonObject();
        // getFieldValueMap() is a view whose entrySet() throws UnsupportedOperationException: read the fields by name
        for (String name : document.getFieldNames()) {
            json.put(String.valueOf(name), toJsonValue(document.getFieldValue(name)));
        }
        if (document.hasChildDocuments()) {
            JsonArray children = new JsonArray();
            for (SolrDocument child : document.getChildDocuments()) {
                children.add(child == null ? null : toJson(child));
            }
            json.put("_childDocuments_", children);
        }
        return json;
    }

    private static JsonObject toJson(SolrDocumentList documentList) {
        JsonObject json = new JsonObject();
        json.put("numFound", documentList.getNumFound());
        json.put("start", documentList.getStart());
        if (documentList.getMaxScore() != null) {
            json.put("maxScore", documentList.getMaxScore());
        }
        if (documentList.getNumFoundExact() != null) {
            json.put("numFoundExact", documentList.getNumFoundExact());
        }
        JsonArray docs = new JsonArray();
        for (SolrDocument document : documentList) {
            docs.add(document == null ? null : toJson(document));
        }
        json.put("docs", docs);
        return json;
    }

    private static Object toJsonValue(Object value) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (value instanceof Timestamp timestamp) {
            // Timestamp.toInstant keeps the nanoseconds that Instant.ofEpochMilli would truncate
            return timestamp.toInstant().toString();
        }
        if (value instanceof Date date) {
            // Instant.ofEpochMilli, not Date.toInstant: java.sql.Date throws UnsupportedOperationException
            return Instant.ofEpochMilli(date.getTime()).toString();
        }
        if (value instanceof TemporalAccessor temporal) {
            return temporal.toString();
        }
        if (value instanceof byte[] bytes) {
            return Base64.getEncoder().encodeToString(bytes);
        }
        if (value instanceof SolrDocument document) {
            return toJson(document);
        }
        if (value instanceof SolrDocumentList documentList) {
            return toJson(documentList);
        }
        if (value instanceof NamedList<?> namedList) {
            JsonObject json = new JsonObject();
            for (Map.Entry<String, ?> entry : namedList) {
                // NamedList allows a null name: String.valueOf keeps the JSON key valid
                json.put(String.valueOf(entry.getKey()), toJsonValue(entry.getValue()));
            }
            return json;
        }
        if (value instanceof Map<?, ?> map) {
            JsonObject json = new JsonObject();
            map.forEach((key, val) -> json.put(String.valueOf(key), toJsonValue(val)));
            return json;
        }
        if (value instanceof Iterable<?> iterable) {
            JsonArray array = new JsonArray();
            for (Object element : iterable) {
                array.add(toJsonValue(element));
            }
            return array;
        }
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            JsonArray array = new JsonArray();
            for (int i = 0; i < length; i++) {
                array.add(toJsonValue(Array.get(value, i)));
            }
            return array;
        }
        return String.valueOf(value);
    }
}
