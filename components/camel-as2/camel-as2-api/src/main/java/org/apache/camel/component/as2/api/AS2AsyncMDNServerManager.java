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
package org.apache.camel.component.as2.api;

import org.apache.hc.core5.http.io.HttpRequestHandler;

/**
 * Receives the asynchronous AS2-MDN that is requested by the sender of an AS2 message.
 */
public class AS2AsyncMDNServerManager {

    private AS2AsyncMDNServerConnection as2ReceiptServerConnection;

    public AS2AsyncMDNServerManager(AS2AsyncMDNServerConnection as2ReceiptServerConnection) {
        this.as2ReceiptServerConnection = as2ReceiptServerConnection;
    }

    /**
     * Receives the asynchronous receipts (MDNs) whose request URI matches <code>requestUriPattern</code>.
     *
     * @param requestUriPattern - the request URI pattern of the receipts to receive: a path such as /receipts, or a
     *                          pattern with * at its start or end
     * @param handler           - the handler of the received receipts
     */
    public void receive(String requestUriPattern, HttpRequestHandler handler) {
        as2ReceiptServerConnection.receive(requestUriPattern, handler);
    }
}
