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
package org.apache.camel.component.dapr;

import io.dapr.client.domain.HttpExtension;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.TypeConversionException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DaprTypeConverterTest extends CamelTestSupport {

    @Test
    void convertsEveryHttpMethodInAnyCase() {
        assertSame(HttpExtension.GET, convert("get"));
        assertSame(HttpExtension.POST, convert("POST"));
        assertSame(HttpExtension.PUT, convert("Put"));
        assertSame(HttpExtension.DELETE, convert("delete"));
        assertSame(HttpExtension.PATCH, convert("patch"));
        assertSame(HttpExtension.PATCH, convert("PATCH"));
        assertSame(HttpExtension.HEAD, convert("head"));
        assertSame(HttpExtension.CONNECT, convert("connect"));
        assertSame(HttpExtension.OPTIONS, convert("options"));
        assertSame(HttpExtension.TRACE, convert("trace"));
        assertSame(HttpExtension.NONE, convert("none"));
    }

    @Test
    void failsOnUnknownHttpMethod() {
        TypeConversionException e = assertThrows(TypeConversionException.class, () -> convert("FETCH"));
        assertTrue(e.getCause().getMessage().contains("Unknown HttpExtension: FETCH"), e.getCause().getMessage());
    }

    @Test
    void endpointWithUnknownHttpExtensionFailsToBeCreated() {
        assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint(
                        "dapr:invokeService?serviceToInvoke=myService&methodToInvoke=myMethod&httpExtension=FETCH"));
    }

    @Test
    void endpointWithPatchHttpExtension() {
        DaprEndpoint endpoint = (DaprEndpoint) context.getEndpoint(
                "dapr:invokeService?serviceToInvoke=myService&methodToInvoke=myMethod&httpExtension=patch");
        assertSame(HttpExtension.PATCH, endpoint.getConfiguration().getHttpExtension());
    }

    private HttpExtension convert(String value) {
        return context.getTypeConverter().convertTo(HttpExtension.class, value);
    }
}
