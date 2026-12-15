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
package org.apache.camel.main;

import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A class in camel.main.routesBuilderClasses that cannot be found fails the start, unless
 * routesCollectorIgnoreLoadingError is set (CAMEL-28303).
 */
public class MainRoutesBuilderClassesTest {

    private static final String MY_ROUTE = "org.apache.camel.main.MainRoutesBuilderClassesTest$MyRoute";

    @Test
    public void testUnknownClassFailsTheStart() {
        Main main = new Main();
        try {
            main.configure().withRoutesBuilderClasses(MY_ROUTE + ",com.example.MyRoutez");
            Exception e = assertThrows(Exception.class, main::start);
            Throwable cause = e;
            while (cause != null && !(cause instanceof ClassNotFoundException)) {
                cause = cause.getCause();
            }
            assertNotNull(cause, "A ClassNotFoundException should be the cause");
            assertEquals("Cannot find the class com.example.MyRoutez of camel.main.routesBuilderClasses", cause.getMessage());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testUnknownClassIsIgnoredWithRoutesCollectorIgnoreLoadingError() throws Exception {
        Main main = new Main();
        try {
            main.configure().withRoutesBuilderClasses("com.example.MyRoutez," + MY_ROUTE);
            main.configure().withRoutesCollectorIgnoreLoadingError(true);
            main.start();
            assertNotNull(main.getCamelContext().getRoute("myRoute"), "The other class should still add its route");
        } finally {
            main.stop();
        }
    }

    @Test
    public void testClassNamesAreTrimmed() throws Exception {
        Main main = new Main();
        try {
            main.configure().withRoutesBuilderClasses(" " + MY_ROUTE + " , ");
            main.start();
            assertEquals(1, main.getCamelContext().getRoutes().size());
            assertNotNull(main.getCamelContext().getRoute("myRoute"));
        } finally {
            main.stop();
        }
    }

    public static class MyRoute extends RouteBuilder {

        @Override
        public void configure() throws Exception {
            from("direct:start").routeId("myRoute").to("mock:result");
        }
    }
}
