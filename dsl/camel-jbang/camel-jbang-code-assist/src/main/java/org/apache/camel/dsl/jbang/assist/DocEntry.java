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
package org.apache.camel.dsl.jbang.assist;

/**
 * A piece of quick documentation, for any editor: what the cursor is on (an option, an element, a simple function).
 *
 * @param text       the documentation
 * @param deprecated whether what it documents is deprecated
 * @param title      a title of its own, or null
 */
public record DocEntry(String text, boolean deprecated, String title) {

    public DocEntry(String text, boolean deprecated) {
        this(text, deprecated, null);
    }

    public static DocEntry of(String text) {
        return new DocEntry(text, false, null);
    }

    public static DocEntry deprecated(String text) {
        return new DocEntry(text, true, null);
    }

    public static DocEntry withTitle(String title, String text) {
        return new DocEntry(text, false, title);
    }
}
