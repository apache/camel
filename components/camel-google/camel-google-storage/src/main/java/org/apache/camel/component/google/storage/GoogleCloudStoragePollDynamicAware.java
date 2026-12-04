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
package org.apache.camel.component.google.storage;

import java.util.Set;

import org.apache.camel.spi.annotations.PollDynamic;
import org.apache.camel.support.component.ExpressionOptionsPollDynamicAware;

/**
 * pollEnrich with a dynamic google-storage uri keeps the uri text of the download file name, which the consumer
 * evaluates for each downloaded object.
 */
@PollDynamic("google-storage")
public class GoogleCloudStoragePollDynamicAware extends ExpressionOptionsPollDynamicAware {

    private static final Set<String> EXPRESSION_OPTIONS = Set.of("downloadFileName");

    @Override
    protected Set<String> expressionPropertyNames() {
        return EXPRESSION_OPTIONS;
    }
}
