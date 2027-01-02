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

import jakarta.jws.WebParam;
import jakarta.jws.WebService;
import jakarta.xml.ws.Holder;
import jakarta.xml.ws.RequestWrapper;

@WebService(targetNamespace = CxfProducerOutHolderService.NAMESPACE)
public interface CxfProducerOutHolderService {

    String NAMESPACE = "http://jaxws.cxf.component.camel.apache.org/out-holder";

    @RequestWrapper(
                    localName = "echoWithOutHolder",
                    targetNamespace = NAMESPACE,
                    className = "org.apache.camel.component.cxf.jaxws.CxfProducerOutHolderRequest")
    String echoWithOutHolder(
            @WebParam(name = "text") String text,
            @WebParam(name = "output", mode = WebParam.Mode.OUT) Holder<String> output);

    @RequestWrapper(
                    localName = "echoWithInOutHolders",
                    targetNamespace = NAMESPACE,
                    className = "org.apache.camel.component.cxf.jaxws.CxfProducerInOutHoldersRequest")
    String echoWithInOutHolders(
            @WebParam(name = "part", mode = WebParam.Mode.INOUT) Holder<String> part,
            @WebParam(name = "amount") int amount,
            @WebParam(name = "customer", mode = WebParam.Mode.INOUT) Holder<String> customer);

    @RequestWrapper(
                    localName = "outBeforeInput",
                    targetNamespace = NAMESPACE,
                    className = "org.apache.camel.component.cxf.jaxws.CxfProducerOutBeforeInputRequest")
    void outBeforeInput(
            @WebParam(name = "output", mode = WebParam.Mode.OUT) Holder<String> output,
            @WebParam(name = "input") String input);

    @RequestWrapper(
                    localName = "echoTwoInputsWithOutHolder",
                    targetNamespace = NAMESPACE,
                    className = "org.apache.camel.component.cxf.jaxws.CxfProducerOutHolderTwoInputRequest")
    String echoTwoInputsWithOutHolder(
            @WebParam(name = "first") String first,
            @WebParam(name = "second") String second,
            @WebParam(name = "output", mode = WebParam.Mode.OUT) Holder<String> output);

    @RequestWrapper(
                    localName = "echoWithInOutSoapHeader",
                    targetNamespace = NAMESPACE,
                    className = "org.apache.camel.component.cxf.jaxws.CxfProducerInOutSoapHeaderRequest")
    String echoWithInOutSoapHeader(
            @WebParam(name = "amount") int amount,
            @WebParam(mode = WebParam.Mode.INOUT, name = "ENVELOPE_HEADER", header = true) Holder<String> envelopeHeader);

    void outOnly(@WebParam(name = "output", mode = WebParam.Mode.OUT) Holder<String> output);
}
