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
package org.apache.camel.impl.console;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.function.Function;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.console.DevConsole;
import org.apache.camel.spi.RestRegistry;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class RestDevConsoleTest extends ContextTestSupport {

    @Test
    public void testRestConsoleText() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("rest");
        Assertions.assertNotNull(con);
        Assertions.assertEquals("camel", con.getGroup());
        Assertions.assertEquals("rest", con.getId());

        String out = (String) con.call(DevConsole.MediaType.TEXT);
        Assertions.assertNotNull(out);
    }

    @Test
    public void testRestConsoleJson() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("rest");
        Assertions.assertNotNull(con);

        // this module has no rest DSL routes, so the "rests" key is only present if a REST registry exists
        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON);
        Assertions.assertNotNull(out);
    }

    @Test
    public void testRestConsoleTextLabelsSpecificationUriApart() {
        // camel-rest is not a dependency of this module, so a fake registry lists one contract-first REST service
        RestRegistry.RestService service = proxy(RestRegistry.RestService.class, name -> switch (name) {
            case "getUrl" -> "http://localhost:8080/api/pets";
            case "getMethod" -> "GET";
            case "getState" -> "Started";
            case "isContractFirst" -> true;
            case "getSpecificationUri" -> "petstore.yaml";
            default -> null;
        });
        RestRegistry registry = proxy(RestRegistry.class,
                name -> "listAllRestServices".equals(name) ? List.of(service) : null);
        context.getCamelContextExtension().addContextPlugin(RestRegistry.class, registry);

        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("rest");
        String out = (String) con.call(DevConsole.MediaType.TEXT);

        // whether the service is the api-doc, and the URI of the contract, each with a label of its own
        Assertions.assertTrue(out.contains("Specification: false"), out);
        Assertions.assertTrue(out.contains("Specification Uri: petstore.yaml"), out);
    }

    private static <T> T proxy(Class<T> type, Function<String, Object> answer) {
        return type.cast(Proxy.newProxyInstance(RestDevConsoleTest.class.getClassLoader(), new Class<?>[] { type },
                (self, method, args) -> {
                    Object result = answer.apply(method.getName());
                    if (result == null && method.getReturnType() == boolean.class) {
                        return false;
                    }
                    if (result == null && method.getReturnType() == int.class) {
                        return 0;
                    }
                    if (result == null && method.getReturnType() == long.class) {
                        return 0L;
                    }
                    return result;
                }));
    }
}
