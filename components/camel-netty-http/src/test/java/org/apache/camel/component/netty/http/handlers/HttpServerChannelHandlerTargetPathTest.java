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
 * The security constraint matches the request path relative to the context path of the consumer. The relative path is
 * the same whether or not the context path ends with a slash, the context path is compared ignoring case, and a request
 * path that does not start with the context path is matched as it is.
 */
class HttpServerChannelHandlerTargetPathTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            # request path    | context path | target
            /admin/x          | ''           | /admin/x
            /admin/x          | /            | /admin/x
            /                 | ''           | /
            /                 | /            | /
            /api/admin/x      | /api         | /admin/x
            /api/admin/x      | /api/        | /admin/x
            /api/admin/x      | /api//       | /admin/x
            /API/Admin/x      | /api/        | /Admin/x
            /api/admin/x      | /API         | /admin/x
            /api              | /api         | ''
            /api              | /api/        | ''
            /api/             | /api         | /
            /api/             | /api/        | /
            /other/admin/x    | /api/        | /other/admin/x
            /apix/admin/x     | /api/        | /apix/admin/x
            /apix             | /api         | /apix
            /apix             | /api/        | /apix
            """)
    void isRelativeToTheContextPath(String path, String contextPath, String target) {
        assertEquals(target, HttpServerChannelHandler.extractTarget(path, contextPath),
                () -> "request path " + path + ", context path " + contextPath);
    }
}
