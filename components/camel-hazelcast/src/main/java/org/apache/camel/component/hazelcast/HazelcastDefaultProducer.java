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
package org.apache.camel.component.hazelcast;

import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultProducer;

public abstract class HazelcastDefaultProducer extends DefaultProducer {
    protected HazelcastDefaultProducer(HazelcastDefaultEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public HazelcastDefaultEndpoint getEndpoint() {
        return (HazelcastDefaultEndpoint) super.getEndpoint();
    }

    protected HazelcastOperation lookupOperation(Exchange exchange) {
        HazelcastOperation operation
                = HazelcastComponentHelper.lookupOperation(exchange, getEndpoint().getDefaultOperation());
        if (operation == null) {
            throw new IllegalArgumentException(
                    "No operation to perform: set the " + HazelcastConstants.OPERATION
                                               + " header or the defaultOperation option of the endpoint");
        }
        return operation;
    }

    /**
     * The key of the entry that an operation works on: fails when the message does not have it, as Hazelcast does not
     * allow a null key.
     */
    protected static Object requireKey(Object key, HazelcastOperation operation) {
        if (key == null) {
            throw new IllegalArgumentException(
                    "The " + operation + " operation needs the key of the entry in the " + HazelcastConstants.OBJECT_ID
                                               + " header");
        }
        return key;
    }
}
