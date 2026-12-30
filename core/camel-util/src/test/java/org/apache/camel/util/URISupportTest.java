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
package org.apache.camel.util;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class URISupportTest {

    @AfterEach
    public void resetSanitizeKeywords() {
        // the keywords added by some tests are global
        URISupport.resetSanitizeKeywords();
    }

    @Test
    public void testNormalizeEndpointUri() throws Exception {
        String out1 = URISupport.normalizeUri("smtp://localhost?username=davsclaus&password=secret");
        String out2 = URISupport.normalizeUri("smtp://localhost?password=secret&username=davsclaus");
        assertEquals(out1, out2);

        out1 = URISupport.normalizeUri("smtp://localhost?username=davsclaus&password=secret");
        out2 = URISupport.normalizeUri("smtp:localhost?password=secret&username=davsclaus");
        assertEquals(out1, out2);

        out1 = URISupport.normalizeUri("smtp:localhost?password=secret&username=davsclaus");
        out2 = URISupport.normalizeUri("smtp://localhost?username=davsclaus&password=secret");
        assertEquals(out1, out2);

        out1 = URISupport.normalizeUri("seda:foo?concurrentConsumer=2");
        out2 = URISupport.normalizeUri("seda:foo?concurrentConsumer=2");
        assertEquals(out1, out2);

        out1 = URISupport.normalizeUri("seda:foo?concurrentConsumer=2");
        out2 = URISupport.normalizeUri("seda:foo");
        assertNotSame(out1, out2);

        out1 = URISupport.normalizeUri("foo:?test=1");
        out2 = URISupport.normalizeUri("foo://?test=1");
        assertEquals("foo://?test=1", out2);
        assertEquals(out1, out2);
    }

    @Test
    public void testNormalizeEndpointUriNoParam() throws Exception {
        String out1 = URISupport.normalizeUri("direct:foo");
        String out2 = URISupport.normalizeUri("direct:foo");
        assertEquals(out1, out2);

        out1 = URISupport.normalizeUri("direct://foo");
        out2 = URISupport.normalizeUri("direct://foo");
        assertEquals(out1, out2);

        out1 = URISupport.normalizeUri("direct:foo");
        out2 = URISupport.normalizeUri("direct://foo");
        assertEquals(out1, out2);

        out1 = URISupport.normalizeUri("direct://foo");
        out2 = URISupport.normalizeUri("direct:foo");
        assertEquals(out1, out2);

        out1 = URISupport.normalizeUri("direct://foo");
        out2 = URISupport.normalizeUri("direct:bar");
        assertNotSame(out1, out2);
    }

    @Test
    public void testNormalizeEndpointUriWithFragments() throws Exception {
        String out1 = URISupport.normalizeUri("irc://someserver/#camel?user=davsclaus");
        String out2 = URISupport.normalizeUri("irc:someserver/#camel?user=davsclaus");
        assertEquals(out1, out2);

        out1 = URISupport.normalizeUri("irc://someserver/#camel?user=davsclaus");
        out2 = URISupport.normalizeUri("irc:someserver/#camel?user=hadrian");
        assertNotSame(out1, out2);
    }

    @Test
    public void testNormalizeHttpEndpoint() throws Exception {
        String out1 = URISupport.normalizeUri("http://www.google.com?q=Camel");
        String out2 = URISupport.normalizeUri("http:www.google.com?q=Camel");
        assertEquals(out1, out2);
        assertTrue(out1.startsWith("http://"), "Should have //");
        assertTrue(out2.startsWith("http://"), "Should have //");

    }

    @Test
    public void testNormalizeIPv6HttpEndpoint() throws Exception {
        String result = URISupport.normalizeUri("http://[2a00:8a00:6000:40::1413]:30300/test");
        assertEquals("http://[2a00:8a00:6000:40::1413]:30300/test", result);
    }

    @Test
    public void testNormalizeHttpEndpointUnicodedParameter() throws Exception {
        String out = URISupport.normalizeUri("http://www.google.com?q=S\u00F8ren");
        assertEquals("http://www.google.com?q=S%C3%B8ren", out);
    }

    @Test
    public void testParseParametersUnicodedValue() throws Exception {
        String out = URISupport.normalizeUri("http://www.google.com?q=S\u00F8ren");
        URI uri = new URI(out);

        Map<String, Object> parameters = URISupport.parseParameters(uri);

        assertEquals(1, parameters.size());
        assertEquals("S\u00F8ren", parameters.get("q"));
    }

    @Test
    public void testNormalizeHttpEndpointURLEncodedParameter() throws Exception {
        String out = URISupport.normalizeUri("http://www.google.com?q=S%C3%B8ren%20Hansen");
        assertEquals("http://www.google.com?q=S%C3%B8ren+Hansen", out);
    }

    @Test
    public void testNormalizeSpaceTheSameInEverySpelling() throws Exception {
        // CAMEL-25188: the fast and the complex normalizer both write a space in a value as +
        assertThat(URISupport.normalizeUri("log:foo?marker=a+b")).isEqualTo("log://foo?marker=a+b");
        assertThat(URISupport.normalizeUri("log:foo?marker=a%20b")).isEqualTo("log://foo?marker=a+b");
        assertThat(URISupport.normalizeUri("log:foo?marker=a b")).isEqualTo("log://foo?marker=a+b");
        assertThat(URISupport.normalizeUri("log:foo?showAll=true&marker=a+b"))
                .isEqualTo("log://foo?marker=a+b&showAll=true");
        assertThat(URISupport.normalizeUri("log:foo?marker=a++b")).isEqualTo("log://foo?marker=a++b");
    }

    @Test
    public void testNormalizeValueWithPercentEscapeFormEncodesTheQuery() throws Exception {
        // CAMEL-25188: a value with = or # needs a percent escape, and a uri with % is normalized by the complex
        // normalizer, so the fast normalizer hands such a uri to the complex normalizer (CAMEL-25345), which
        // form-encodes the whole query, whatever the key order
        assertThat(URISupport.normalizeUri("log:foo?secretKey=abc/def=="))
                .isEqualTo("log://foo?secretKey=abc%2Fdef%3D%3D");
        assertThat(URISupport.normalizeUri("log:foo?marker=a#b/c")).isEqualTo("log://foo?marker=a%23b%2Fc");
        assertThat(URISupport.normalizeUri("jms:queue:foo?foo=bar&selector=somekey='somevalue'"))
                .isEqualTo("jms://queue:foo?foo=bar&selector=somekey%3D%27somevalue%27");
        // without a percent escape the query stays readable
        assertThat(URISupport.normalizeUri("foo:bar?produces=application/json&host=http://h"))
                .isEqualTo("foo://bar?host=http://h&produces=application/json");
    }

    @Test
    public void testNormalizeSpaceInKey() throws Exception {
        // CAMEL-25188: a + in a key is a space, written back as + as in a value
        assertThat(URISupport.normalizeUri("log:foo?a+b=1")).isEqualTo("log://foo?a+b=1");
        assertThat(URISupport.normalizeUri("log:foo?a+b=1&c=2")).isEqualTo("log://foo?a+b=1&c=2");
    }

    @Test
    public void testNormalizeTwiceGivesTheSameUri() throws Exception {
        // CAMEL-25188: a normalized uri normalizes to itself, so endpoint keys and lookups agree
        String[] uris = {
                "http://localhost:8080/foo?a=1&b=2",
                "http://localhost:8080/foo?b=hello world&a=1",
                "http://localhost:8080/foo?q=a+b",
                "http://localhost:8080/foo?q=a%20b",
                "http://localhost:8080/foo?q=a+b&x=1",
                "ftp://user@host.com:21/dir?password=se+cret&binary=true",
                "ftp://user@host.com:21/dir?password=RAW(se+cret)&binary=true",
                "log:foo?level=INFO&showAll=true",
                "timer:tick?period=1s&delay=2s",
                "direct:start?b=\u00f8&a=1",
                "file:target/in?include=.*\\.txt&noop=true",
                "http://h/p?x=a&x=b&y=1",
                "mock:a?b=x+y+z&a=1",
                "jms:queue:foo?selector=somekey='somevalue'&foo=bar",
                "log:foo?secretKey=abc/def==",
                "log:foo?webhookExternalUrl=https://example.com/hook?token=abc",
                "log:foo?marker=a#b/c",
                "log:foo?a+b=1",
                "foo:bar?host=http://h&produces=application/json&x=a=b" };
        for (String uri : uris) {
            String once = URISupport.normalizeUri(uri);
            assertThat(URISupport.normalizeUri(once)).as("normalizing %s twice", uri).isEqualTo(once);
        }
    }

    @Test
    public void testNormalizeTwiceGivesTheSameUriWithHashOrTwoAtInPath() throws Exception {
        // CAMEL-25345: a value that needs a percent escape, and a path with # or with more than one @ (an email address
        // as user), are normalized by the complex normalizer, which encodes the path
        assertThat(URISupport.normalizeUri("sftp://me@example.com@host/in?password=pa=ss"))
                .isEqualTo("sftp://me%40example.com@host/in?password=pa%3Dss");
        assertThat(URISupport.normalizeUri("sql:select+*+from+t+where+id=:#id?dataSource=#ds"))
                .isEqualTo("sql://select+*+from+t+where+id=:%23id?dataSource=%23ds");
        assertThat(URISupport.normalizeUri("imaps://me@example.com@imap.example.com?password=x&sslContextParameters=#ssl"))
                .isEqualTo("imaps://me%40example.com@imap.example.com?password=x&sslContextParameters=%23ssl");
        // without a percent escape in the query the path is kept as is
        assertThat(URISupport.normalizeUri("sftp://me@example.com@host/in?binary=true"))
                .isEqualTo("sftp://me@example.com@host/in?binary=true");
        assertThat(URISupport.normalizeUri("sql:select+*+from+t+where+id=:#id?dataSource=ds"))
                .isEqualTo("sql://select+*+from+t+where+id=:#id?dataSource=ds");

        String[] uris = {
                "sftp://me@example.com@host/in?password=pa=ss",
                "sql:select+*+from+t+where+id=:#id?dataSource=#ds",
                "imaps://me@example.com@imap.example.com?password=x&sslContextParameters=#ssl",
                "ftp://me@example.com@host/in/a@b?password=se=cret&binary=true",
                "http://host/a#b?q=#x",
                "log:a#b?marker=x=y&showAll=true" };
        for (String uri : uris) {
            String once = URISupport.normalizeUri(uri);
            assertThat(URISupport.normalizeUri(once)).as("normalizing %s twice", uri).isEqualTo(once);
        }
    }

    @Test
    public void testParseParametersURLEncodedValue() throws Exception {
        String out = URISupport.normalizeUri("http://www.google.com?q=S%C3%B8ren%20Hansen");
        URI uri = new URI(out);

        Map<String, Object> parameters = URISupport.parseParameters(uri);

        assertEquals(1, parameters.size());
        assertEquals("S\u00F8ren Hansen", parameters.get("q"));
    }

    @Test
    public void testNormalizeUriWhereParameterIsFaulty() throws Exception {
        String out = URISupport.normalizeUri("stream:uri?file:///d:/temp/data/log/quickfix.log&scanStream=true");
        assertNotNull(out);
    }

    @Test
    public void testCreateRemainingURI() throws Exception {
        URI original = new URI("http://camel.apache.org");
        Map<String, Object> param = new HashMap<>();
        param.put("foo", "123");
        URI newUri = URISupport.createRemainingURI(original, param);
        assertNotNull(newUri);

        String s = newUri.toString();
        assertEquals("http://camel.apache.org?foo=123", s);
    }

    @Test
    public void testCreateURIWithQueryHasOneFragment() throws Exception {
        URI uri = new URI("smtp://localhost#fragmentOne");
        URI resultUri = URISupport.createURIWithQuery(uri, null);
        assertNotNull(resultUri);
        assertEquals("smtp://localhost#fragmentOne", resultUri.toString());
    }

    @Test
    public void testCreateURIWithQueryHasOneFragmentAndQueryParameter() throws Exception {
        URI uri = new URI("smtp://localhost#fragmentOne");
        URI resultUri = URISupport.createURIWithQuery(uri, "utm_campaign=launch");
        assertNotNull(resultUri);
        assertEquals("smtp://localhost?utm_campaign=launch#fragmentOne", resultUri.toString());
    }

    @Test
    public void testCreateURIWithQueryEmptyQueryString() throws Exception {
        URI uri = new URI("https://api.example.com/users/myuser/repos");
        URI resultUri = URISupport.createURIWithQuery(uri, "");
        assertNotNull(resultUri);
        assertEquals("https://api.example.com/users/myuser/repos", resultUri.toString());
    }

    @Test
    public void testNormalizeEndpointWithEqualSignInParameter() throws Exception {
        String out = URISupport.normalizeUri("jms:queue:foo?selector=somekey='somevalue'&foo=bar");
        assertNotNull(out);
        // Camel will safe encode the URI - a value with '=' needs a percent escape, so the query is form-encoded
        // as the complex normalizer does, and normalizing the uri again gives the same uri
        assertEquals("jms://queue:foo?foo=bar&selector=somekey%3D%27somevalue%27", out);
    }

    @Test
    public void testNormalizeEndpointWithPercentSignInParameter() throws Exception {
        String out = URISupport.normalizeUri("http://someendpoint?username=james&password=%25test");
        assertNotNull(out);
        // Camel will safe encode the URI
        assertEquals("http://someendpoint?password=%25test&username=james", out);
    }

    @Test
    public void testParseParameters() throws Exception {
        URI u = new URI("quartz:myGroup/myTimerName?cron=0%200%20*%20*%20*%20?");
        Map<String, Object> params = URISupport.parseParameters(u);
        assertEquals(1, params.size());
        assertEquals("0 0 * * * ?", params.get("cron"));

        u = new URI("quartz:myGroup/myTimerName?cron=0%200%20*%20*%20*%20?&bar=123");
        params = URISupport.parseParameters(u);
        assertEquals(2, params.size());
        assertEquals("0 0 * * * ?", params.get("cron"));
        assertEquals("123", params.get("bar"));
    }

    @Test
    public void testCreateRemainingURIEncoding() throws Exception {
        // the uri is already encoded, but we create a new one with new query parameters
        String uri = "http://localhost:23271/myapp/mytest?columns=name%2Ctotalsens%2Cupsens&username=apiuser";

        // these are the parameters which is tricky to encode
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("foo", "abc def");
        map.put("bar", "123,456");
        map.put("name", "S\u00F8ren"); // danish letter

        // create new uri with the parameters
        URI out = URISupport.createRemainingURI(new URI(uri), map);
        assertNotNull(out);
        assertEquals("http://localhost:23271/myapp/mytest?foo=abc+def&bar=123%2C456&name=S%C3%B8ren", out.toString());
        assertEquals("http://localhost:23271/myapp/mytest?foo=abc+def&bar=123%2C456&name=S%C3%B8ren", out.toASCIIString());
    }

    @Test
    public void testNormalizeEndpointUriWithDualParameters() throws Exception {
        String out1 = URISupport.normalizeUri("smtp://localhost?to=foo&to=bar&from=me");
        assertEquals("smtp://localhost?from=me&to=foo&to=bar", out1);

        String out2 = URISupport.normalizeUri("smtp://localhost?to=foo&to=bar&from=me&from=you");
        assertEquals("smtp://localhost?from=me&from=you&to=foo&to=bar", out2);
    }

    @Test
    public void testNormalizeEndpointUriSort() throws Exception {
        String out1 = URISupport.normalizeUri("smtp://localhost?to=foo&from=me");
        assertEquals("smtp://localhost?from=me&to=foo", out1);

        String out2 = URISupport.normalizeUri("smtp://localhost?from=me&to=foo");
        assertEquals("smtp://localhost?from=me&to=foo", out2);

        assertEquals(out1, out2);
    }

    @Test
    public void testNormalizeEndpointUriOrderIndependentWithColonValue() throws Exception {
        // CAMEL-24524: a value containing a colon (eg host:port) must normalize the same way
        // regardless of whether the original parameter order already happened to be alphabetical.
        // ':' is legal unescaped in a URI query (RFC 3986 pchar) so it must not be percent-encoded.
        String out1 = URISupport.normalizeUri("kafka:mytopic?brokers=localhost:19092&groupId=mygroup");
        String out2 = URISupport.normalizeUri("kafka:mytopic?groupId=mygroup&brokers=localhost:19092");

        assertThat(out1).isEqualTo(out2)
                .isEqualTo("kafka://mytopic?brokers=localhost:19092&groupId=mygroup");
    }

    @Test
    public void testNormalizeEndpointUriOrderIndependentWithThreeParameters() throws Exception {
        // all 6 permutations of 3 keys (one already alphabetical, some not) must normalize identically
        String[] permutations = new String[] {
                "kafka:mytopic?brokers=localhost:19092&groupId=mygroup&clientId=myclient",
                "kafka:mytopic?brokers=localhost:19092&clientId=myclient&groupId=mygroup",
                "kafka:mytopic?groupId=mygroup&brokers=localhost:19092&clientId=myclient",
                "kafka:mytopic?groupId=mygroup&clientId=myclient&brokers=localhost:19092",
                "kafka:mytopic?clientId=myclient&brokers=localhost:19092&groupId=mygroup",
                "kafka:mytopic?clientId=myclient&groupId=mygroup&brokers=localhost:19092" };

        String expected = "kafka://mytopic?brokers=localhost:19092&clientId=myclient&groupId=mygroup";
        for (String uri : permutations) {
            assertThat(URISupport.normalizeUri(uri)).as("normalizing: " + uri).isEqualTo(expected);
        }
    }

    @Test
    public void testNormalizeEndpointUriOrderIndependentSingleParameterWithColonValue() throws Exception {
        // CAMEL-24524: the single-parameter shortcut must also normalize the value consistently
        String out = URISupport.normalizeUri("kafka:mytopic?brokers=localhost:19092");
        assertThat(out).isEqualTo("kafka://mytopic?brokers=localhost:19092");
    }

    @Test
    public void testNormalizeEndpointUriOrderIndependentWithCommaValue() throws Exception {
        // a value with a comma (safe for the fast parser, and legal unescaped in a URI query)
        // must also normalize the same regardless of key order, without being percent-encoded
        String out1 = URISupport.normalizeUri("smtp://localhost?subject=Hello,World&username=davsclaus");
        String out2 = URISupport.normalizeUri("smtp://localhost?username=davsclaus&subject=Hello,World");

        assertThat(out1).isEqualTo(out2)
                .isEqualTo("smtp://localhost?subject=Hello,World&username=davsclaus");
    }

    @Test
    public void testNormalizeEndpointUriOrderIndependentWithSlashValue() throws Exception {
        // CAMEL-24524 follow-up: a value with a slash (eg a MIME type such as
        // produces=application/json, as built by camel-rest-openapi's RestOpenApiEndpoint) must not
        // be percent-encoded - '/' is legal unescaped in a URI query (RFC 3986 pchar). This previously
        // broke RestOpenApiEndpointV3Test#shouldNotCrossContaminateProducersForSameOperation once the
        // fast-path normalizer started always re-encoding the query, even when the keys ("host",
        // "produces") were already in alphabetical order.
        String out1 = URISupport.normalizeUri("foo:bar?host=http://petstore.example.com&produces=application/json");
        String out2 = URISupport.normalizeUri("foo:bar?produces=application/json&host=http://petstore.example.com");

        assertThat(out1).isEqualTo(out2)
                .isEqualTo("foo://bar?host=http://petstore.example.com&produces=application/json");
    }

    @Test
    public void testNormalizeEndpointUriOrderIndependentIsIdempotent() throws Exception {
        // normalizing an already-normalized uri must return the exact same string
        String out1 = URISupport.normalizeUri("kafka:mytopic?groupId=mygroup&brokers=localhost:19092");
        String out2 = URISupport.normalizeUri(out1);

        assertThat(out2).isEqualTo(out1);
    }

    @Test
    public void testNormalizeEndpointUriOrderIndependentWithRawValue() throws Exception {
        // RAW() values must not be further encoded, regardless of key order
        String out1 = URISupport.normalizeUri("kafka:mytopic?password=RAW(p@ss:word)&username=scott");
        String out2 = URISupport.normalizeUri("kafka:mytopic?username=scott&password=RAW(p@ss:word)");

        assertThat(out1).isEqualTo(out2)
                .isEqualTo("kafka://mytopic?password=RAW(p@ss:word)&username=scott");
    }

    @Test
    public void testNormalizeEndpointUriOrderIndependentWithDualParametersAndColonValue() throws Exception {
        // duplicate keys (list values) combined with a colon value, which is legal unescaped
        String out1 = URISupport.normalizeUri("smtp://localhost?to=foo:1&to=bar:2&from=me");
        String out2 = URISupport.normalizeUri("smtp://localhost?from=me&to=foo:1&to=bar:2");

        assertThat(out1).isEqualTo(out2)
                .isEqualTo("smtp://localhost?from=me&to=foo:1&to=bar:2");
    }

    @Test
    public void testSanitizeAccessToken() {
        String out1 = URISupport
                .sanitizeUri("google-sheets-stream://spreadsheets?accessToken=MY_TOKEN&clientId=foo&clientSecret=MY_SECRET");
        assertEquals("google-sheets-stream://spreadsheets?accessToken=xxxxxx&clientId=xxxxxx&clientSecret=xxxxxx", out1);
    }

    @Test
    public void testSanitizeAuthorizationToken() {
        String out1 = URISupport.sanitizeUri("telegram:bots?authorizationToken=1234567890:XXAuthTokenHereXX");
        assertEquals("telegram:bots?authorizationToken=xxxxxx", out1);
    }

    @Test
    void testSanitizeApiKeyHeader() {
        // a hyphenated api-key header name (e.g. the Azure OpenAI auth header supplied via additionalHeader.*)
        // must be redacted from a sanitized URI, just like the camelCase apiKey option
        String out = URISupport.sanitizeUri("openai:CHAT?baseUrl=https://host&additionalHeader.api-key=MY_SECRET");
        assertThat(out).isEqualTo("openai:CHAT?baseUrl=https://host&additionalHeader.api-key=xxxxxx");
    }

    @Test
    void testSanitizeAuthorizationHeader() {
        // a bare Authorization header (e.g. supplied via additionalHeader.*) must be redacted
        String out = URISupport.sanitizeUri("openai:CHAT?additionalHeader.Authorization=Bearer%20MY_SECRET");
        assertThat(out).isEqualTo("openai:CHAT?additionalHeader.Authorization=xxxxxx");
    }

    @Test
    void testSanitizeConnectionUriString() {
        String expected = "mongodb:myDb?collection=tickets&connectionUriString=xxxxxx&database=flights";
        assertThat(URISupport.sanitizeUri(
                "mongodb:myDb?collection=tickets&connectionUriString=mongodb://localhost:27017&database=flights"))
                .isEqualTo(expected);
        assertThat(URISupport.sanitizeUri(
                "mongodb:myDb?collection=tickets&connectionUriString=RAW(mongodb://localhost:27017)&database=flights"))
                .isEqualTo(expected);
    }

    @Test
    public void testSanitizeUriWithUserInfo() {
        String uri = "jt400://GEORGE:HARRISON@LIVERPOOL/QSYS.LIB/BEATLES.LIB/PENNYLANE.DTAQ";
        String expected = "jt400://GEORGE:xxxxxx@LIVERPOOL/QSYS.LIB/BEATLES.LIB/PENNYLANE.DTAQ";
        assertEquals(expected, URISupport.sanitizeUri(uri));
    }

    @Test
    public void testSanitizeUriWithUserInfoAndColonPassword() {
        String uri = "sftp://USERNAME:HARRISON:COLON@sftp.server.test";
        String expected = "sftp://USERNAME:xxxxxx@sftp.server.test";
        assertEquals(expected, URISupport.sanitizeUri(uri));
    }

    @Test
    public void testSanitizePathWithUserInfo() {
        String path = "GEORGE:HARRISON@LIVERPOOL/QSYS.LIB/BEATLES.LIB/PENNYLANE.PGM";
        String expected = "GEORGE:xxxxxx@LIVERPOOL/QSYS.LIB/BEATLES.LIB/PENNYLANE.PGM";
        assertEquals(expected, URISupport.sanitizePath(path));
    }

    @Test
    public void testSanitizePathWithUserInfoAndColonPassword() {
        String path = "USERNAME:HARRISON:COLON@sftp.server.test";
        String expected = "USERNAME:xxxxxx@sftp.server.test";
        assertEquals(expected, URISupport.sanitizePath(path));
    }

    @Test
    public void testSanitizePathWithoutSensitiveInfoIsUnchanged() {
        String path = "myhost:8080/mypath";
        assertEquals(path, URISupport.sanitizePath(path));
    }

    @Test
    public void testSanitizeUriWithRawPassword() {
        String uri1 = "http://foo?username=me&password=RAW(me#@123)&foo=bar";
        String uri2 = "http://foo?username=me&password=RAW{me#@123}&foo=bar";
        String expected = "http://foo?username=xxxxxx&password=xxxxxx&foo=bar";
        assertEquals(expected, URISupport.sanitizeUri(uri1));
        assertEquals(expected, URISupport.sanitizeUri(uri2));
    }

    @Test
    public void testSanitizeUriRawUnsafePassword() {
        String uri1 = "sftp://localhost/target?password=RAW(beforeAmp&afterAmp)&username=jrandom";
        String uri2 = "sftp://localhost/target?password=RAW{beforeAmp&afterAmp}&username=jrandom";
        String expected = "sftp://localhost/target?password=xxxxxx&username=xxxxxx";
        assertEquals(expected, URISupport.sanitizeUri(uri1));
        assertEquals(expected, URISupport.sanitizeUri(uri2));
    }

    @Test
    public void testSanitizeUriWithRawPasswordAndSimpleExpression() {
        String uriPlain
                = "http://foo?username=me&password=RAW(me#@123)&foo=bar&port=21&tempFileName=${file:name.noext}.tmp&anotherOption=true";
        String uriCurly
                = "http://foo?username=me&password=RAW{me#@123}&foo=bar&port=21&tempFileName=${file:name.noext}.tmp&anotherOption=true";
        String expected
                = "http://foo?username=xxxxxx&password=xxxxxx&foo=bar&port=21&tempFileName=${file:name.noext}.tmp&anotherOption=true";
        assertEquals(expected, URISupport.sanitizeUri(uriPlain));
        assertEquals(expected, URISupport.sanitizeUri(uriCurly));
    }

    @Test
    public void testSanitizeSaslJaasConfig() {
        String out1 = URISupport.sanitizeUri(
                "kafka://MY-TOPIC-NAME?saslJaasConfig=org.apache.kafka.common.security.plain.PlainLoginModule required username=scott password=tiger");
        assertEquals("kafka://MY-TOPIC-NAME?saslJaasConfig=xxxxxx", out1);
    }

    @Test
    public void testNormalizeEndpointUriWithUserInfoSpecialSign() throws Exception {
        String out1 = URISupport.normalizeUri("ftp://us%40r:t%st@localhost:21000/tmp3/camel?foo=us@r");
        assertEquals("ftp://us%40r:t%25st@localhost:21000/tmp3/camel?foo=us%40r", out1);

        String out2 = URISupport.normalizeUri("ftp://us%40r:t%25st@localhost:21000/tmp3/camel?foo=us@r");
        assertEquals("ftp://us%40r:t%25st@localhost:21000/tmp3/camel?foo=us%40r", out2);

        String out3 = URISupport.normalizeUri("ftp://us@r:t%st@localhost:21000/tmp3/camel?foo=us@r");
        assertEquals("ftp://us%40r:t%25st@localhost:21000/tmp3/camel?foo=us%40r", out3);

        String out4 = URISupport.normalizeUri("ftp://us@r:t%25st@localhost:21000/tmp3/camel?foo=us@r");
        assertEquals("ftp://us%40r:t%25st@localhost:21000/tmp3/camel?foo=us%40r", out4);
    }

    @Test
    public void testSpecialUriFromXmppComponent() throws Exception {
        String out1 = URISupport
                .normalizeUri("xmpp://camel-user@localhost:123/test-user@localhost?password=secret&serviceName=someCoolChat");
        assertEquals("xmpp://camel-user@localhost:123/test-user@localhost?password=secret&serviceName=someCoolChat", out1);
    }

    @Test
    public void testRawParameter() throws Exception {
        String out = URISupport.normalizeUri(
                "xmpp://camel-user@localhost:123/test-user@localhost?password=RAW(++?w0rd)&serviceName=some chat");
        assertEquals("xmpp://camel-user@localhost:123/test-user@localhost?password=RAW(++?w0rd)&serviceName=some+chat", out);

        String out2 = URISupport.normalizeUri(
                "xmpp://camel-user@localhost:123/test-user@localhost?password=RAW(foo %% bar)&serviceName=some chat");
        // Just make sure the RAW parameter can be resolved rightly, we need to replace the % into %25
        assertEquals("xmpp://camel-user@localhost:123/test-user@localhost?password=RAW(foo %25%25 bar)&serviceName=some+chat",
                out2);
    }

    @Test
    public void testRawParameterCurly() throws Exception {
        String out = URISupport.normalizeUri(
                "xmpp://camel-user@localhost:123/test-user@localhost?password=RAW{++?w0rd}&serviceName=some chat");
        assertEquals("xmpp://camel-user@localhost:123/test-user@localhost?password=RAW{++?w0rd}&serviceName=some+chat", out);

        String out2 = URISupport.normalizeUri(
                "xmpp://camel-user@localhost:123/test-user@localhost?password=RAW{foo %% bar}&serviceName=some chat");
        // Just make sure the RAW parameter can be resolved rightly, we need to replace the % into %25
        assertEquals("xmpp://camel-user@localhost:123/test-user@localhost?password=RAW{foo %25%25 bar}&serviceName=some+chat",
                out2);
    }

    @Test
    public void testParseQueryDoubleAmpersand() throws Exception {
        Map<String, Object> map = URISupport.parseQuery("delay=250&&period=500");
        assertEquals(2, map.size());
        assertEquals("250", map.get("delay"));
        assertEquals("500", map.get("period"));

        map = URISupport.parseQuery("&&delay=250&&&period=500");
        assertEquals(2, map.size());
        assertEquals("250", map.get("delay"));
        assertEquals("500", map.get("period"));

        map = URISupport.parseQuery("password=RAW(se&&cret)&&serviceName=somechat");
        assertEquals(2, map.size());
        assertEquals("RAW(se&&cret)", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));

        assertEquals("timer://foo?delay=250&period=500", URISupport.normalizeUri("timer://foo?delay=250&&period=500"));
    }

    @Test
    public void testParseQuery() throws Exception {
        Map<String, Object> map = URISupport.parseQuery("password=secret&serviceName=somechat");
        assertEquals(2, map.size());
        assertEquals("secret", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));

        map = URISupport.parseQuery("password=RAW(++?w0rd)&serviceName=somechat");
        assertEquals(2, map.size());
        assertEquals("RAW(++?w0rd)", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));

        map = URISupport.parseQuery("password=RAW(++?)w&rd)&serviceName=somechat");
        assertEquals(2, map.size());
        assertEquals("RAW(++?)w&rd)", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));

        map = URISupport.parseQuery("password=RAW(%2520w&rd)&serviceName=somechat");
        assertEquals(2, map.size());
        assertEquals("RAW(%2520w&rd)", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));
    }

    @Test
    public void testParseQueryCurly() throws Exception {
        Map<String, Object> map = URISupport.parseQuery("password=RAW{++?w0rd}&serviceName=somechat");
        assertEquals(2, map.size());
        assertEquals("RAW{++?w0rd}", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));

        map = URISupport.parseQuery("password=RAW{++?)w&rd}&serviceName=somechat");
        assertEquals(2, map.size());
        assertEquals("RAW{++?)w&rd}", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));

        map = URISupport.parseQuery("password=RAW{%2520w&rd}&serviceName=somechat");
        assertEquals(2, map.size());
        assertEquals("RAW{%2520w&rd}", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));
    }

    @Test
    public void testParseQueryLenient() throws Exception {
        assertThrows(URISyntaxException.class,
                () -> URISupport.parseQuery("password=secret&serviceName=somechat&", false, false),
                "Should have thrown a URISyntaxException");

        Map<String, Object> map = URISupport.parseQuery("password=secret&serviceName=somechat&", false, true);
        assertEquals(2, map.size());
        assertEquals("secret", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));
    }

    @Test
    public void testScanRaw() {
        List<Pair<Integer>> pairs1 = URISupport.scanRaw("password=RAW(++?5w0rd)&serviceName=somechat");
        assertEquals(1, pairs1.size());
        assertEquals(new Pair<Integer>(9, 21), pairs1.get(0));

        List<Pair<Integer>> pairs2 = URISupport.scanRaw("password=RAW{++?5w0rd}&serviceName=somechat");
        assertEquals(1, pairs2.size());
        assertEquals(new Pair<Integer>(9, 21), pairs2.get(0));

        List<Pair<Integer>> pairs3 = URISupport.scanRaw("password=RAW{++?)&0rd}&serviceName=somechat");
        assertEquals(1, pairs3.size());
        assertEquals(new Pair<Integer>(9, 21), pairs3.get(0));

        List<Pair<Integer>> pairs4 = URISupport.scanRaw("password1=RAW(++?}&0rd)&password2=RAW{++?)&0rd}&serviceName=somechat");
        assertEquals(2, pairs4.size());
        assertEquals(new Pair<Integer>(10, 22), pairs4.get(0));
        assertEquals(new Pair<Integer>(34, 46), pairs4.get(1));
    }

    @Test
    public void testIsRaw() {
        List<Pair<Integer>> pairs = Arrays.asList(
                new Pair<Integer>(3, 5),
                new Pair<Integer>(8, 10));
        for (int i = 0; i < 3; i++) {
            assertFalse(URISupport.isRaw(i, pairs));
        }
        for (int i = 3; i < 6; i++) {
            assertTrue(URISupport.isRaw(i, pairs));
        }
        for (int i = 6; i < 8; i++) {
            assertFalse(URISupport.isRaw(i, pairs));
        }
        for (int i = 8; i < 11; i++) {
            assertTrue(URISupport.isRaw(i, pairs));
        }
        for (int i = 11; i < 15; i++) {
            assertFalse(URISupport.isRaw(i, pairs));
        }
    }

    @Test
    public void testResolveRawParameterValues() throws Exception {
        Map<String, Object> map = URISupport.parseQuery("password=secret&serviceName=somechat");
        URISupport.resolveRawParameterValues(map);
        assertEquals(2, map.size());
        assertEquals("secret", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));

        map = URISupport.parseQuery("password=RAW(++?w0rd)&serviceName=somechat");
        URISupport.resolveRawParameterValues(map);
        assertEquals(2, map.size());
        assertEquals("++?w0rd", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));

        map = URISupport.parseQuery("password=RAW(++?)w&rd)&serviceName=somechat");
        URISupport.resolveRawParameterValues(map);
        assertEquals(2, map.size());
        assertEquals("++?)w&rd", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));
    }

    @Test
    public void testResolveRawParameterValuesCurly() throws Exception {
        Map<String, Object> map = URISupport.parseQuery("password=RAW{++?w0rd}&serviceName=somechat");
        URISupport.resolveRawParameterValues(map);
        assertEquals(2, map.size());
        assertEquals("++?w0rd", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));

        map = URISupport.parseQuery("password=RAW{++?)w&rd}&serviceName=somechat");
        URISupport.resolveRawParameterValues(map);
        assertEquals(2, map.size());
        assertEquals("++?)w&rd", map.get("password"));
        assertEquals("somechat", map.get("serviceName"));
    }

    @Test
    public void testAppendParameterToUriAndReplaceExistingOne() throws Exception {
        Map<String, Object> newParameters = new HashMap<>();
        newParameters.put("foo", "456");
        newParameters.put("bar", "yes");
        String newUri = URISupport.appendParametersToURI("stub:foo?foo=123", newParameters);

        assertEquals("stub://foo?foo=456&bar=yes", newUri);
    }

    @Test
    public void testPathAndQueryOf() {
        assertEquals("/", URISupport.pathAndQueryOf(URI.create("http://localhost")));
        assertEquals("/", URISupport.pathAndQueryOf(URI.create("http://localhost:80")));
        assertEquals("/", URISupport.pathAndQueryOf(URI.create("http://localhost:80/")));
        assertEquals("/path", URISupport.pathAndQueryOf(URI.create("http://localhost:80/path")));
        assertEquals("/path/", URISupport.pathAndQueryOf(URI.create("http://localhost:80/path/")));
        assertEquals("/path?query=value", URISupport.pathAndQueryOf(URI.create("http://localhost:80/path?query=value")));
    }

    @Test
    public void shouldStripPrefixes() {
        assertThat(URISupport.stripPrefix(null, null)).isNull();
        assertThat(URISupport.stripPrefix("", null)).isEmpty();
        assertThat(URISupport.stripPrefix(null, "")).isNull();
        assertThat(URISupport.stripPrefix("", "")).isEmpty();
        assertThat(URISupport.stripPrefix("a", "b")).isEqualTo("a");
        assertThat(URISupport.stripPrefix("a", "a")).isEmpty();
        assertThat(URISupport.stripPrefix("ab", "b")).isEqualTo("ab");
        assertThat(URISupport.stripPrefix("a", "ab")).isEqualTo("a");
    }

    @Test
    public void shouldStripSuffixes() {
        assertThat(URISupport.stripSuffix(null, null)).isNull();
        assertThat(URISupport.stripSuffix("", null)).isEmpty();
        assertThat(URISupport.stripSuffix(null, "")).isNull();
        assertThat(URISupport.stripSuffix("", "")).isEmpty();
        assertThat(URISupport.stripSuffix("a", "b")).isEqualTo("a");
        assertThat(URISupport.stripSuffix("a", "a")).isEmpty();
        assertThat(URISupport.stripSuffix("ab", "b")).isEqualTo("a");
        assertThat(URISupport.stripSuffix("a", "ab")).isEqualTo("a");
    }

    @Test
    public void shouldJoinPaths() {
        assertThat(URISupport.joinPaths(null, null)).isEmpty();
        assertThat(URISupport.joinPaths("", null)).isEmpty();
        assertThat(URISupport.joinPaths(null, "")).isEmpty();
        assertThat(URISupport.joinPaths("", "")).isEmpty();
        assertThat(URISupport.joinPaths("a", "")).isEqualTo("a");
        assertThat(URISupport.joinPaths("a", "b")).isEqualTo("a/b");
        assertThat(URISupport.joinPaths("/a", "b")).isEqualTo("/a/b");
        assertThat(URISupport.joinPaths("/a", "b/")).isEqualTo("/a/b/");
        assertThat(URISupport.joinPaths("/a/", "b/")).isEqualTo("/a/b/");
        assertThat(URISupport.joinPaths("/a/", "/b/")).isEqualTo("/a/b/");
        assertThat(URISupport.joinPaths("a", "b", "c")).isEqualTo("a/b/c");
        assertThat(URISupport.joinPaths("a", null, "c")).isEqualTo("a/c");
        assertThat(URISupport.joinPaths("/a/", "/b", "c/", "/d/")).isEqualTo("/a/b/c/d/");
        assertThat(URISupport.joinPaths("/a/", "/b", "c/", null)).isEqualTo("/a/b/c/");
        assertThat(URISupport.joinPaths("/a/", null, null, null)).isEqualTo("/a/");
        assertThat(URISupport.joinPaths("a/", "/b", null, null)).isEqualTo("a/b");
    }

    @Test
    public void testExtractQuery() {
        assertNull(URISupport.extractQuery(null));
        assertNull(URISupport.extractQuery(""));
        assertNull(URISupport.extractQuery("file:foo"));
        assertEquals("recursive=true", URISupport.extractQuery("file:foo?recursive=true"));
        assertEquals("recursive=true&delete=true", URISupport.extractQuery("file:foo?recursive=true&delete=true"));
    }

    @Test
    public void testPlusInQuery() {
        Map<String, Object> map = new HashMap<>();
        map.put("param1", "+447777111222");
        String q = URISupport.createQueryString(map);
        assertEquals("param1=%2B447777111222", q);

        // will be double encoded however
        map.put("param1", "%2B447777111222");
        q = URISupport.createQueryString(map);
        assertEquals("param1=%252B447777111222", q);
    }

    @Test
    public void testBuildMultiValueQuery() {
        List<Object> list = new ArrayList<>();
        assertEquals("", URISupport.buildMultiValueQuery("id", list));
        list = List.of("hello");
        assertEquals("id=hello", URISupport.buildMultiValueQuery("id", list));
        list = List.of(1, 2, 3);
        assertEquals("id=1&id=2&id=3", URISupport.buildMultiValueQuery("id", list));
        list = List.of("foo", "bar", 3, true, "baz");
        assertEquals("hey=foo&hey=bar&hey=3&hey=true&hey=baz", URISupport.buildMultiValueQuery("hey", list));
    }

    @Test
    public void testGetDecodeQuery() throws Exception {
        String out = URISupport.normalizeUri("smtp://localhost?username=davsclaus&password=secret");
        String enc = UnsafeUriCharactersEncoder.encode(out);
        String dec = URISupport.getDecodeQuery(enc);
        assertEquals(out, dec);

        out = URISupport.normalizeUri("smtp://localhost?password=secret&username=davsclaus");
        assertEquals(out, dec);

        out = URISupport.normalizeUri("http://localhost?username=davsclaus&password=RAW(#@a)");
        enc = UnsafeUriCharactersEncoder.encode(out);
        assertNotEquals(out, enc);

        dec = URISupport.getDecodeQuery(enc);
        assertEquals(out, dec);

        out = URISupport.normalizeUri("bean://MyBean?method=RAW(addString(%22#@a%23, test))");
        enc = UnsafeUriCharactersEncoder.encode(out);
        assertNotEquals(out, enc);

        dec = URISupport.getDecodeQuery(enc);
        assertEquals(out, dec);
    }

    @Test
    public void testSanitizeCustomKeys() {
        String uri1 = "http://foo?username=me&password=secret&domain=foobar&database=customers";
        String expected = "http://foo?username=xxxxxx&password=xxxxxx&domain=foobar&database=customers";
        assertEquals(expected, URISupport.sanitizeUri(uri1));

        URISupport.addSanitizeKeywords("domain,system,cheese");
        assertNotEquals(expected, URISupport.sanitizeUri(uri1));
        expected = "http://foo?username=xxxxxx&password=xxxxxx&domain=xxxxxx&database=customers";
        assertEquals(expected, URISupport.sanitizeUri(uri1));
    }

    @Test
    public void testSanitizeCustomKeysAppliedToAllParameters() {
        URISupport.addSanitizeKeywords("pincode");
        assertThat(URISupport.sanitizeUri("my:host?pincode=1111&pincode=2222"))
                .isEqualTo("my:host?pincode=xxxxxx&pincode=xxxxxx");

        // keywords added by an earlier call are kept
        URISupport.addSanitizeKeywords("otp-code");
        assertThat(URISupport.sanitizeUri("my:host?otpCode=123456&pincode=1111&otp-code=654321"))
                .isEqualTo("my:host?otpCode=xxxxxx&pincode=xxxxxx&otp-code=xxxxxx");

        // only built-in or empty keywords, which must not mask any other parameter
        URISupport.addSanitizeKeywords("password, ");
        URISupport.addSanitizeKeywords(null);
        assertThat(URISupport.sanitizeUri("my:host?foo=bar&timeout=5000")).isEqualTo("my:host?foo=bar&timeout=5000");
    }

    @Test
    public void testSanitizeUriRawValueWithClosingBracket() {
        // a RAW value ends at the closing bracket followed by & or the end, the same way as when parsing the query
        assertThat(URISupport.sanitizeUri("ftp://host/dir?password=RAW(se)cret)&binary=true"))
                .isEqualTo("ftp://host/dir?password=xxxxxx&binary=true");
        assertThat(URISupport.sanitizeUri("ftp://host/dir?password=RAW{se}cret}&binary=true"))
                .isEqualTo("ftp://host/dir?password=xxxxxx&binary=true");
        assertThat(URISupport.sanitizeUri("ftp://host/dir?binary=true&password=RAW()s3cr3t)"))
                .isEqualTo("ftp://host/dir?binary=true&password=xxxxxx");
        assertThat(URISupport.sanitizeUri("foo:bar?password=RAW(++?)w&rd)&serviceName=somechat"))
                .isEqualTo("foo:bar?password=xxxxxx&serviceName=somechat");
    }

    @Test
    public void testSanitizeUriRawValueInText() {
        // the uri is part of a longer text, such as a route label, so the RAW value is masked up to the last bracket
        assertThat(URISupport.sanitizeUri("from[ftp://host/dir?password=RAW(se)cret)]"))
                .isEqualTo("from[ftp://host/dir?password=xxxxxx]");
        assertThat(URISupport.sanitizeUri("from[ftp://host/dir?password=RAW(secr...]"))
                .isEqualTo("from[ftp://host/dir?password=xxxxxx");
    }

    @Test
    public void testSanitizeUriWithUserInfoAndOtherUri() {
        assertThat(URISupport.sanitizeUri(
                "ftp://joe:s3cr3t@ftp.example.com/in?callbackUrl=http://cb.example.com:8080/x&notify=ops@example.com"))
                .isEqualTo(
                        "ftp://joe:xxxxxx@ftp.example.com/in?callbackUrl=http://cb.example.com:8080/x&notify=ops@example.com");
        // the userinfo ends at the last @ before the path
        assertThat(URISupport.sanitizeUri("ftp://joe:p@ss@ftp.example.com/in"))
                .isEqualTo("ftp://joe:xxxxxx@ftp.example.com/in");
        // every uri in the text is sanitized
        assertThat(URISupport.sanitizeUri("From[ftp://joe:secret1@host1/in] -> To[sftp://bob:secret2@host2/out]"))
                .isEqualTo("From[ftp://joe:xxxxxx@host1/in] -> To[sftp://bob:xxxxxx@host2/out]");
        // no userinfo
        assertThat(URISupport.sanitizeUri("smtp://host:25?to=ops@example.com")).isEqualTo("smtp://host:25?to=ops@example.com");
        assertThat(URISupport.sanitizeUri("ftp://joe@host:21/dir?to=ops@example.com"))
                .isEqualTo("ftp://joe@host:21/dir?to=ops@example.com");
    }

    @Test
    public void testSanitizeUriDashCaseKeys() {
        assertThat(URISupport.sanitizeUri(
                "my:host?access-key=A1&private-key=P2&connection-string=C3&sasl-jaas-config=J4&pass-phrase=P5&foo-bar=keep"))
                .isEqualTo(
                        "my:host?access-key=xxxxxx&private-key=xxxxxx&connection-string=xxxxxx&sasl-jaas-config=xxxxxx&pass-phrase=xxxxxx&foo-bar=keep");
    }

    @Test
    public void testSanitizeUriEndpointOptions() {
        assertThat(URISupport.sanitizeUri("pgevent:localhost:5432/db/ch?user=u&pass=p1"))
                .isEqualTo("pgevent:localhost:5432/db/ch?user=xxxxxx&pass=xxxxxx");
        assertThat(URISupport.sanitizeUri("azure-files:acc/share?sharedKey=p1&sv=2022-11-02&sp=rl&sig=p2"))
                .isEqualTo("azure-files:acc/share?sharedKey=xxxxxx&sv=2022-11-02&sp=rl&sig=xxxxxx");
        assertThat(URISupport.sanitizeUri("kubernetes-pods:https://h?client-key-data=p1&clientKeyFile=client.key"))
                .isEqualTo("kubernetes-pods:https://h?client-key-data=xxxxxx&clientKeyFile=client.key");
        assertThat(URISupport.sanitizeUri("openai:CHAT?additionalHeader.X-Foo=p1&model=m"))
                .isEqualTo("openai:CHAT?additionalHeader.X-Foo=xxxxxx&model=m");
        // secret for ftp, and masked for every component as the names do not depend on the component
        assertThat(URISupport.sanitizeUri("ftp:host/dir?account=p1&binary=true"))
                .isEqualTo("ftp:host/dir?account=xxxxxx&binary=true");
        assertThat(URISupport.sanitizeUri("cyberark-vault:secret?account=a&url=https://conjur.example.com"))
                .isEqualTo("cyberark-vault:secret?account=xxxxxx&url=https://conjur.example.com");
        // these names are matched as a whole
        assertThat(URISupport.sanitizeUri("ftp:host/dir?passiveMode=true&bypass=true&signal=1&accountName=a"))
                .isEqualTo("ftp:host/dir?passiveMode=true&bypass=true&signal=1&accountName=a");
        // in XML
        assertThat(URISupport.sanitizeUri("pgevent:localhost:5432/db/ch?datasource=#ds&amp;pass=p1&amp;foo=bar"))
                .isEqualTo("pgevent:localhost:5432/db/ch?datasource=#ds&amp;pass=xxxxxx&amp;foo=bar");
    }

    @Test
    public void testSanitizeUriEndpointOptionInText() {
        // a text block
        assertThat(URISupport.sanitizeUri("pgevent:h/db/ch?user=joe&\n     pass=p1&\n     foo=bar"))
                .isEqualTo("pgevent:h/db/ch?user=xxxxxx&\n     pass=xxxxxx&\n     foo=bar");
        // the label of a step or a route, that has the uri in brackets
        assertThat(URISupport.sanitizeUri("to[xmlsecurity-sign:sign?plainText=true]"))
                .isEqualTo("to[xmlsecurity-sign:sign?plainText=true]");
        assertThat(URISupport.sanitizeUri("[From[a:b?plainText=false] -> [to[a:c?plainText=true]]]"))
                .isEqualTo("[From[a:b?plainText=false] -> [to[a:c?plainText=true]]]");
        assertThat(URISupport.sanitizeUri("setBody[constant{http://host or joe@acme.org}]"))
                .isEqualTo("setBody[constant{http://host or joe@acme.org}]");
        // only a name that is also a boolean option can have a boolean value that is no secret
        assertThat(URISupport.sanitizeUri("pgevent:h/db/ch?pass=true")).isEqualTo("pgevent:h/db/ch?pass=xxxxxx");
        assertThat(URISupport.sanitizeUri("https://host?sig=false")).isEqualTo("https://host?sig=xxxxxx");
        // a value that only starts with a boolean
        assertThat(URISupport.sanitizeUri("alibaba-kms:encrypt?plaintext=truep1"))
                .isEqualTo("alibaba-kms:encrypt?plaintext=xxxxxx");
        assertThat(URISupport.sanitizeUri("alibaba-kms:encrypt?plaintext=true]p1"))
                .isEqualTo("alibaba-kms:encrypt?plaintext=xxxxxx");
        assertThat(URISupport.sanitizeUri("pgevent:h/db/ch?pass=truep1&foo=bar"))
                .isEqualTo("pgevent:h/db/ch?pass=xxxxxx&foo=bar");
        assertThat(URISupport.sanitizeUri("pgevent:h/db/ch?pass=true]p1")).isEqualTo("pgevent:h/db/ch?pass=xxxxxx");
        // a percent sign that is not an encoded character
        assertThat(URISupport.sanitizeUri("my:host?100%accessKey=p1")).isEqualTo("my:host?100%accessKey=xxxxxx");
    }

    @Test
    public void testSanitizeUriEndpointOptionInPassword() {
        assertThat(URISupport.sanitizeUri("https://joe:p1&sig=p2@host/a")).isEqualTo("https://joe:xxxxxx@host/a");
        assertThat(URISupport.sanitizeUri("my:h?account=http://o/p?password=RAW(p1&p2)&foo=bar"))
                .isEqualTo("my:h?account=xxxxxx&foo=bar");
    }

    @Test
    public void testSanitizeUriEncodedRawToken() {
        assertThat(URISupport.sanitizeUri("pgevent:h/db/ch?pass=%52AW%7Bp1&p2%7D&user=joe"))
                .isEqualTo("pgevent:h/db/ch?pass=xxxxxx&user=xxxxxx");
        // text after the last bracket
        assertThat(URISupport.sanitizeUri("my:host?password=RAW%7Bp1&p2%7Dp3&foo=bar"))
                .isEqualTo("my:host?password=xxxxxx&foo=bar");
        assertThat(URISupport.sanitizeUri("my:host?password=RAW%7Bp1&p2%7D. Will try again"))
                .isEqualTo("my:host?password=xxxxxx Will try again");
    }

    @Test
    public void testSanitizeParametersEndpointOption() {
        assertThat(URISupport.sanitizeParameters(Map.of("pass", "p1"))).containsEntry("pass", "xxxxxx");
        assertThat(URISupport.sanitizeParameters(Map.of("pass", "true"))).containsEntry("pass", "xxxxxx");
        assertThat(URISupport.sanitizeParameters(Map.of("plaintext", "true&p1"))).containsEntry("plaintext", "xxxxxx");
        assertThat(URISupport.sanitizeParameters(Map.of("plainText", true))).containsEntry("plainText", true);
        assertThat(URISupport.sanitizeParameters(Map.of("plainText", "true"))).containsEntry("plainText", "true");
        assertThat(URISupport.sanitizeParameters(Map.of("keyPair", new Object()))).containsEntry("keyPair", "xxxxxx");
    }

    @Test
    public void testSanitizeUriEndpointOptionSyntax() {
        // the forms of an option name that the property binding supports
        assertThat(URISupport.sanitizeUri("openai:CHAT?additionalHeader%5BX-Foo%5D=p1&additionalHeader[X.Bar]=p2"))
                .isEqualTo("openai:CHAT?additionalHeader%5BX-Foo%5D=xxxxxx&additionalHeader[X.Bar]=xxxxxx");
        assertThat(URISupport.sanitizeUri("openai:CHAT?configuration.additionalHeader.X-Foo=p1&configuration.clientKey=p2"))
                .isEqualTo("openai:CHAT?configuration.additionalHeader.X-Foo=xxxxxx&configuration.clientKey=xxxxxx");
        assertThat(URISupport.sanitizeUri("pgevent:h/db/ch?%27pass%27=p1&%3Fpass=p2&%2570ass=p3"))
                .isEqualTo("pgevent:h/db/ch?%27pass%27=xxxxxx&%3Fpass=xxxxxx&%2570ass=xxxxxx");
        assertThat(URISupport.sanitizeUri("ftp:h/dir?configuration.account.=p1&configuration[x].account=p2"))
                .isEqualTo("ftp:h/dir?configuration.account.=xxxxxx&configuration[x].account=xxxxxx");
        // only an option with a prefix is matched by its first part
        assertThat(URISupport.sanitizeUri("https://host?signature.version=4&pass.rate=1"))
                .isEqualTo("https://host?signature.version=4&pass.rate=1");
        // an option of another component with the same name, that is no secret
        assertThat(URISupport.sanitizeUri("xmlsecurity-sign:sign?plainText=true"))
                .isEqualTo("xmlsecurity-sign:sign?plainText=true");
        assertThat(URISupport.sanitizeUri("alibaba-kms:encrypt?plaintext=p1"))
                .isEqualTo("alibaba-kms:encrypt?plaintext=xxxxxx");
    }

    @Test
    public void testSanitizeUriSignedUrl() {
        assertThat(URISupport.sanitizeUri("https://host/b/k?X-Amz-Date=1&X-Amz-Credential=p1&X-Amz-Signature=p2"))
                .isEqualTo("https://host/b/k?X-Amz-Date=1&X-Amz-Credential=xxxxxx&X-Amz-Signature=xxxxxx");
        assertThat(URISupport.sanitizeUri("https://host/k?AWSAccessKeyId=p1&Expires=1&Signature=p2"))
                .isEqualTo("https://host/k?AWSAccessKeyId=xxxxxx&Expires=1&Signature=xxxxxx");
        assertThat(URISupport.sanitizeUri("https://host/k?X-Goog-Expires=1&X-Goog-Signature=p1"))
                .isEqualTo("https://host/k?X-Goog-Expires=1&X-Goog-Signature=xxxxxx");
    }

    @Test
    public void testSanitizeUriEncodedKey() {
        assertThat(URISupport.sanitizeUri("https://host/k?api%5Fkey=p1&foo%5Fbar=keep"))
                .isEqualTo("https://host/k?api%5Fkey=xxxxxx&foo%5Fbar=keep");
        // not percent-encoded
        assertThat(URISupport.sanitizeUri("https://host/k?100%=keep&%zzpassword=p1"))
                .isEqualTo("https://host/k?100%=keep&%zzpassword=xxxxxx");
    }

    @Test
    public void testSanitizeUriEncodedRawValue() {
        assertThat(URISupport.sanitizeUri("my:host?password=RAW%7Bp1&p2%7D&foo=bar"))
                .isEqualTo("my:host?password=xxxxxx&foo=bar");
        assertThat(URISupport.sanitizeUri("my:host?password=RAW%7bp1&p2%7dp3%7d&foo=bar"))
                .isEqualTo("my:host?password=xxxxxx&foo=bar");
        assertThat(URISupport.sanitizeUri("my:host?password=RAW%28p1&p2%29")).isEqualTo("my:host?password=xxxxxx");
        assertThat(URISupport.sanitizeUri("from[my:host?password=RAW%7Bp1&p2%7D]"))
                .isEqualTo("from[my:host?password=xxxxxx]");
        // the closing bracket is missing, so the last one is a part of the value
        assertThat(URISupport.sanitizeUri("my:host?password=RAW%7Bp1%7Dp2&foo=bar"))
                .isEqualTo("my:host?password=xxxxxx&foo=bar");
    }

    @Test
    public void testSanitizeUriTokenAsUser() {
        assertThat(URISupport.sanitizeUri("https://p1@host/repo?foo=bar")).isEqualTo("https://xxxxxx@host/repo?foo=bar");
        assertThat(URISupport.sanitizeUri("https://p1:@host/repo")).isEqualTo("https://xxxxxx@host/repo");
        assertThat(URISupport.sanitizeUri("netty-http:HTTP://p1@host:8080/x"))
                .isEqualTo("netty-http:HTTP://xxxxxx@host:8080/x");
        // a user with a password, and other schemes, keep the user
        assertThat(URISupport.sanitizeUri("https://joe:p1@host/x")).isEqualTo("https://joe:xxxxxx@host/x");
        assertThat(URISupport.sanitizeUri("ftp://joe@host:21/dir")).isEqualTo("ftp://joe@host:21/dir");
        // with a port
        assertThat(URISupport.sanitizeUri("https://p1@host:8443/users")).isEqualTo("https://xxxxxx@host:8443/users");
        assertThat(URISupport.sanitizeUri("https://p1@[::1]:8443/users")).isEqualTo("https://xxxxxx@[::1]:8443/users");
        // the text between the port and an @ of the path can be a password with a slash, so it is masked as well
        assertThat(URISupport.sanitizeUri("https://p1@host:8443/users/me@acme.org"))
                .isEqualTo("https://xxxxxx@host:xxxxxx@acme.org");
        assertThat(URISupport.sanitizeUri("https://joe@acme.org:p1/p2@host/in"))
                .isEqualTo("https://xxxxxx@acme.org:xxxxxx@host/in");
        assertThat(URISupport.sanitizeUri("https://joe:p1@host:8443/users/me@acme.org"))
                .isEqualTo("https://joe:xxxxxx@host:8443/users/me@acme.org");
        // another scheme that ends with http
        assertThat(URISupport.sanitizeUri("platform-http://status@v2")).isEqualTo("platform-http://status@v2");
        assertThat(URISupport.sanitizeUri("git+http://joe@host/repo")).isEqualTo("git+http://joe@host/repo");
        // the at-sign is in another parameter
        assertThat(URISupport.sanitizeUri("demo:x?url=https://host&to=ops@acme.org"))
                .isEqualTo("demo:x?url=https://host&to=ops@acme.org");
        // no user
        assertThat(URISupport.sanitizeUri("http://host/users/me@acme.org?to=ops@acme.org"))
                .isEqualTo("http://host/users/me@acme.org?to=ops@acme.org");
        assertThat(URISupport.sanitizeUri("http://host#me@acme.org")).isEqualTo("http://host#me@acme.org");
    }

    @Test
    public void testSanitizeUriNestedUri() {
        assertThat(URISupport.sanitizeUri("http://host/cb?url=http://other/path?token=abc&foo=bar"))
                .isEqualTo("http://host/cb?url=http://other/path?token=xxxxxx&foo=bar");
    }

    @Test
    public void testSanitizeParameters() {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("password", "secret");
        parameters.put("private-key", "pk");
        parameters.put("token", null);
        parameters.put("foo", "bar");

        assertThat(URISupport.sanitizeParameters(parameters))
                .containsExactly(entry("password", "xxxxxx"), entry("private-key", "xxxxxx"), entry("token", null),
                        entry("foo", "bar"));
        // the given parameters are not changed
        assertThat(parameters).containsEntry("password", "secret");
        assertThat(URISupport.sanitizeParameters(null)).isNull();
    }

    @Test
    public void testSanitizeUriWithUserInfoPasswordWithSlashOrQuestionMark() {
        assertThat(URISupport.sanitizeUri("ftp://joe:pa/ss@host/dir")).isEqualTo("ftp://joe:xxxxxx@host/dir");
        assertThat(URISupport.sanitizeUri("ftp://joe:pa?ss@host/dir?binary=true"))
                .isEqualTo("ftp://joe:xxxxxx@host/dir?binary=true");
        assertThat(URISupport.sanitizeUri("ftp://joe:p/a@b@host/dir")).isEqualTo("ftp://joe:xxxxxx@host/dir");
        // a password that contains a query parameter (?key=value) cannot be told apart from host:port?key=value@...
        // (see smtp://host:25?to=ops@example.com), so it is not masked
        assertThat(URISupport.sanitizeUri("ftp://joe:p?a=b@host/dir")).isEqualTo("ftp://joe:p?a=b@host/dir");
    }

    @Test
    public void testSanitizePathWithUserInfoAndOtherAt() {
        assertThat(URISupport.sanitizePath("joe:secret@host/in?to=ops@example.com"))
                .isEqualTo("joe:xxxxxx@host/in?to=ops@example.com");
        assertThat(URISupport.sanitizePath("joe:pa/ss@host/dir")).isEqualTo("joe:xxxxxx@host/dir");
    }

    @Test
    public void testTextBlockToSingleLine() {
        assertThat(URISupport.textBlockToSingleLine(null)).isNull();
        assertThat(URISupport.textBlockToSingleLine("")).isEmpty();
        // the context-path is kept as-is before the query, and the query lines are trimmed
        assertThat(URISupport.textBlockToSingleLine("""
                sql:select *
                  from orders?
                  dataSource=#ds&
                  useIterator=false
                """)).isEqualTo("sql:select * from orders?dataSource=#ds&useIterator=false");
        assertThat(URISupport.textBlockToSingleLine("sql:select *\r\nfrom orders\r\n"))
                .isEqualTo("sql:select * from orders");
    }

    @Test
    public void testTextBlockToSingleLineWithoutLineBreak() {
        // a uri on a single line is only trimmed, white space inside it is kept
        assertThat(URISupport.textBlockToSingleLine("  sql:select  *  from t?x=1  "))
                .isEqualTo("sql:select  *  from t?x=1");
        assertThat(URISupport.textBlockToSingleLine(" \t ")).isEmpty();
        // getEndpoint(String) calls this for every uri, so a uri that needs no change must not be copied
        String uri = "direct:foo?bar=1";
        assertThat(URISupport.textBlockToSingleLine(uri)).isSameAs(uri);
    }

    @Test
    public void testIndexOfQuestionMark() {
        assertThat(URISupport.indexOfQuestionMark(null)).isEqualTo(-1);
        assertThat(URISupport.indexOfQuestionMark("smb:host:445/share")).isEqualTo(-1);
        assertThat(URISupport.indexOfQuestionMark("timer:foo?period=5000")).isEqualTo(9);
        // the ? of an optional property placeholder is not the start of the query (CAMEL-27361)
        assertThat(URISupport.indexOfQuestionMark("smb:host:445/share/{{?directoryName}}")).isEqualTo(-1);
        assertThat(URISupport.indexOfQuestionMark("smb:{{host}}/{{?dir}}?password=RAW(a?b)")).isEqualTo(21);
        assertThat(URISupport.indexOfQuestionMark("file:{{?a:{{?b}}}}/x?noop=true")).isEqualTo(20);
        // a ? in the context path outside of a placeholder still counts
        assertThat(URISupport.indexOfQuestionMark("http:host/path?q={{?x}}")).isEqualTo(14);
    }

}
