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
package org.apache.camel.component.platform.http.spi;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MethodTest {

    @Test
    void parsesNullAndAllAsAllMethods() {
        assertSame(Method.getAll(), Method.parseList(null));
        assertSame(Method.getAll(), Method.parseList("all"));
        assertSame(Method.getAll(), Method.parseList(" ALL "));
        assertSame(Method.getAll(), Method.parseList("GET,all"));
    }

    @Test
    void rejectsBlankLists() {
        assertThrows(IllegalArgumentException.class, () -> Method.parseList(""));
        assertThrows(IllegalArgumentException.class, () -> Method.parseList(" \t\r\n"));
        assertThrows(IllegalArgumentException.class, () -> Method.parseList(",,,"));
        assertThrows(IllegalArgumentException.class, () -> Method.parseList(" , , "));
    }

    @Test
    void parsesSingleMethodsWithWhitespaceAndCase() {
        assertEquals(Set.of(Method.GET), Method.parseList("GET"));
        assertEquals(Set.of(Method.GET), Method.parseList(" GET "));
        assertEquals(Set.of(Method.GET), Method.parseList("\tget\t"));
    }

    @Test
    void parsesListsAndIgnoresEmptyEntries() {
        assertEquals(Set.of(Method.GET, Method.POST), Method.parseList("GET, POST"));
        assertEquals(Set.of(Method.GET, Method.POST), Method.parseList(" GET, , POST "));
        assertEquals(Set.of(Method.GET, Method.POST), Method.parseList(",GET,, POST,"));
    }

    @Test
    void removesDuplicatesAndReturnsAllForEveryMethod() {
        assertEquals(Set.of(Method.GET), Method.parseList("GET,get, GET"));

        String allMethods = Arrays.stream(Method.values()).map(Enum::name).collect(Collectors.joining(","));
        assertSame(Method.getAll(), Method.parseList(allMethods));
    }

    @Test
    void parsesQuery() {
        assertEquals(Set.of(Method.QUERY), Method.parseList("query"));
        assertEquals(Set.of(Method.GET, Method.QUERY), Method.parseList("GET, QUERY"));
        // no restriction means the same as before QUERY was added, and so does a list of all the methods from before
        String all = "GET,HEAD,POST,PUT,DELETE,TRACE,OPTIONS,CONNECT,PATCH";
        assertEquals(EnumSet.range(Method.GET, Method.PATCH), Method.getAll());
        assertSame(Method.getAll(), Method.parseList(all));
    }

    @Test
    void rejectsUnknownNonblankMethods() {
        assertThrows(IllegalArgumentException.class, () -> Method.parseList("BREW"));
        assertThrows(IllegalArgumentException.class, () -> Method.parseList("GET, BREW"));
    }

    @Test
    void returnedSetsAreImmutable() {
        assertThrows(UnsupportedOperationException.class, () -> Method.parseList("GET").add(Method.POST));
        assertThrows(UnsupportedOperationException.class, () -> Method.parseList("GET, POST").add(Method.PUT));
    }
}
