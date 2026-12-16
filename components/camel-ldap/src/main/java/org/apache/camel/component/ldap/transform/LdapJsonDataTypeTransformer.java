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
package org.apache.camel.component.ldap.transform;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.SearchResult;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Transforms LDAP search results to JSON strings. A {@link SearchResult} body becomes a JSON object, and a {@code List}
 * or {@code Iterable} of {@link SearchResult} (what the LDAP producer returns) becomes a JSON array. Each entry has a
 * {@code dn} field with the distinguished name, then one field per attribute: a single value as a scalar, several
 * values as an array, and binary ({@code byte[]}) values encoded as Base64. An empty {@code List} or {@code Iterable}
 * becomes {@code []}. A {@link String} or {@code byte[]} body, a list with an element that is not a
 * {@link SearchResult}, or any other body passes through unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "ldap:application-json",
                     description = "Transforms LDAP SearchResult payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.LIST, Carrier.POJO },
                                     description = "A SearchResult, a List or Iterable of SearchResult,"
                                                   + " a String or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class LdapJsonDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        if (body instanceof SearchResult searchResult) {
            message.setBody(toJson(searchResult).toJson());
        } else if (body instanceof Iterable<?> iterable) {
            // copy once: the Iterable may only be iterated a single time
            List<Object> elements = new ArrayList<>();
            iterable.forEach(elements::add);
            if (!containsOnlySearchResults(elements)) {
                return;
            }
            JsonArray array = new JsonArray();
            for (Object element : elements) {
                array.add(toJson((SearchResult) element));
            }
            message.setBody(array.toJson());
        } else {
            return;
        }

        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    private static boolean containsOnlySearchResults(List<Object> elements) {
        for (Object element : elements) {
            if (!(element instanceof SearchResult)) {
                return false;
            }
        }
        return true;
    }

    private static JsonObject toJson(SearchResult searchResult) {
        JsonObject entry = new JsonObject();
        entry.put("dn", distinguishedName(searchResult));

        Attributes attributes = searchResult.getAttributes();
        if (attributes == null) {
            return entry;
        }
        try {
            NamingEnumeration<? extends Attribute> all = attributes.getAll();
            while (all.hasMore()) {
                Attribute attribute = all.next();
                entry.put(attribute.getID(), attributeValue(attribute));
            }
        } catch (NamingException e) {
            throw new RuntimeCamelException(
                    "Error reading the attributes of the LDAP entry '" + distinguishedName(searchResult) + "'", e);
        }
        return entry;
    }

    // The name in namespace is the full DN; getName() is relative to the search base. A SearchResult built by hand
    // (not by the JNDI LDAP provider) may not have the name in namespace set.
    private static String distinguishedName(SearchResult searchResult) {
        try {
            return searchResult.getNameInNamespace();
        } catch (UnsupportedOperationException e) {
            return searchResult.getName();
        }
    }

    private static Object attributeValue(Attribute attribute) throws NamingException {
        if (attribute.size() == 1) {
            return jsonValue(attribute.get());
        }
        JsonArray values = new JsonArray();
        NamingEnumeration<?> all = attribute.getAll();
        while (all.hasMore()) {
            values.add(jsonValue(all.next()));
        }
        return values;
    }

    private static Object jsonValue(Object value) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (value instanceof byte[] bytes) {
            return Base64.getEncoder().encodeToString(bytes);
        }
        return value.toString();
    }
}
