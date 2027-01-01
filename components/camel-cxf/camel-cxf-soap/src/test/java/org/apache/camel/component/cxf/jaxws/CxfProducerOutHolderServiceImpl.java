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
package org.apache.camel.component.cxf.jaxws;

import java.util.concurrent.atomic.AtomicInteger;

import jakarta.jws.WebService;
import jakarta.xml.ws.Holder;

@WebService(endpointInterface = "org.apache.camel.component.cxf.jaxws.CxfProducerOutHolderService",
            targetNamespace = CxfProducerOutHolderService.NAMESPACE)
public class CxfProducerOutHolderServiceImpl implements CxfProducerOutHolderService {

    private final AtomicInteger invocationCount = new AtomicInteger();

    @Override
    public String echoWithOutHolder(String text, Holder<String> output) {
        invocationCount.incrementAndGet();
        output.value = "out " + text;
        return "echo " + text;
    }

    @Override
    public String echoWithInOutHolders(Holder<String> part, int amount, Holder<String> customer) {
        invocationCount.incrementAndGet();
        part.value = "updated " + part.value;
        customer.value = "updated " + customer.value;
        return "amount " + amount;
    }

    @Override
    public String echoWithInOutSoapHeader(int amount, Holder<String> envelopeHeader) {
        invocationCount.incrementAndGet();
        envelopeHeader.value = "updated " + envelopeHeader.value;
        return "amount " + amount;
    }

    @Override
    public void outBeforeInput(Holder<String> output, String input) {
        invocationCount.incrementAndGet();
        output.value = "out before " + input;
    }

    @Override
    public String echoTwoInputsWithOutHolder(String first, String second, Holder<String> output) {
        invocationCount.incrementAndGet();
        output.value = "out " + first + " " + second;
        return "echo " + first + " " + second;
    }

    @Override
    public void outOnly(Holder<String> output) {
        invocationCount.incrementAndGet();
        output.value = "out only";
    }

    public int getInvocationCount() {
        return invocationCount.get();
    }
}
