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

import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import javax.naming.directory.Attributes;
import javax.naming.directory.BasicAttribute;
import javax.naming.directory.BasicAttributes;
import javax.naming.directory.SearchResult;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class LdapJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "ldap:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final LdapJsonDataTypeTransformer transformer = new LdapJsonDataTypeTransformer();

    @Test
    void shouldTransformSearchResultWithSingleValuedAttributesAsScalars() throws Exception {
        BasicAttributes attributes = new BasicAttributes(true);
        attributes.put("uid", "tcruise");
        attributes.put("cn", "Tom Cruise");
        Exchange exchange = transform(searchResult("uid=tcruise,ou=actors,ou=system", attributes));

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("uid=tcruise,ou=actors,ou=system", json.get("dn"));
        assertEquals("tcruise", json.get("uid"));
        assertEquals("Tom Cruise", json.get("cn"));
        assertEquals(3, json.size());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformMultiValuedAttributeToArray() throws Exception {
        BasicAttribute objectClass = new BasicAttribute("objectClass");
        objectClass.add("top");
        objectClass.add("person");
        objectClass.add("organizationalPerson");
        BasicAttributes attributes = new BasicAttributes(true);
        attributes.put(objectClass);
        Exchange exchange = transform(searchResult("uid=tcruise,ou=actors,ou=system", attributes));

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(List.of("top", "person", "organizationalPerson"), json.get("objectClass"));
    }

    @Test
    void shouldEncodeBinaryAttributeAsBase64() throws Exception {
        byte[] guid = { 0, 1, 2, (byte) 0xfe, (byte) 0xff };
        BasicAttribute certificates = new BasicAttribute("userCertificate");
        certificates.add(new byte[] { 10, 20 });
        certificates.add(new byte[] { 30, 40 });
        BasicAttributes attributes = new BasicAttributes(true);
        attributes.put("objectGUID", guid);
        attributes.put(certificates);
        Exchange exchange = transform(searchResult("cn=binary,ou=system", attributes));

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        // binary values must keep their bytes, not become the "[B@..." of byte[].toString()
        assertEquals(Base64.getEncoder().encodeToString(guid), json.get("objectGUID"));
        assertEquals(List.of(Base64.getEncoder().encodeToString(new byte[] { 10, 20 }),
                Base64.getEncoder().encodeToString(new byte[] { 30, 40 })), json.get("userCertificate"));
    }

    @Test
    void shouldUseFullDistinguishedNameOverRelativeName() throws Exception {
        // the JNDI LDAP provider returns a name relative to the search base and sets the full DN separately
        SearchResult result = new SearchResult("uid=tcruise,ou=actors", null, new BasicAttributes(true));
        result.setNameInNamespace("uid=tcruise,ou=actors,ou=system");
        Exchange exchange = transform(result);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("uid=tcruise,ou=actors,ou=system", json.get("dn"));
    }

    @Test
    void shouldFallBackToNameWhenFullDistinguishedNameIsNotSet() throws Exception {
        Exchange exchange = transform(new SearchResult("uid=tcruise,ou=actors", null, new BasicAttributes(true)));

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("uid=tcruise,ou=actors", json.get("dn"));
    }

    @Test
    void shouldEscapeSpecialCharacters() throws Exception {
        String description = "Says \"hi\" \\ back\nand Grüße 日本";
        BasicAttributes attributes = new BasicAttributes(true);
        attributes.put("description", description);
        Exchange exchange = transform(searchResult("cn=a\\,b,ou=system", attributes));

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("cn=a\\,b,ou=system", json.get("dn"));
        assertEquals(description, json.get("description"));
    }

    @Test
    void shouldTransformListOfSearchResultsToArrayInOrder() throws Exception {
        BasicAttributes first = new BasicAttributes(true);
        first.put("uid", "test1");
        BasicAttributes second = new BasicAttributes(true);
        second.put("uid", "test2");
        Exchange exchange = transform(List.of(
                searchResult("uid=test1,ou=test,ou=system", first),
                searchResult("uid=test2,ou=test,ou=system", second)));

        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("uid=test1,ou=test,ou=system", ((JsonObject) json.get(0)).get("dn"));
        assertEquals("test1", ((JsonObject) json.get(0)).get("uid"));
        assertEquals("uid=test2,ou=test,ou=system", ((JsonObject) json.get(1)).get("dn"));
        assertEquals("test2", ((JsonObject) json.get(1)).get("uid"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformSingleUseIterableWithoutLosingEntries() throws Exception {
        // an Iterable backed by one Iterator (a cursor, a stream) can only be walked once: checking the element types
        // must not use up the entries, or the result would be an empty array that looks like a search without matches
        Iterator<SearchResult> iterator = List.of(
                searchResult("uid=test1,ou=test,ou=system", new BasicAttributes(true)),
                searchResult("uid=test2,ou=test,ou=system", new BasicAttributes(true))).iterator();
        Iterable<SearchResult> singleUse = () -> iterator;
        Exchange exchange = transform(singleUse);

        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("uid=test1,ou=test,ou=system", ((JsonObject) json.get(0)).get("dn"));
        assertEquals("uid=test2,ou=test,ou=system", ((JsonObject) json.get(1)).get("dn"));
    }

    @Test
    void shouldTransformAttributeWithoutValuesToEmptyArray() throws Exception {
        BasicAttributes attributes = new BasicAttributes(true);
        attributes.put(new BasicAttribute("memberOf"));
        Exchange exchange = transform(searchResult("cn=x,ou=system", attributes));

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(List.of(), json.get("memberOf"));
    }

    @Test
    void shouldTransformSearchResultWithoutAttributesToDnOnly() throws Exception {
        Exchange exchange = transform(searchResult("cn=x,ou=system", null));

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(Map.of("dn", "cn=x,ou=system"), json);
    }

    @Test
    void shouldTransformEmptyListToEmptyArray() {
        Exchange exchange = transform(List.of());

        // a search without matches is still a JSON result: downstream steps expect JSON, not an empty Java list
        assertEquals("[]", exchange.getMessage().getBody());
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughString() {
        String body = "{\"dn\":\"cn=x\"}";
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() {
        byte[] body = "{\"dn\":\"cn=x\"}".getBytes();
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveListWithOtherElementsUnchanged() {
        List<Object> body = List.of(searchResult("cn=x,ou=system", new BasicAttributes(true)), "not a search result");
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLeaveOtherBodyUnchanged() {
        Integer body = 42;
        Exchange exchange = transform(body);

        assertSame(body, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLookupDataType() {
        Transformer resolved = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        assertNotNull(resolved);
        assertInstanceOf(LdapJsonDataTypeTransformer.class, resolved);
    }

    private Exchange transform(Object body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(body);
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));
        return exchange;
    }

    private static SearchResult searchResult(String dn, Attributes attributes) {
        SearchResult result = new SearchResult(dn, null, attributes);
        result.setNameInNamespace(dn);
        return result;
    }
}
