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

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlType;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "echoWithInOutHolders", namespace = CxfProducerOutHolderService.NAMESPACE,
         propOrder = { "part", "amount", "customer" })
@XmlRootElement(name = "echoWithInOutHolders", namespace = CxfProducerOutHolderService.NAMESPACE)
public class CxfProducerInOutHoldersRequest {

    @XmlElement(name = "part", namespace = CxfProducerOutHolderService.NAMESPACE)
    private String part;

    @XmlElement(name = "amount", namespace = CxfProducerOutHolderService.NAMESPACE)
    private int amount;

    @XmlElement(name = "customer", namespace = CxfProducerOutHolderService.NAMESPACE)
    private String customer;

    public String getPart() {
        return part;
    }

    public void setPart(String part) {
        this.part = part;
    }

    public int getAmount() {
        return amount;
    }

    public void setAmount(int amount) {
        this.amount = amount;
    }

    public String getCustomer() {
        return customer;
    }

    public void setCustomer(String customer) {
        this.customer = customer;
    }
}
