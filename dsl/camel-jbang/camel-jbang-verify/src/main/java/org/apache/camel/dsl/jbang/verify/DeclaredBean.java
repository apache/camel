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
package org.apache.camel.dsl.jbang.verify;

/**
 * A bean that the route files declare, by its name, with the class it has as far as the files tell.
 *
 * @param name   the name the bean is bound with
 * @param type   the class of the bean: the class the declaration creates when it can be read
 *               ({@code return new X(...)}), else the declared type; fully qualified when the source imports it, else
 *               as written; null when the declaration gives no type (an XML bean made by a script or a builder)
 * @param source where the bean is declared, to be printed after "from", such as {@code its @Produces method}
 */
public record DeclaredBean(String name, String type, String source) {

    /**
     * The class name without its package, or null when the type is not known.
     */
    public String simpleType() {
        return type == null ? null : type.substring(type.lastIndexOf('.') + 1);
    }
}
