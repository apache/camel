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
package org.apache.camel.component.vertx.http;

import java.net.URI;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class VertxHttpHelperEndpointAuthorityTest {

    private static final URI ENDPOINT = URI.create("http://example.com:8080/api");

    @Test
    public void sameSchemeHostAndPortMatch() {
        assertTrue(VertxHttpHelper.isEndpointAuthority(URI.create("http://example.com:8080/other?q=1"), ENDPOINT));
    }

    @Test
    public void schemeAndHostAreComparedCaseInsensitively() {
        assertTrue(VertxHttpHelper.isEndpointAuthority(URI.create("HTTP://EXAMPLE.com:8080/api"), ENDPOINT));
    }

    @Test
    public void defaultPortOfTheSchemeIsUsed() {
        assertTrue(VertxHttpHelper.isEndpointAuthority(URI.create("http://example.com:80/a"),
                URI.create("http://example.com/b")));
        assertTrue(VertxHttpHelper.isEndpointAuthority(URI.create("https://example.com/a"),
                URI.create("https://example.com:443/b")));
    }

    @Test
    public void anotherHostDoesNotMatch() {
        assertFalse(VertxHttpHelper.isEndpointAuthority(URI.create("http://other.example.com:8080/api"), ENDPOINT));
    }

    @Test
    public void anotherPortDoesNotMatch() {
        assertFalse(VertxHttpHelper.isEndpointAuthority(URI.create("http://example.com:9090/api"), ENDPOINT));
        assertFalse(VertxHttpHelper.isEndpointAuthority(URI.create("http://example.com/api"), ENDPOINT));
    }

    @Test
    public void anotherSchemeDoesNotMatch() {
        assertFalse(VertxHttpHelper.isEndpointAuthority(URI.create("https://example.com:8080/api"), ENDPOINT));
        assertFalse(VertxHttpHelper.isEndpointAuthority(URI.create("http://example.com/api"),
                URI.create("https://example.com/api")));
    }

    @Test
    public void uriWithoutSchemeOrHostDoesNotMatch() {
        assertFalse(VertxHttpHelper.isEndpointAuthority(URI.create("/api"), ENDPOINT));
        assertFalse(VertxHttpHelper.isEndpointAuthority(null, ENDPOINT));
    }
}
