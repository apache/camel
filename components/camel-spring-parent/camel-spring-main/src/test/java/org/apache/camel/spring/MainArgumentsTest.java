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
package org.apache.camel.spring;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

public class MainArgumentsTest {

    @Test
    public void testSpringArguments() {
        AtomicBoolean completed = new AtomicBoolean();
        Main main = new Main() {
            @Override
            public void completed() {
                completed.set(true);
            }
        };
        // the spring options are added once, so the start of a name is not ambiguous
        main.parseArguments(new String[] { "-t", "-ac", "a.xml", "-file", "b.xml" });

        assertFalse(completed.get(), "The arguments should be valid");
        assertEquals("a.xml", main.getApplicationContextUri());
        assertEquals("b.xml", main.getFileApplicationContextUri());
    }
}
