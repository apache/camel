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
package org.apache.camel.component.milo.server;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.milo.server.internal.CamelServerItem;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

import static org.apache.camel.component.milo.MiloConstants.SCHEME_SERVER;

/**
 * Expose values as variable nodes of an embedded OPC UA server, which OPC UA clients can read and write.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = SCHEME_SERVER, syntax = "milo-server:itemId", title = "OPC UA Server",
             category = { Category.IOT })
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO,
                                   javaType = "org.eclipse.milo.opcua.stack.core.types.builtin.DataValue",
                                   description = "The Milo DataValue an OPC UA client wrote to the item: its"
                                                 + " getValue().getValue() is the value"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.VALUE, Carrier.POJO, Carrier.NULL },
                                  description = "The new value of the item: an OPC UA built-in value such as a String, a"
                                                + " number, a boolean, a Variant or a DataValue. Another object, such as a"
                                                + " Map or a stream, is accepted but clients cannot read it"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class MiloServerEndpoint extends DefaultEndpoint {

    private volatile CamelServerItem item;

    @UriPath(description = "The ID of the item: the string node ID of a variable node in the namespace of the namespaceUri"
                           + " option. A client addresses the item myItem in the default namespace as"
                           + " nsu=urn:org:apache:camel;s=myItem. The consumer receives the values that clients write to the"
                           + " node, and the producer sets its value.")
    @Metadata(required = true)
    private String itemId;

    public MiloServerEndpoint(final String uri, final String itemId, final Component component) {
        super(uri, component);
        this.itemId = itemId;
    }

    @Override
    public MiloServerComponent getComponent() {
        return (MiloServerComponent) super.getComponent();
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        this.item = this.getComponent().getNamespace().getOrAddItem(this.itemId);
    }

    @Override
    protected void doStop() throws Exception {
        if (this.item != null) {
            this.item.dispose();
            this.item = null;
        }
        super.doStop();
    }

    @Override
    public Producer createProducer() throws Exception {
        return new MiloServerProducer(this);
    }

    @Override
    public Consumer createConsumer(final Processor processor) throws Exception {
        MiloServerConsumer consumer = new MiloServerConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    CamelServerItem getItem() {
        return item;
    }

    /**
     * The ID of the item: the string node ID of a variable node in the namespace of the namespaceUri option. A client
     * addresses the item myItem in the default namespace as nsu=urn:org:apache:camel;s=myItem. The consumer receives
     * the values that clients write to the node, and the producer sets its value.
     */
    public void setItemId(final String itemId) {
        this.itemId = itemId;
    }

    public String getItemId() {
        return this.itemId;
    }
}
