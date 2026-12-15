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
package com.braintreegateway;

import java.io.File;
import java.util.List;
import java.util.Map;

public class WildcardGateway<T> {

    /**
     * Creates a payment method.
     *
     * @param request the request
     */
    public Result<? extends PaymentMethod> create(PaymentMethodRequest request) {
        return null;
    }

    /**
     * Lists everything.
     */
    public List<?> all() {
        return null;
    }

    /**
     * Collects the payment methods into the sink.
     *
     * @param sink the sink
     */
    public void collect(List<? super PaymentMethod> sink) {
    }

    /**
     * Wildcards whose bound has type arguments, array dimensions, or is a type variable.
     *
     * @param nested  nested wildcards
     * @param lists   a bound with type arguments
     * @param arrays  a bound that is an array
     * @param classes a bound that is a type variable of the class
     * @param methods a bound that is a type variable of the method
     */
    public <U> void bounds(
            Map<String, List<? extends PaymentMethod>> nested, List<? extends List<File>> lists,
            List<? extends File[]> arrays, List<? extends T> classes, List<? super U> methods) {
    }
}
