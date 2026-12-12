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
package org.apache.camel.component.netty.http.handlers;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The consumer of a request is selected by the path of the request target: the raw path of the URI of an absolute-form
 * target ({@code http://host:port/path}, in any letter case of the scheme), and the target as it is for any other form,
 * such as an origin-form target ({@code /path}). An absolute-form target that is not a valid URI has no path.
 */
class HttpServerMultiplexChannelHandlerRequestPathTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", textBlock = """
            # request target                     | path
            /foo                                 | /foo
            /foo/bar?x=1                         | /foo/bar?x=1
            /servers/localhost:8080              | /servers/localhost:8080
            /foo/a:b/c                           | /foo/a:b/c
            *                                    | *
            http://localhost:8080/foo/bar        | /foo/bar
            http://localhost:8080/foo/bar?x=1    | /foo/bar
            http://localhost/foo                 | /foo
            http://localhost:8080                | ''
            http://localhost:8080/               | /
            http://localhost:8080/foo%20bar/x    | /foo%20bar/x
            https://localhost:8443/foo           | /foo
            HTTP://localhost:8080/foo            | /foo
            Https://localhost:8443/foo           | /foo
            http://localhost:8080/foo/{x}        | null
            """)
    void isThePathOfTheRequestTarget(String uri, String path) {
        assertEquals(path, HttpServerMultiplexChannelHandler.extractPath(uri), () -> "request target " + uri);
    }
}
