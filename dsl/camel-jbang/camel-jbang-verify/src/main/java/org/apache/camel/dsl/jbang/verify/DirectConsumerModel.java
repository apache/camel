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
 * The consumer of a route of the base model that another route calls with {@code to("direct:name")}: the exchange of
 * the caller runs the steps of this route on its own thread, as if they were its own ({@link DirectCallModel}). It
 * starts no exchange of its own.
 */
public final class DirectConsumerModel extends ConsumerModel {

    private final String name;

    public DirectConsumerModel(String name) {
        this.name = name;
    }

    String endpoint() {
        return name;
    }

    @Override
    public String text() {
        return "direct:" + name;
    }
}
